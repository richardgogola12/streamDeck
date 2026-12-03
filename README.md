# StreamDeck

Vlastný „Stream Deck“: **Android telefón/tablet** slúži ako panel tlačidiel a **Windows aplikácia** prijíma príkazy cez **UDP** a vykonáva ich (skratky, spúšťanie aplikácií, médiá, makrá…). Účty, zariadenia, profily a tlačidlá sú uložené v **MySQL** cez **PHP REST API**.

```
┌──────────────┐   HTTPS (REST)   ┌──────────────┐   PDO   ┌───────────┐
│  Android app │ ───────────────▶ │   PHP API    │ ──────▶ │  MySQL    │
│  (Kotlin)    │                  │  api/        │         │ streamdeck_* │
└──────┬───────┘                  └──────▲───────┘         └───────────┘
       │ UDP 51234 (EXEC/ACK, HMAC)       │ HTTPS
       │ UDP 51235 (discovery broadcast)  │
┌──────▼───────────────────────────────────┴──┐
│        Windows host (C# .NET 8, tray)       │
│   log/2026-12-03/streamdeck.log …           │
└─────────────────────────────────────────────┘
```

## Štruktúra repozitára

| Priečinok | Obsah |
|-----------|-------|
| `android/` | Android aplikácia (Kotlin, Jetpack Compose, Material 3) |
| `windows/StreamDeckHost/` | Windows aplikácia (C#, .NET 8, WinForms, single-file .exe) |
| `api/` | PHP REST API + `schema.sql` (tabuľky s prefixom `streamdeck_`) |
| `docs/PROTOCOL.md` | Špecifikácia UDP protokolu |
| `docs/API.md` | Zoznam endpointov API |
| `docs/DEPLOY.md` | Postup nasadenia (server, DB, GitHub) |
| `.github/workflows/build.yml` | Build APK + EXE a GitHub Release |

## Funkcie

**Android**
* Registrácia, prihlásenie, **prihlásenie odtlačkom prsta** (BiometricPrompt + Android Keystore)
* **Svetlý / tmavý režim** (alebo podľa systému) + Material You farby
* Profily s vlastnou mriežkou (1–8 × 1–8, predvoľby Mini/Štandard/XL), viac strán (swipe), **zložky** (aj vnorené)
* Tlačidlá: text (pozícia, veľkosť, farba), farba pozadia, **ikony** (≈90 vstavaných, emoji, vlastný obrázok z galérie)
* **Multi-akcie** s pauzami, **prepínače** (dva stavy s vlastným textom/ikonou/farbou/akciami)
* Typy tlačidiel: akcia, zložka, späť, ďalšia/predošlá strana, prepnutie profilu
* Akcie: klávesová skratka, textové makro, spustenie aplikácie, URL, médiá, hlasitosť, systém (zamknúť, uspať, vypnúť, screenshot…), okná, schránka, cmd príkaz, pauza
* Úprava priamo na mriežke (ťuk = upraviť, podržanie = presun), duplikovanie profilov
* Viac PC – automatické vyhľadanie v sieti, výber cieľového PC pre tlačidlo, test spojenia
* **Režim zobrazenia**: len tlačidlá cez celú obrazovku (skryté lišty, tlačidlá vyplnia celý displej alebo čo najväčšie štvorce), tlačidlo Späť aplikáciu nezatvorí, voliteľne pripnutie obrazovky. Ukončenie: 5× ťuknúť do pravého horného rohu a potvrdiť.
* Synchronizácia s databázou (offline cache), autoupdate z GitHub Releases

**Windows**
* Prihlásenie / registrácia, beh v systémovej lište, autoštart so systémom
* UDP server s overovaním podpisu (HMAC-SHA256), ochranou proti replay, ACK a deduplikáciou
* **Logy** v priečinku `log` vedľa .exe, pre každý deň vlastný priečinok: `log/2026-12-03/streamdeck.log`, `commands.log`, `errors.log`
* **Zápis prijatých príkazov do vlastného súboru** (Nastavenia alebo menu v lište → „Zapisovať príkazy do súboru“, dá sa vypnúť). Riadok: `čas<TAB>IP<TAB>zariadenie<TAB>tlačidlo<TAB>akcie`, voliteľne len posledný príkaz (súbor sa prepisuje)
* Autoupdate (stiahne novú .exe a sám sa nahradí)

## Rýchly štart

1. Nasaď API a vytvor tabuľky – pozri [docs/DEPLOY.md](docs/DEPLOY.md).
2. Stiahni z [Releases](../../releases/latest) `StreamDeckHost-x.y.z.exe` (Windows) a `StreamDeck-x.y.z.apk` (Android).
3. Vo Windows aplikácii aj v Androide nastav adresu API (ikona ⚙ na prihlasovacej obrazovke) a prihlás sa **rovnakým účtom**.
4. Telefón a PC musia byť v rovnakej sieti. Windows firewall musí povoliť UDP porty **51234** a **51235** (Windows sa pri prvom spustení opýta).
