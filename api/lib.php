<?php
declare(strict_types=1);

if (!defined('STREAMDECK_API')) { http_response_code(403); exit; }

function cfg(?string $key = null)
{
    static $config = null;
    if ($config === null) {
        $file = __DIR__ . '/config.php';
        if (!is_file($file)) {
            fail(500, 'CONFIG_MISSING', 'Chýba api/config.php – skopíruj config.example.php');
        }
        $config = require $file;
    }
    return $key === null ? $config : ($config[$key] ?? null);
}

function db(): PDO
{
    static $pdo = null;
    if ($pdo === null) {
        $c = cfg('db');
        $dsn = sprintf('mysql:host=%s;dbname=%s;charset=%s', $c['host'], $c['name'], $c['charset'] ?? 'utf8mb4');
        try {
            $pdo = new PDO($dsn, $c['user'], $c['pass'], [
                PDO::ATTR_ERRMODE => PDO::ERRMODE_EXCEPTION,
                PDO::ATTR_DEFAULT_FETCH_MODE => PDO::FETCH_ASSOC,
                PDO::ATTR_EMULATE_PREPARES => false,
            ]);
        } catch (PDOException $e) {
            error_log('StreamDeck DB: ' . $e->getMessage());
            fail(500, 'DB_ERROR', 'Databáza nie je dostupná');
        }
    }
    return $pdo;
}

function q(string $sql, array $params = []): PDOStatement
{
    $st = db()->prepare($sql);
    $st->execute($params);
    return $st;
}

function respond(int $code, $data): void
{
    http_response_code($code);
    header('Content-Type: application/json; charset=utf-8');
    echo json_encode($data, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES);
    exit;
}

function ok($data = []): void { respond(200, ['ok' => true] + (is_array($data) ? $data : ['data' => $data])); }

function fail(int $code, string $err, string $msg = ''): void
{
    respond($code, ['ok' => false, 'error' => $err, 'message' => $msg]);
}

function body(): array
{
    static $b = null;
    if ($b === null) {
        $raw = file_get_contents('php://input') ?: '';
        $b = $raw !== '' ? json_decode($raw, true) : [];
        if (!is_array($b)) { $b = $_POST ?: []; }
    }
    return $b;
}

function input(string $key, $default = null)
{
    $b = body();
    return array_key_exists($key, $b) ? $b[$key] : ($_GET[$key] ?? $default);
}

function require_fields(array $fields): void
{
    foreach ($fields as $f) {
        $v = input($f);
        if ($v === null || (is_string($v) && trim($v) === '')) {
            fail(422, 'VALIDATION', "Chýba pole: $f");
        }
    }
}

function random_token(int $bytes = 32): string
{
    return rtrim(strtr(base64_encode(random_bytes($bytes)), '+/', '-_'), '=');
}

function hash_token(string $t): string { return hash('sha256', $t); }

function client_ip(): string { return substr($_SERVER['REMOTE_ADDR'] ?? '', 0, 45); }

function bearer_token(): ?string
{
    $h = $_SERVER['HTTP_AUTHORIZATION'] ?? $_SERVER['REDIRECT_HTTP_AUTHORIZATION'] ?? '';
    if ($h === '' && function_exists('apache_request_headers')) {
        $hs = array_change_key_case(apache_request_headers(), CASE_LOWER);
        $h = $hs['authorization'] ?? '';
    }
    if (preg_match('/Bearer\s+(\S+)/i', $h, $m)) return $m[1];
    return $_SERVER['HTTP_X_AUTH_TOKEN'] ?? null;
}

function create_session(int $userId, ?string $deviceUid, ?string $platform): array
{
    $token = random_token(32);
    $days = (int)(cfg('session_days') ?: 30);
    $expires = (new DateTimeImmutable("+{$days} days"))->format('Y-m-d H:i:s');
    q('INSERT INTO streamdeck_sessions (user_id, token_hash, device_uid, platform, ip, user_agent, expires_at, last_used_at)
       VALUES (?,?,?,?,?,?,?,NOW())', [
        $userId, hash_token($token), $deviceUid, $platform, client_ip(),
        substr($_SERVER['HTTP_USER_AGENT'] ?? '', 0, 255), $expires,
    ]);
    q('UPDATE streamdeck_users SET last_login_at = NOW() WHERE id = ?', [$userId]);
    return ['token' => $token, 'expires_at' => $expires];
}

function auth_user(): array
{
    $t = bearer_token();
    if (!$t) fail(401, 'UNAUTHORIZED', 'Chýba token');
    $row = q('SELECT s.id AS session_id, s.device_uid, u.id, u.email, u.username, u.created_at
              FROM streamdeck_sessions s JOIN streamdeck_users u ON u.id = s.user_id
              WHERE s.token_hash = ? AND s.expires_at > NOW() AND u.is_active = 1', [hash_token($t)])->fetch();
    if (!$row) fail(401, 'UNAUTHORIZED', 'Neplatný alebo expirovaný token');
    q('UPDATE streamdeck_sessions SET last_used_at = NOW() WHERE id = ?', [$row['session_id']]);
    return $row;
}

function public_user(array $u): array
{
    return ['id' => (int)$u['id'], 'email' => $u['email'], 'username' => $u['username'], 'created_at' => $u['created_at']];
}

/** Jednoduchý rate-limit pre login (súborový, bez DB). */
function rate_limit(string $bucket, int $max, int $windowSec): void
{
    $file = sys_get_temp_dir() . '/sd_rl_' . hash('sha1', $bucket . client_ip());
    $now = time();
    $hits = [];
    if (is_file($file)) {
        $hits = array_filter(explode(',', (string)file_get_contents($file)), fn($t) => (int)$t > $now - $windowSec);
    }
    if (count($hits) >= $max) fail(429, 'RATE_LIMIT', 'Príliš veľa pokusov, skús neskôr');
    $hits[] = $now;
    @file_put_contents($file, implode(',', $hits));
}

function valid_uid($s): bool { return is_string($s) && preg_match('/^[A-Za-z0-9_\-]{1,64}$/', $s) === 1; }

function str_or_null($v, int $max): ?string
{
    if ($v === null) return null;
    $s = (string)$v;
    return mb_substr($s, 0, $max);
}
