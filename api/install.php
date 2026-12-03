<?php
/**
 * Jednorazová inštalácia tabuliek: otvor v prehliadači
 *   https://tvoja-domena/api/install.php?key=INSTALL_KEY
 * Po úspešnej inštalácii tento súbor zo servera zmaž.
 */
declare(strict_types=1);
define('STREAMDECK_API', true);
require __DIR__ . '/lib.php';

$key = (string)($_GET['key'] ?? '');
$expected = (string)cfg('install_key');
if ($expected === '' || $expected === 'CHANGE_ME_RANDOM_STRING' || !hash_equals($expected, $key)) {
    fail(403, 'FORBIDDEN', 'Neplatný install_key');
}
$sql = file_get_contents(__DIR__ . '/schema.sql');
$sql = preg_replace('/^--.*$/m', '', $sql);
$done = [];
foreach (array_filter(array_map('trim', explode(';', $sql))) as $stmt) {
    db()->exec($stmt);
    if (preg_match('/CREATE TABLE IF NOT EXISTS (\w+)/', $stmt, $m)) $done[] = $m[1];
}
ok(['created_or_existing' => $done]);
