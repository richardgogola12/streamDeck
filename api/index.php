<?php
/**
 * StreamDeck REST API
 * Routy: index.php?r=auth/login  alebo  /api/auth/login (s .htaccess)
 * Dokumentácia: docs/API.md
 */
declare(strict_types=1);
define('STREAMDECK_API', true);
require __DIR__ . '/lib.php';

$cors = cfg('cors') ?? '*';
header('Access-Control-Allow-Origin: ' . $cors);
header('Access-Control-Allow-Headers: Authorization, Content-Type, X-Auth-Token');
header('Access-Control-Allow-Methods: GET, POST, PUT, DELETE, OPTIONS');
if (($_SERVER['REQUEST_METHOD'] ?? 'GET') === 'OPTIONS') { http_response_code(204); exit; }

$method = $_SERVER['REQUEST_METHOD'] ?? 'GET';
$route = $_GET['r'] ?? ($_SERVER['PATH_INFO'] ?? '');
$route = trim((string)$route, '/');
$parts = $route === '' ? [] : explode('/', $route);

try {
    dispatch($method, $parts);
} catch (PDOException $e) {
    error_log('StreamDeck API DB: ' . $e->getMessage());
    fail(500, 'DB_ERROR', 'Chyba databázy');
} catch (Throwable $e) {
    error_log('StreamDeck API: ' . $e->getMessage());
    fail(500, 'SERVER_ERROR', 'Interná chyba servera');
}

function dispatch(string $m, array $p): void
{
    $r0 = $p[0] ?? '';
    $r1 = $p[1] ?? null;
    $r2 = $p[2] ?? null;

    switch ($r0) {
        case '':
        case 'health':
            ok(['service' => 'streamdeck-api', 'api_version' => 1, 'time' => time()]);

        case 'auth':
            if ($m === 'POST' && $r1 === 'register') auth_register();
            if ($m === 'POST' && $r1 === 'login') auth_login();
            if ($m === 'POST' && $r1 === 'logout') auth_logout();
            if ($m === 'GET' && $r1 === 'me') { $u = auth_user(); ok(['user' => public_user($u)]); }
            if ($m === 'POST' && $r1 === 'password') auth_change_password();
            if ($r1 === 'biometric') {
                if ($m === 'POST' && $r2 === 'enable') bio_enable();
                if ($m === 'POST' && $r2 === 'login') bio_login();
                if ($m === 'POST' && $r2 === 'disable') bio_disable();
            }
            break;

        case 'devices':
            if ($m === 'GET' && $r1 === null) devices_list();
            if ($m === 'POST' && $r1 === 'register') devices_register();
            if ($m === 'DELETE' && $r1 !== null) devices_delete($r1);
            break;

        case 'profiles':
            if ($m === 'GET' && $r1 === null) profiles_list();
            if ($m === 'GET' && $r1 !== null) profiles_get($r1);
            if (($m === 'PUT' || $m === 'POST') && $r1 !== null) profiles_save($r1);
            if ($m === 'DELETE' && $r1 !== null) profiles_delete($r1);
            break;

        case 'settings':
            if ($m === 'GET') settings_get();
            if ($m === 'PUT' || $m === 'POST') settings_put();
            break;

        case 'version':
            if ($m === 'GET') version_latest();
            break;

        case 'commands':
            if ($m === 'POST') command_log();
            if ($m === 'GET') command_list();
            break;
    }
    fail(404, 'NOT_FOUND', 'Neznáma routa');
}

/* ------------------------------ AUTH ------------------------------ */

function auth_register(): void
{
    rate_limit('register', 10, 3600);
    require_fields(['email', 'username', 'password']);
    $email = strtolower(trim((string)input('email')));
    $username = trim((string)input('username'));
    $password = (string)input('password');

    if (!filter_var($email, FILTER_VALIDATE_EMAIL)) fail(422, 'VALIDATION', 'Neplatný e-mail');
    if (!preg_match('/^[A-Za-z0-9_.\-]{3,32}$/', $username)) fail(422, 'VALIDATION', 'Meno: 3–32 znakov (písmená, čísla, _ . -)');
    if (mb_strlen($password) < 8) fail(422, 'VALIDATION', 'Heslo musí mať aspoň 8 znakov');

    $exists = q('SELECT id FROM streamdeck_users WHERE email = ? OR username = ?', [$email, $username])->fetch();
    if ($exists) fail(409, 'EXISTS', 'Používateľ s týmto e-mailom alebo menom už existuje');

    $hash = password_hash($password, PASSWORD_DEFAULT);
    q('INSERT INTO streamdeck_users (email, username, password_hash) VALUES (?,?,?)', [$email, $username, $hash]);
    $id = (int)db()->lastInsertId();
    $s = create_session($id, str_or_null(input('device_uid'), 64), str_or_null(input('platform'), 16));
    $u = q('SELECT * FROM streamdeck_users WHERE id = ?', [$id])->fetch();
    respond(201, ['ok' => true, 'user' => public_user($u)] + $s);
}

function auth_login(): void
{
    rate_limit('login', 20, 600);
    require_fields(['login', 'password']);
    $login = trim((string)input('login'));
    $u = q('SELECT * FROM streamdeck_users WHERE (email = ? OR username = ?) AND is_active = 1',
        [strtolower($login), $login])->fetch();
    if (!$u || !password_verify((string)input('password'), $u['password_hash'])) {
        fail(401, 'BAD_CREDENTIALS', 'Nesprávne meno alebo heslo');
    }
    if (password_needs_rehash($u['password_hash'], PASSWORD_DEFAULT)) {
        q('UPDATE streamdeck_users SET password_hash = ? WHERE id = ?', [password_hash((string)input('password'), PASSWORD_DEFAULT), $u['id']]);
    }
    $s = create_session((int)$u['id'], str_or_null(input('device_uid'), 64), str_or_null(input('platform'), 16));
    ok(['user' => public_user($u)] + $s);
}

function auth_logout(): void
{
    $t = bearer_token();
    if ($t) q('DELETE FROM streamdeck_sessions WHERE token_hash = ?', [hash_token($t)]);
    ok();
}

function auth_change_password(): void
{
    $u = auth_user();
    require_fields(['old_password', 'new_password']);
    $row = q('SELECT password_hash FROM streamdeck_users WHERE id = ?', [$u['id']])->fetch();
    if (!password_verify((string)input('old_password'), $row['password_hash'])) fail(401, 'BAD_CREDENTIALS', 'Nesprávne heslo');
    if (mb_strlen((string)input('new_password')) < 8) fail(422, 'VALIDATION', 'Heslo musí mať aspoň 8 znakov');
    q('UPDATE streamdeck_users SET password_hash = ? WHERE id = ?', [password_hash((string)input('new_password'), PASSWORD_DEFAULT), $u['id']]);
    // odhlásiť ostatné relácie a zrušiť biometriu
    q('DELETE FROM streamdeck_sessions WHERE user_id = ? AND id <> ?', [$u['id'], $u['session_id']]);
    q('DELETE FROM streamdeck_biometric_tokens WHERE user_id = ?', [$u['id']]);
    ok();
}

function bio_enable(): void
{
    $u = auth_user();
    require_fields(['device_uid']);
    $dev = (string)input('device_uid');
    if (!valid_uid($dev)) fail(422, 'VALIDATION', 'Neplatné device_uid');
    $token = random_token(48);
    q('INSERT INTO streamdeck_biometric_tokens (user_id, device_uid, token_hash) VALUES (?,?,?)
       ON DUPLICATE KEY UPDATE token_hash = VALUES(token_hash), created_at = NOW()', [$u['id'], $dev, hash_token($token)]);
    ok(['bio_token' => $token, 'user_id' => (int)$u['id']]);
}

function bio_login(): void
{
    rate_limit('bio', 30, 600);
    require_fields(['device_uid', 'bio_token', 'user_id']);
    $userId = (int)input('user_id');
    $row = q('SELECT b.id AS bio_id, b.token_hash FROM streamdeck_biometric_tokens b JOIN streamdeck_users u ON u.id = b.user_id
              WHERE b.user_id = ? AND b.device_uid = ? AND u.is_active = 1',
        [$userId, (string)input('device_uid')])->fetch();
    if (!$row || !hash_equals((string)$row['token_hash'], hash_token((string)input('bio_token')))) {
        fail(401, 'BAD_CREDENTIALS', 'Biometrické prihlásenie nie je platné, prihlás sa heslom');
    }
    q('UPDATE streamdeck_biometric_tokens SET last_used_at = NOW() WHERE id = ?', [$row['bio_id']]);
    $u = q('SELECT * FROM streamdeck_users WHERE id = ?', [$userId])->fetch();
    $s = create_session($userId, (string)input('device_uid'), 'android');
    ok(['user' => public_user($u)] + $s);
}

function bio_disable(): void
{
    $u = auth_user();
    q('DELETE FROM streamdeck_biometric_tokens WHERE user_id = ? AND device_uid = ?', [$u['id'], (string)input('device_uid', '')]);
    ok();
}

/* ----------------------------- DEVICES ---------------------------- */

function devices_list(): void
{
    $u = auth_user();
    $rows = q('SELECT device_uid, name, platform, udp_secret, last_ip, udp_port, app_version, created_at, last_seen_at
               FROM streamdeck_devices WHERE user_id = ? ORDER BY platform DESC, name', [$u['id']])->fetchAll();
    foreach ($rows as &$r) { $r['udp_port'] = $r['udp_port'] !== null ? (int)$r['udp_port'] : null; }
    ok(['devices' => $rows]);
}

function devices_register(): void
{
    $u = auth_user();
    require_fields(['device_uid', 'name', 'platform']);
    $uid = (string)input('device_uid');
    $platform = (string)input('platform');
    if (!valid_uid($uid)) fail(422, 'VALIDATION', 'Neplatné device_uid');
    if (!in_array($platform, ['android', 'windows'], true)) fail(422, 'VALIDATION', 'Neplatná platforma');

    $existing = q('SELECT id, udp_secret FROM streamdeck_devices WHERE user_id = ? AND device_uid = ?', [$u['id'], $uid])->fetch();
    $secret = $existing['udp_secret'] ?? null;
    if ($platform === 'windows' && (!$secret || input('rotate_secret'))) {
        $secret = base64_encode(random_bytes(32));
    }
    $params = [
        str_or_null(input('name'), 100), $secret,
        str_or_null(input('ip') ?? client_ip(), 45),
        input('udp_port') !== null ? (int)input('udp_port') : null,
        str_or_null(input('app_version'), 32),
    ];
    if ($existing) {
        q('UPDATE streamdeck_devices SET name=?, udp_secret=?, last_ip=?, udp_port=?, app_version=?, last_seen_at=NOW() WHERE id=?',
            array_merge($params, [$existing['id']]));
    } else {
        q('INSERT INTO streamdeck_devices (name, udp_secret, last_ip, udp_port, app_version, user_id, device_uid, platform, last_seen_at)
           VALUES (?,?,?,?,?,?,?,?,NOW())', array_merge($params, [$u['id'], $uid, $platform]));
    }
    ok(['device_uid' => $uid, 'udp_secret' => $secret, 'user_id' => (int)$u['id']]);
}

function devices_delete(string $uid): void
{
    $u = auth_user();
    q('DELETE FROM streamdeck_devices WHERE user_id = ? AND device_uid = ?', [$u['id'], $uid]);
    ok();
}

/* ---------------------------- PROFILES ---------------------------- */

function profiles_list(): void
{
    $u = auth_user();
    $rows = q('SELECT uid, name, grid_rows, grid_cols, sort_order, revision, updated_at
               FROM streamdeck_profiles WHERE user_id = ? ORDER BY sort_order, id', [$u['id']])->fetchAll();
    ok(['profiles' => $rows]);
}

function load_profile(int $userId, string $uid): ?array
{
    $p = q('SELECT * FROM streamdeck_profiles WHERE user_id = ? AND uid = ?', [$userId, $uid])->fetch();
    if (!$p) return null;
    $pages = q('SELECT * FROM streamdeck_pages WHERE profile_id = ? ORDER BY sort_order, id', [$p['id']])->fetchAll();
    $outPages = [];
    foreach ($pages as $pg) {
        $btns = q('SELECT * FROM streamdeck_buttons WHERE page_id = ? ORDER BY position', [$pg['id']])->fetchAll();
        $outBtns = [];
        foreach ($btns as $b) {
            $outBtns[] = [
                'uid' => $b['uid'], 'position' => (int)$b['position'], 'kind' => $b['kind'],
                'label' => $b['label'], 'label_pos' => $b['label_pos'], 'font_size' => (int)$b['font_size'],
                'text_color' => $b['text_color'], 'bg_color' => $b['bg_color'],
                'icon_type' => $b['icon_type'], 'icon_value' => $b['icon_value'], 'icon_data' => $b['icon_data'],
                'target_uid' => $b['target_uid'],
                'actions' => $b['actions'] ? json_decode($b['actions'], true) : [],
                'is_toggle' => (bool)$b['is_toggle'], 'alt_label' => $b['alt_label'],
                'alt_icon_value' => $b['alt_icon_value'], 'alt_bg_color' => $b['alt_bg_color'],
                'alt_actions' => $b['alt_actions'] ? json_decode($b['alt_actions'], true) : [],
                'host_uid' => $b['host_uid'],
            ];
        }
        $outPages[] = [
            'uid' => $pg['uid'], 'parent_uid' => $pg['parent_uid'], 'name' => $pg['name'],
            'is_folder' => (bool)$pg['is_folder'], 'sort_order' => (int)$pg['sort_order'], 'buttons' => $outBtns,
        ];
    }
    return [
        'uid' => $p['uid'], 'name' => $p['name'], 'rows' => (int)$p['grid_rows'], 'cols' => (int)$p['grid_cols'],
        'sort_order' => (int)$p['sort_order'], 'revision' => (int)$p['revision'],
        'settings' => $p['settings'] ? json_decode($p['settings'], true) : new stdClass(),
        'updated_at' => $p['updated_at'], 'pages' => $outPages,
    ];
}

function profiles_get(string $uid): void
{
    $u = auth_user();
    if ($uid === 'all') {
        $uids = q('SELECT uid FROM streamdeck_profiles WHERE user_id = ? ORDER BY sort_order, id', [$u['id']])->fetchAll(PDO::FETCH_COLUMN);
        ok(['profiles' => array_map(fn($x) => load_profile((int)$u['id'], $x), $uids)]);
    }
    $p = load_profile((int)$u['id'], $uid);
    if (!$p) fail(404, 'NOT_FOUND', 'Profil neexistuje');
    ok(['profile' => $p]);
}

function profiles_save(string $uid): void
{
    $u = auth_user();
    if (!valid_uid($uid)) fail(422, 'VALIDATION', 'Neplatné uid');
    $d = body();
    $rows = max(1, min(10, (int)($d['rows'] ?? 3)));
    $cols = max(1, min(10, (int)($d['cols'] ?? 5)));
    $name = str_or_null($d['name'] ?? 'Profil', 100);
    $pages = is_array($d['pages'] ?? null) ? $d['pages'] : [];
    if (count($pages) > 200) fail(422, 'VALIDATION', 'Príliš veľa stránok');

    $pdo = db();
    $pdo->beginTransaction();
    try {
        $existing = q('SELECT id, revision FROM streamdeck_profiles WHERE user_id = ? AND uid = ? FOR UPDATE', [$u['id'], $uid])->fetch();
        if ($existing && isset($d['base_revision']) && empty($d['force']) && (int)$d['base_revision'] !== (int)$existing['revision']) {
            $pdo->rollBack();
            respond(409, ['ok' => false, 'error' => 'CONFLICT', 'message' => 'Profil bol medzitým zmenený', 'revision' => (int)$existing['revision']]);
        }
        $settings = isset($d['settings']) ? json_encode($d['settings'], JSON_UNESCAPED_UNICODE) : null;
        if ($existing) {
            $pid = (int)$existing['id'];
            q('UPDATE streamdeck_profiles SET name=?, grid_rows=?, grid_cols=?, sort_order=?, settings=?, revision=revision+1 WHERE id=?',
                [$name, $rows, $cols, (int)($d['sort_order'] ?? 0), $settings, $pid]);
            q('DELETE FROM streamdeck_pages WHERE profile_id = ?', [$pid]); // kaskádovo zmaže aj tlačidlá
        } else {
            q('INSERT INTO streamdeck_profiles (user_id, uid, name, grid_rows, grid_cols, sort_order, settings) VALUES (?,?,?,?,?,?,?)',
                [$u['id'], $uid, $name, $rows, $cols, (int)($d['sort_order'] ?? 0), $settings]);
            $pid = (int)$pdo->lastInsertId();
        }
        $insPage = $pdo->prepare('INSERT INTO streamdeck_pages (profile_id, uid, parent_uid, name, is_folder, sort_order) VALUES (?,?,?,?,?,?)');
        $insBtn = $pdo->prepare('INSERT INTO streamdeck_buttons
            (page_id, uid, position, kind, label, label_pos, font_size, text_color, bg_color, icon_type, icon_value, icon_data,
             target_uid, actions, is_toggle, alt_label, alt_icon_value, alt_bg_color, alt_actions, host_uid)
            VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)');
        foreach ($pages as $i => $pg) {
            if (!valid_uid($pg['uid'] ?? null)) continue;
            $insPage->execute([$pid, $pg['uid'], valid_uid($pg['parent_uid'] ?? null) ? $pg['parent_uid'] : null,
                str_or_null($pg['name'] ?? ('Strana ' . ($i + 1)), 100), !empty($pg['is_folder']) ? 1 : 0, (int)($pg['sort_order'] ?? $i)]);
            $pageId = (int)$pdo->lastInsertId();
            foreach (($pg['buttons'] ?? []) as $b) {
                if (!valid_uid($b['uid'] ?? null)) continue;
                $icon = isset($b['icon_data']) && strlen((string)$b['icon_data']) <= 2_000_000 ? $b['icon_data'] : null;
                $insBtn->execute([
                    $pageId, $b['uid'], max(0, (int)($b['position'] ?? 0)), str_or_null($b['kind'] ?? 'action', 16),
                    str_or_null($b['label'] ?? null, 100), str_or_null($b['label_pos'] ?? 'bottom', 8),
                    max(6, min(40, (int)($b['font_size'] ?? 12))),
                    str_or_null($b['text_color'] ?? null, 9), str_or_null($b['bg_color'] ?? null, 9),
                    str_or_null($b['icon_type'] ?? null, 16), str_or_null($b['icon_value'] ?? null, 100), $icon,
                    valid_uid($b['target_uid'] ?? null) ? $b['target_uid'] : null,
                    json_encode($b['actions'] ?? [], JSON_UNESCAPED_UNICODE),
                    !empty($b['is_toggle']) ? 1 : 0, str_or_null($b['alt_label'] ?? null, 100),
                    str_or_null($b['alt_icon_value'] ?? null, 100), str_or_null($b['alt_bg_color'] ?? null, 9),
                    json_encode($b['alt_actions'] ?? [], JSON_UNESCAPED_UNICODE),
                    valid_uid($b['host_uid'] ?? null) ? $b['host_uid'] : null,
                ]);
            }
        }
        $pdo->commit();
    } catch (Throwable $e) {
        if ($pdo->inTransaction()) $pdo->rollBack();
        throw $e;
    }
    $rev = (int)q('SELECT revision FROM streamdeck_profiles WHERE id = ?', [$pid])->fetchColumn();
    ok(['uid' => $uid, 'revision' => $rev]);
}

function profiles_delete(string $uid): void
{
    $u = auth_user();
    q('DELETE FROM streamdeck_profiles WHERE user_id = ? AND uid = ?', [$u['id'], $uid]);
    ok();
}

/* ---------------------------- SETTINGS ---------------------------- */

function settings_get(): void
{
    $u = auth_user();
    $rows = q('SELECT skey, svalue FROM streamdeck_settings WHERE user_id = ?', [$u['id']])->fetchAll();
    $out = [];
    foreach ($rows as $r) $out[$r['skey']] = json_decode((string)$r['svalue'], true);
    ok(['settings' => (object)$out]);
}

function settings_put(): void
{
    $u = auth_user();
    $n = 0;
    foreach (body() as $k => $v) {
        if (!preg_match('/^[a-z0-9_.]{1,64}$/', (string)$k) || ++$n > 100) continue;
        q('INSERT INTO streamdeck_settings (user_id, skey, svalue) VALUES (?,?,?) ON DUPLICATE KEY UPDATE svalue = VALUES(svalue)',
            [$u['id'], $k, json_encode($v, JSON_UNESCAPED_UNICODE)]);
    }
    ok();
}

/* --------------------------- AUTO-UPDATE -------------------------- */

function version_code_from(string $tag): int
{
    if (!preg_match('/(\d+)\.(\d+)\.(\d+)/', $tag, $m)) return 0;
    return (int)$m[1] * 1000000 + (int)$m[2] * 1000 + (int)$m[3];
}

function refresh_from_github(): void
{
    $repo = cfg('github_repo');
    if (!$repo) return;
    $last = q('SELECT MAX(fetched_at) FROM streamdeck_app_versions')->fetchColumn();
    if ($last && strtotime((string)$last) > time() - 600) return; // cache 10 min

    $headers = "User-Agent: streamdeck-api\r\nAccept: application/vnd.github+json\r\n";
    if (cfg('github_token')) $headers .= 'Authorization: Bearer ' . cfg('github_token') . "\r\n";
    $ctx = stream_context_create(['http' => ['header' => $headers, 'timeout' => 6, 'ignore_errors' => true]]);
    $json = @file_get_contents("https://api.github.com/repos/$repo/releases/latest", false, $ctx);
    q('UPDATE streamdeck_app_versions SET fetched_at = NOW()');
    if (!$json) return;
    $rel = json_decode($json, true);
    if (!is_array($rel) || empty($rel['tag_name'])) return;
    $name = ltrim($rel['tag_name'], 'v');
    $code = version_code_from($name);
    foreach (($rel['assets'] ?? []) as $a) {
        $n = strtolower($a['name'] ?? '');
        $platform = str_ends_with($n, '.apk') ? 'android' : (str_ends_with($n, '.exe') ? 'windows' : null);
        if (!$platform) continue;
        q('INSERT INTO streamdeck_app_versions (platform, version_name, version_code, download_url, changelog, published_at, fetched_at)
           VALUES (?,?,?,?,?,?,NOW())
           ON DUPLICATE KEY UPDATE download_url = VALUES(download_url), changelog = VALUES(changelog), fetched_at = NOW()',
            [$platform, $name, $code, $a['browser_download_url'], mb_substr((string)($rel['body'] ?? ''), 0, 5000),
             date('Y-m-d H:i:s', strtotime($rel['published_at'] ?? 'now'))]);
    }
}

function version_latest(): void
{
    $platform = (string)($_GET['platform'] ?? '');
    if (!in_array($platform, ['android', 'windows'], true)) fail(422, 'VALIDATION', 'platform = android|windows');
    try { refresh_from_github(); } catch (Throwable $e) { error_log('StreamDeck update: ' . $e->getMessage()); }
    $v = q('SELECT version_name, version_code, download_url, changelog, mandatory, published_at
            FROM streamdeck_app_versions WHERE platform = ? ORDER BY version_code DESC LIMIT 1', [$platform])->fetch();
    if (!$v) fail(404, 'NOT_FOUND', 'Žiadna verzia');
    $v['version_code'] = (int)$v['version_code'];
    $v['mandatory'] = (bool)$v['mandatory'];
    ok(['platform' => $platform] + $v);
}

/* --------------------------- COMMAND LOG -------------------------- */

function command_log(): void
{
    $u = auth_user();
    $items = body()['items'] ?? [body()];
    $n = 0;
    foreach ($items as $it) {
        if (++$n > 100 || empty($it['summary'])) continue;
        q('INSERT INTO streamdeck_command_log (user_id, host_uid, client_uid, button_uid, summary, ok) VALUES (?,?,?,?,?,?)', [
            $u['id'], str_or_null($it['host_uid'] ?? '', 64), str_or_null($it['client_uid'] ?? null, 64),
            str_or_null($it['button_uid'] ?? null, 64), str_or_null($it['summary'], 255), !empty($it['ok']) ? 1 : 0,
        ]);
    }
    ok();
}

function command_list(): void
{
    $u = auth_user();
    $rows = q('SELECT host_uid, client_uid, button_uid, summary, ok, created_at FROM streamdeck_command_log
               WHERE user_id = ? ORDER BY id DESC LIMIT 200', [$u['id']])->fetchAll();
    ok(['commands' => $rows]);
}
