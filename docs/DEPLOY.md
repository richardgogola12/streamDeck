# Nasadenie

## 1. PHP API + MySQL

Požiadavky: PHP 8.0+ s `pdo_mysql`, MySQL 5.7+/MariaDB 10.3+, HTTPS.

1. Nahraj obsah priečinka `api/` na webhosting do priečinka `streamdeck/` (adresa API: `http://rgogola-wms.eu/streamdeck/index.php`).
2. Na serveri skopíruj `config.example.php` → `config.php` a vyplň prístup k DB
   (host, názov DB, používateľ, heslo) a náhodný `install_key`.
   **`config.php` nikdy nedávaj do gitu** – je v `.gitignore`.
3. Vytvor tabuľky jedným z dvoch spôsobov:
   * otvor `http://rgogola-wms.eu/streamdeck/install.php?key=TVOJ_INSTALL_KEY` (potom `install.php` zmaž), alebo
   * v phpMyAdmin importuj `api/schema.sql`.
4. Over: `http://rgogola-wms.eu/streamdeck/index.php?r=health` → `{"ok":true,...}`.

> Ak MySQL beží na inom serveri ako PHP, databáza musí povoliť vzdialené pripojenie z IP webhostingu.

## 2. GitHub – podpisovanie APK a adresa API

V repozitári: **Settings → Secrets and variables → Actions**

*Secrets* (pre stabilný podpis APK, inak autoupdate Androidu nebude fungovať):

| Názov | Hodnota |
|-------|---------|
| `ANDROID_KEYSTORE_BASE64` | keystore zakódovaný v base64 |
| `ANDROID_KEYSTORE_PASSWORD` | heslo keystore |
| `ANDROID_KEY_ALIAS` | alias kľúča |
| `ANDROID_KEY_PASSWORD` | heslo kľúča |

Vlastný keystore: `keytool -genkeypair -keystore release.jks -alias streamdeck -keyalg RSA -keysize 2048 -validity 10000`
a `base64 -w0 release.jks`.

*Variables*: `API_BASE_URL` = `https://tvoja-domena/api/index.php` – vloží sa do aplikácií ako predvolená adresa
(dá sa zmeniť aj v aplikácii).

## 3. Build a Release

Každý push do `main` spustí workflow **Build & Release**: zostaví APK a Windows .exe a vytvorí GitHub Release
`v1.0.<číslo buildu>`. API endpoint `version` si najnovší release načíta sám a aplikácie sa podľa neho aktualizujú.

## 4. Windows

* Spusti `StreamDeckHost-x.y.z.exe` (nevyžaduje inštaláciu ani .NET).
* Pri prvom spustení povoľ prístup v sieti (firewall) pre súkromné siete.
* Nastavenia sa ukladajú do `appsettings.json` vedľa .exe, logy do `log/<dátum>/`.
