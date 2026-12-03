-- StreamDeck – MySQL schéma (MySQL 5.7+ / MariaDB 10.3+)
-- Všetky tabuľky majú prefix streamdeck_

SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS streamdeck_users (
    id            INT UNSIGNED NOT NULL AUTO_INCREMENT,
    email         VARCHAR(190) NOT NULL,
    username      VARCHAR(64)  NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_login_at DATETIME     NULL,
    is_active     TINYINT(1)   NOT NULL DEFAULT 1,
    PRIMARY KEY (id),
    UNIQUE KEY uq_streamdeck_users_email (email),
    UNIQUE KEY uq_streamdeck_users_username (username)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS streamdeck_sessions (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id     INT UNSIGNED NOT NULL,
    token_hash  CHAR(64)     NOT NULL,
    device_uid  VARCHAR(64)  NULL,
    platform    VARCHAR(16)  NULL,
    ip          VARCHAR(45)  NULL,
    user_agent  VARCHAR(255) NULL,
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_used_at DATETIME    NULL,
    expires_at  DATETIME     NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_streamdeck_sessions_token (token_hash),
    KEY ix_streamdeck_sessions_user (user_id),
    CONSTRAINT fk_streamdeck_sessions_user FOREIGN KEY (user_id) REFERENCES streamdeck_users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Tokeny pre prihlásenie odtlačkom prsta (uložené len ako hash)
CREATE TABLE IF NOT EXISTS streamdeck_biometric_tokens (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id     INT UNSIGNED NOT NULL,
    device_uid  VARCHAR(64)  NOT NULL,
    token_hash  CHAR(64)     NOT NULL,
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_used_at DATETIME    NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_streamdeck_bio_device (user_id, device_uid),
    CONSTRAINT fk_streamdeck_bio_user FOREIGN KEY (user_id) REFERENCES streamdeck_users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Zariadenia (Android klienti aj Windows hosty)
CREATE TABLE IF NOT EXISTS streamdeck_devices (
    id          INT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id     INT UNSIGNED NOT NULL,
    device_uid  VARCHAR(64)  NOT NULL,
    name        VARCHAR(100) NOT NULL,
    platform    ENUM('android','windows') NOT NULL,
    udp_secret  VARCHAR(64)  NULL,
    last_ip     VARCHAR(45)  NULL,
    udp_port    SMALLINT UNSIGNED NULL,
    app_version VARCHAR(32)  NULL,
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    last_seen_at DATETIME    NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_streamdeck_devices_uid (user_id, device_uid),
    CONSTRAINT fk_streamdeck_devices_user FOREIGN KEY (user_id) REFERENCES streamdeck_users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Profily (sady tlačidiel)
CREATE TABLE IF NOT EXISTS streamdeck_profiles (
    id          INT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id     INT UNSIGNED NOT NULL,
    uid         VARCHAR(64)  NOT NULL,
    name        VARCHAR(100) NOT NULL,
    grid_rows   TINYINT UNSIGNED NOT NULL DEFAULT 3,
    grid_cols   TINYINT UNSIGNED NOT NULL DEFAULT 5,
    sort_order  INT NOT NULL DEFAULT 0,
    revision    INT UNSIGNED NOT NULL DEFAULT 1,
    settings    TEXT NULL,
    created_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uq_streamdeck_profiles_uid (user_id, uid),
    CONSTRAINT fk_streamdeck_profiles_user FOREIGN KEY (user_id) REFERENCES streamdeck_users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Stránky a zložky (zložka = stránka s parent_uid)
CREATE TABLE IF NOT EXISTS streamdeck_pages (
    id          INT UNSIGNED NOT NULL AUTO_INCREMENT,
    profile_id  INT UNSIGNED NOT NULL,
    uid         VARCHAR(64)  NOT NULL,
    parent_uid  VARCHAR(64)  NULL,
    name        VARCHAR(100) NOT NULL,
    is_folder   TINYINT(1)   NOT NULL DEFAULT 0,
    sort_order  INT NOT NULL DEFAULT 0,
    PRIMARY KEY (id),
    UNIQUE KEY uq_streamdeck_pages_uid (profile_id, uid),
    CONSTRAINT fk_streamdeck_pages_profile FOREIGN KEY (profile_id) REFERENCES streamdeck_profiles(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Tlačidlá
CREATE TABLE IF NOT EXISTS streamdeck_buttons (
    id          INT UNSIGNED NOT NULL AUTO_INCREMENT,
    page_id     INT UNSIGNED NOT NULL,
    uid         VARCHAR(64)  NOT NULL,
    position    SMALLINT UNSIGNED NOT NULL,
    kind        VARCHAR(16)  NOT NULL DEFAULT 'action', -- action|folder|back|next_page|prev_page|profile
    label       VARCHAR(100) NULL,
    label_pos   VARCHAR(8)   NOT NULL DEFAULT 'bottom',
    font_size   TINYINT UNSIGNED NOT NULL DEFAULT 12,
    text_color  VARCHAR(9)   NULL,
    bg_color    VARCHAR(9)   NULL,
    icon_type   VARCHAR(16)  NULL,  -- emoji|material|image
    icon_value  VARCHAR(100) NULL,
    icon_data   MEDIUMTEXT   NULL,  -- base64 PNG vlastnej ikony
    target_uid  VARCHAR(64)  NULL,  -- zložka / profil
    actions     MEDIUMTEXT   NULL,  -- JSON pole akcií
    is_toggle   TINYINT(1)   NOT NULL DEFAULT 0,
    alt_label   VARCHAR(100) NULL,
    alt_icon_value VARCHAR(100) NULL,
    alt_bg_color VARCHAR(9)  NULL,
    alt_actions MEDIUMTEXT   NULL,
    host_uid    VARCHAR(64)  NULL,  -- konkrétny PC (NULL = aktívny)
    PRIMARY KEY (id),
    UNIQUE KEY uq_streamdeck_buttons_uid (page_id, uid),
    CONSTRAINT fk_streamdeck_buttons_page FOREIGN KEY (page_id) REFERENCES streamdeck_pages(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Nastavenia používateľa (téma, aktívny profil...)
CREATE TABLE IF NOT EXISTS streamdeck_settings (
    user_id     INT UNSIGNED NOT NULL,
    skey        VARCHAR(64)  NOT NULL,
    svalue      TEXT NULL,
    updated_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id, skey),
    CONSTRAINT fk_streamdeck_settings_user FOREIGN KEY (user_id) REFERENCES streamdeck_users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Verzie aplikácií pre autoupdate (cache GitHub Releases alebo ručne zadané)
CREATE TABLE IF NOT EXISTS streamdeck_app_versions (
    id            INT UNSIGNED NOT NULL AUTO_INCREMENT,
    platform      ENUM('android','windows') NOT NULL,
    version_name  VARCHAR(32)  NOT NULL,
    version_code  INT UNSIGNED NOT NULL,
    download_url  VARCHAR(500) NOT NULL,
    changelog     TEXT NULL,
    mandatory     TINYINT(1) NOT NULL DEFAULT 0,
    published_at  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    fetched_at    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uq_streamdeck_versions (platform, version_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- História vykonaných príkazov (voliteľné, posiela Windows host)
CREATE TABLE IF NOT EXISTS streamdeck_command_log (
    id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    user_id     INT UNSIGNED NOT NULL,
    host_uid    VARCHAR(64)  NOT NULL,
    client_uid  VARCHAR(64)  NULL,
    button_uid  VARCHAR(64)  NULL,
    summary     VARCHAR(255) NOT NULL,
    ok          TINYINT(1)   NOT NULL DEFAULT 1,
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY ix_streamdeck_cmdlog_user (user_id, created_at),
    CONSTRAINT fk_streamdeck_cmdlog_user FOREIGN KEY (user_id) REFERENCES streamdeck_users(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
