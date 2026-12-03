<?php
// Skopíruj tento súbor ako config.php a doplň údaje. config.php sa NIKDY necommituje.
return [
    'db' => [
        'host'    => 'localhost',
        'name'    => 'database_name',
        'user'    => 'database_user',
        'pass'    => 'database_password',
        'charset' => 'utf8mb4',
    ],
    // Náhodný reťazec (min. 32 znakov) – chráni install.php
    'install_key' => 'CHANGE_ME_RANDOM_STRING',
    // GitHub repozitár, z ktorého sa berú releasy pre autoupdate
    'github_repo' => 'richardgogola12/streamDeck',
    // Voliteľný GitHub token (len pri limite API). Nechaj prázdne.
    'github_token' => '',
    // Platnosť session tokenu v dňoch
    'session_days' => 30,
    // Povolené CORS originy ('*' = všetky)
    'cors' => '*',
];
