# StreamDeck UDP protokol (SDP) – verzia 1

Komunikácia medzi Android aplikáciou (klient) a Windows aplikáciou (host) prebieha cez **UDP** v lokálnej sieti.
Každý paket je jeden **UTF-8 JSON** objekt (max. 60 000 bajtov).

| Port  | Účel                                           |
|-------|------------------------------------------------|
| 51235 | Discovery (broadcast `255.255.255.255`)        |
| 51234 | Príkazy (unicast na IP hosta), predvolený      |

Port príkazov je na Windows nastaviteľný a host ho oznamuje v odpovedi na discovery.

## 1. Obálka paketu

```json
{
  "v": 1,                      // verzia protokolu
  "t": "EXEC",                 // typ správy
  "id": "a1b2c3d4e5f6",        // unikátne ID správy (klient generuje, 8–64 znakov)
  "ts": 1764786000,            // unix čas v sekundách
  "dev": "android-uuid",       // device_uid odosielateľa
  "host": "windows-uuid",      // device_uid cieľového hosta (pri discovery prázdne)
  "body": { ... },             // obsah podľa typu
  "sig": "base64(HMAC-SHA256)" // podpis (okrem DISCOVER / DISCOVER_REPLY)
}
```

### Podpis (autentifikácia)

* Každý Windows host sa po prihlásení zaregistruje cez API (`POST devices/register`) a dostane náhodný
  32-bajtový **secret** (base64). Secret je uložený v tabuľke `streamdeck_devices`.
* Android aplikácia prihlásená pod **tým istým účtom** si cez HTTPS API stiahne zoznam svojich hostov
  aj s ich secretmi (`GET devices`). Párovanie teda prebieha cez účet – nie je potrebné zadávať PIN.
* `sig = base64( HMAC_SHA256( secret, v + "|" + t + "|" + id + "|" + ts + "|" + dev + "|" + host + "|" + canonical(body) ) )`
  kde `canonical(body)` je presne ten reťazec JSON, ktorý je v pakete uložený v poli `body` –
  preto sa `body` posiela ako **reťazec** (JSON zakódovaný do stringu), nie ako vnorený objekt.
  Tým odpadá problém s poradím kľúčov na rôznych platformách.
* Host odmietne správu, ak:
  * podpis nesedí → `ERROR` s kódom `BAD_SIGNATURE`,
  * `|ts - now| > 60 s` → `ERROR` `EXPIRED`,
  * `v` je vyššia ako podporovaná → `ERROR` `UNSUPPORTED_VERSION` (v `body` je `max_v`).
* Odpovede hosta sú podpísané rovnakým secretom, klient ich overuje.

## 2. Typy správ

| Typ              | Smer            | Podpis | Popis |
|------------------|-----------------|--------|-------|
| `DISCOVER`       | klient → broadcast | nie | Hľadanie hostov v sieti |
| `DISCOVER_REPLY` | host → klient   | nie    | `{name, host_uid, port, max_v, app_version, user_id}` |
| `PING`           | klient → host   | áno    | Overenie spojenia |
| `PONG`           | host → klient   | áno    | `{app_version, uptime}` |
| `EXEC`           | klient → host   | áno    | Vykonanie akcií (`{button_id, actions:[...]}`) |
| `ACK`            | host → klient   | áno    | `{ref, ok, error?, results?}` – potvrdenie |
| `ERROR`          | host → klient   | áno*   | `{ref, code, message}` (*pri `BAD_SIGNATURE` nepodpísané) |

## 3. Potvrdzovanie a opakovanie (ACK / retry)

* Klient po odoslaní `EXEC`/`PING` čaká na `ACK`/`PONG` s `body.ref == id`.
* Timeout **400 ms**, maximálne **3 opakovania** s rovnakým `id` (backoff 400 → 800 → 1200 ms).
* Host si pamätá posledných 512 spracovaných `id` (5 minút). Ak príde duplicitné `id`,
  akcie sa **nevykonajú znova**, iba sa znova odošle uložené `ACK` → operácie sú idempotentné.
* `ACK` sa posiela hneď po prijatí a overení; akcie sa vykonávajú asynchrónne v poradí,
  v akom prišli (jedna fronta na hosta).

## 4. Akcie (`body.actions[]`)

Každá akcia je objekt s `type` a parametrami. Multi-akcia = viac akcií za sebou (možno s `delay`).

| `type`    | Parametre | Popis |
|-----------|-----------|-------|
| `hotkey`  | `keys: ["CTRL","SHIFT","ESC"]` | Klávesová skratka (modifikátory + kláves) |
| `text`    | `text: "Ahoj"`, `enter: bool` | Napíše text (Unicode), voliteľne Enter |
| `launch`  | `path`, `args?`, `admin?` | Spustí aplikáciu / súbor / skript |
| `url`     | `url` | Otvorí URL v predvolenom prehliadači |
| `media`   | `cmd: play_pause\|next\|prev\|stop\|vol_up\|vol_down\|mute` | Multimédiá a hlasitosť |
| `volume`  | `level: 0-100` | Nastaví hlasitosť systému |
| `shell`   | `cmd`, `hidden?` | Spustí príkaz v `cmd.exe` |
| `delay`   | `ms` | Pauza v multi-akcii (max 10 000 ms) |
| `system`  | `cmd: lock\|sleep\|shutdown\|restart\|logoff\|screenshot` | Systémové akcie |
| `window`  | `cmd: minimize_all\|alt_tab\|close_active` | Okná |
| `clipboard` | `text` | Vloží text do schránky |

Akcie `folder`, `back`, `next_page`, `prev_page`, `profile` sú len na strane Androidu (navigácia)
a na host sa neposielajú.

Názvy kláves pre `hotkey`: `CTRL, SHIFT, ALT, WIN, A–Z, 0–9, F1–F24, ENTER, ESC, TAB, SPACE,
BACKSPACE, DELETE, INSERT, HOME, END, PAGEUP, PAGEDOWN, UP, DOWN, LEFT, RIGHT, PRINTSCREEN,
CAPSLOCK, NUMLOCK, NUM0–NUM9, PLUS, MINUS, COMMA, PERIOD`.

## 5. Príklad

Klient → host:
```json
{"v":1,"t":"EXEC","id":"7f3c9a01b2","ts":1764786000,"dev":"a-1","host":"w-1",
 "body":"{\"button_id\":\"b12\",\"actions\":[{\"type\":\"hotkey\",\"keys\":[\"CTRL\",\"C\"]},{\"type\":\"delay\",\"ms\":100},{\"type\":\"url\",\"url\":\"https://google.com\"}]}",
 "sig":"…"}
```
Host → klient:
```json
{"v":1,"t":"ACK","id":"h-55","ts":1764786000,"dev":"w-1","host":"w-1",
 "body":"{\"ref\":\"7f3c9a01b2\",\"ok\":true}","sig":"…"}
```

## 6. Verzionovanie

* Pole `v` je celé číslo. Host aj klient ohlasujú `max_v` (v discovery).
* Klient vždy posiela `min(svoje_max_v, host.max_v)`.
* Nové typy akcií sa pridávajú bez zvýšenia verzie; neznáma akcia → `ACK` s `ok:false`, `error:"UNKNOWN_ACTION"`.
* Zmena obálky alebo podpisu = nová verzia `v`.
