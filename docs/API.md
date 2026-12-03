# StreamDeck REST API

Základná adresa: `https://domena.sk/api/index.php` – routa sa posiela ako `?r=auth/login`
(alebo `/api/auth/login`, ak funguje `.htaccess` rewrite).
Telo požiadaviek aj odpovede sú JSON. Autorizácia: hlavička `Authorization: Bearer <token>`.
Každá odpoveď obsahuje `ok: true|false`; pri chybe aj `error` (kód) a `message`.

| Metóda | Routa | Auth | Popis |
|--------|-------|------|-------|
| GET | `health` | – | Stav API |
| POST | `auth/register` | – | `{email, username, password, device_uid?, platform?}` → `{user, token, expires_at}` |
| POST | `auth/login` | – | `{login, password, device_uid?, platform?}` → `{user, token, expires_at}` |
| POST | `auth/logout` | ✔ | Zruší token |
| GET | `auth/me` | ✔ | Aktuálny používateľ |
| POST | `auth/password` | ✔ | `{old_password, new_password}` |
| POST | `auth/biometric/enable` | ✔ | `{device_uid}` → `{bio_token, user_id}` |
| POST | `auth/biometric/login` | – | `{device_uid, user_id, bio_token}` → `{user, token}` |
| POST | `auth/biometric/disable` | ✔ | `{device_uid}` |
| GET | `devices` | ✔ | Zariadenia používateľa (Windows hosty aj s `udp_secret`) |
| POST | `devices/register` | ✔ | `{device_uid, name, platform, ip?, udp_port?, app_version?}` → `{udp_secret}` |
| DELETE | `devices/{uid}` | ✔ | Odstráni zariadenie |
| GET | `profiles` | ✔ | Zoznam profilov |
| GET | `profiles/all` | ✔ | Všetky profily so stranami a tlačidlami |
| GET | `profiles/{uid}` | ✔ | Jeden profil |
| PUT | `profiles/{uid}` | ✔ | Uloží celý profil (strany + tlačidlá). Voliteľne `base_revision` → 409 pri konflikte |
| DELETE | `profiles/{uid}` | ✔ | Zmaže profil |
| GET/PUT | `settings` | ✔ | Kľúč–hodnota nastavenia používateľa |
| GET | `version?platform=android\|windows` | – | Najnovšia verzia (z GitHub Releases, cache 10 min) |
| POST | `commands` | ✔ | História vykonaných príkazov (`{items:[{host_uid, client_uid, button_uid, summary, ok}]}`) |
| GET | `commands` | ✔ | Posledných 200 príkazov |

Heslá sa ukladajú cez `password_hash()` (bcrypt), tokeny len ako SHA-256 hash.
