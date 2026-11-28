# CONFIGURATION — format CFG konta i magazyn konfiguracji

Źródło prawdy: kod. Każde twierdzenie o kluczu ma odwołanie do miejsca odczytu
(`CPP/se_cfg.c`) lub zapisu (`KT/SeConfig.kt`).

---

## 1. Jaki format jest naprawdę używany

Jedynym formatem, który silnik przyjmuje, jest **tekst CFG konta SoftEther**
(„`declare root`”). `nativeConnect` odrzuca wszystko inne:

- `CPP/se_jni.c:630-637` — `SeCfgLoadAccount(cfg, …)` musi zwrócić konto;
  w przeciwnym razie `nativeConnect` zwraca 0 i Kotlin pokazuje „Connection failed
  (check address, port and hub).”.
- `CPP/se_cfg.c:383-417` — `SeCfgTextToRoot` → folder `AccountDatabase` → pierwsze
  konto → `CiLoadClientAccount` (rdzeń wymaga `ClientOption` i `ClientAuth`,
  `CEDAR/Client.c:9367-9430`).
- Limit rozmiaru tekstu: 1 MiB (`CPP/se_jni.c:596`).

Struktura ścieżek, na której operuje cały kod (Kotlin i C):

```
root
└── AccountDatabase
    └── Account0
        ├── ClientOption      (opcje połączenia — czytane przez rdzeń Cedar)
        ├── ClientAuth        (dane uwierzytelnienia)
        └── AndroidOptions    (klucze wyłącznie Androida — rdzeń ich nie czyta)
```

Uwaga: `Account0` to umowna nazwa pierwszego konta; C bierze **pierwsze** konto
z `AccountDatabase` (`CPP/se_cfg.c:402`), a Kotlin adresuje ścieżki dosłownie
`AccountDatabase/Account0/…` (`KT/SeConfig.kt:111-114`). Eksport z innego konta
o innej nazwie zostanie odczytany po stronie C, ale Kotlin nie znajdzie w nim
swoich kluczy — do zapamiętania przy imporcie.

## 2. `ClientOption` — co aplikacja zapisuje

| Klucz | Typ CFG | Wartość | Zapis | Odczyt |
|---|---|---|---|---|
| `Hostname` | string | host; sufiks `/hint` z profilu desktopowego jest zachowany | `KT/SeConfig.kt:146-153` | `KT/SeConfig.kt:317` |
| `Port` | uint | 1–65535 (domyślnie 5555) | `:154` | `:318` |
| `HubName` | string | nazwa huba (domyślnie `SERVERVPN`) | `:155` | `:319` |
| `UseEncrypt` | bool | TLS on/off (domyślnie on) | `:157` | `:321` |
| `UseCompress` | bool | kompresja (domyślnie off) | `:158` | `:322` |
| `HalfConnection` | bool | dopisywane `true`, jeśli brak (brak UI) | `:160` | — |
| `ProxyType` | uint | 0/1/3 (patrz §4) | `:267-276` | `:369` |
| `ProxyName` | string | host proxy | `:274` | `:371` |
| `ProxyPort` | uint | port proxy | `:275` | `:372` |
| `NumRetry` | uint | **tylko odczyt** — budżet prób w `workerLoop` | — | `KT/VpnEngine.kt:264-265` |
| `RetryInterval` | uint | **tylko odczyt** — ms między próbami | — | `KT/VpnEngine.kt:266-267` |
| `MaxConnection` | — | C wymusza 1, jeśli 0 (`CPP/se_jni.c:672-675`); aplikacja nie wystawia | — | — |

`NumRetry` jest zerowane w sesji C (`CPP/se_jni.c:689`), bo ponowienia realizuje
Kotlin — wartość z profilu jest więc **polityką aplikacji**, nie Cedar.

## 3. `ClientAuth` — typy uwierzytelnienia

| `AuthType` | Znaczenie | Jak powstaje w aplikacji | Sekret w CFG |
|---|---|---|---|
| 0 | anonimowo | puste hasło lub brak hasła w profilu bez certyfikatu | `HashedPassword 0`, `EncryptedPassword 0` (`KT/SeConfig.kt:242-252`) |
| 1 | hasło hashowane (SHA-1 z solą użytkownika) | domyślna ścieżka, gdy wpisano hasło | `HashedPassword` = `nativeHashPassword(user, pass)` (`:257-260`) |
| 2 | hasło jawne „zaszyfrowane” stałym kluczem SoftEther | profil już miał `AuthType 2` | `EncryptedPassword` (`:253-256`) |
| 3 | certyfikat klienta X.509 | wybór certyfikatu w `CertificateSection` | `ClientCert` + `ClientKey` (byte, Base64 DER), **bez** hasła (`:222-231`) |
| 4 | secure device | brak dostawcy na Androidzie | — |
| 5 | OpenSSL engine | brak engine'ów w bionic | — |

Reguły zapisu (`applyAuth`, `KT/SeConfig.kt:212-262`):

- `AuthType 3` tylko gdy **oba** elementy (`ClientCert`, `ClientKey`) dają się
  zakodować; w przeciwnym razie profil nie dostaje połowy pary (`:219-231`).
- Profil nie-certyfikatowy **usuwa** `ClientCert`/`ClientKey` (`:235-236`), żeby
  silnik nie próbował auth certyfikatem bez materiału.
- Hasło jest przekazywane do CFG w formie hasha/„encrypted” — **plaintext nigdy
  nie trafia do pliku**; formularz trzyma je tylko w pamięci (`pass: String?`,
  `KT/SeConfig.kt:71`).

Klucz `CheckServerCert` leży w katalogu konta (nie w `ClientOption`):
`KT/SeConfig.kt:204`, odczyt `:367`. Rdzeń włącza weryfikację TLS wyłącznie przy
`CheckServerCert` (`CEDAR/Session.c:2013-2027`).

## 4. `ProxyType` — wartości zweryfikowane w `Cedar.h`

`CEDAR/Cedar.h:285-288`:

| Wartość | Tryb | UI |
|---|---|---|
| 0 | bez proxy | `KT/Settings.kt:43` |
| 1 | HTTP | `KT/Settings.kt:44` |
| 2 | SOCKS4 | **brak w UI** (silnik obsługuje, użytkownik nie wybierze) |
| 3 | SOCKS5 | `KT/Settings.kt:45` |

Zachowanie: `applyProxy` (`KT/SeConfig.kt:267-276`) zapisuje typ profilu
bez zmian; tylko gdy typ = 0, a host proxy jest niepusty, używany jest
historyczny domyślny SOCKS5 (3) — tak, żeby profile zapisane starszymi buildami
nadal działały. Poprzednia wersja wymuszała 3 przy każdym zapisie i psuła profil
HTTP (defekt z `AUDIT.md` §8, naprawiony).

## 5. `AndroidOptions` — pełna lista kluczy

Folder istnieje tylko po to, by nie zanieczyszczać `ClientOption` kluczami,
których rdzeń nie zna (`KT/SeConfig.kt:167-201`).

| Klucz | Wartości | Zapis | Odczyt C (`CPP/se_cfg.c`) | Odczyt Kotlin |
|---|---|---|---|---|
| `UseIPv4` | bool | `:169` | `:428` | `KT/SeConfig.kt:343` |
| `UseIPv6` | bool | `:170` | `:429` | `:344` |
| `IPv4Mode` | `dhcp`/`static` | `:171` | `:423-426` | `:342` |
| `IPv6Mode` | `ra`/`static` | `:172` | `:440-443` | `:345` |
| `StaticIp` | IPv4 | `:173` | `:446-449` | `:346` |
| `StaticMask` | maska IPv4 | `:174` | `:450-453` | `:347` |
| `StaticGw` | IPv4 | `:175` | `:454-457` | `:348` |
| `Dns1`, `Dns2` | IPv4 | `:176-177` | `:458-465` | `:349-350` |
| `StaticIPv6` | IPv6 | `:178` | `:468-471` | `:351` |
| `StaticMask6` | 0–128 (0/›128 → 64) | `:179` | `:472-482` | `:352` |
| `StaticGw6` | IPv6 | `:180` | `:483-486` | `:353` |
| `StaticDns6` | IPv6 | `:181` | `:487-490` | `:354` |
| `MacAddress` | `AA:BB:…` (12 hex) | `:189-193` | `:434-437` | `:364` |
| `RandomMacPerConnect` | bool | `:194` | `:438` | `:365-366` |
| `RoutesMode4`, `RoutesMode6` | `auto`/`manual` | `:182-183` | **nie czyta** | `:356-357` |
| `ManualRoutes4`, `ManualRoutes6` | lista CIDR | `:184`, `:186` | nie czyta | `:358`, `:360` |
| `IgnoreRoutes4`, `IgnoreRoutes6` | lista CIDR | `:185`, `:187` | nie czyta | `:359`, `:361` |
| `AppMode` | `allow`/`block` (inaczej usuwany) | `:195-201` | nie czyta | `:362` |
| `AppList` | pakiety rozdzielone `,` (usuwany razem z `AppMode`) | `:197` | nie czyta | `:363` |
| `RoutesMode` | **legacy**, usuwany przy każdym zapisie | `:188` | nie czyta | `:355` (fallback) |

Klucze tras i per-app czyta **wyłącznie Kotlin** (`KT/VpnEngine.kt:268-297`
i `KT/SeConfig.kt:355-363`), bo dotyczą `VpnService.Builder`, nie sesji Cedar.

Uwaga o `IPv6Mode`/`StaticDns6`: pole „DNS (IPv6, optional)” jest widoczne
w Ustawieniach niezależnie od trybu (`KT/Settings.kt:227`). W trybie `ra` wartość
**nie** trafia do natywki (`VLanAndroidSetStaticIPv6` jest wołane tylko dla trybu
static, `CPP/se_jni.c:735-740`), ale **ma efekt**: `VpnEngine` dodaje ją do
interfejsu przez `addDnsServer` i tym samym nadpisuje DNS huba
(`KT/VpnEngine.kt:758-767`). Wcześniejsza uwaga „pole bez efektu” jest już
nieaktualna.

## 6. Sekrety i magazyn

| Dane | Gdzie | Ochrona |
|---|---|---|
| Tekst CFG profilu (hash/„encrypted” hasła, cert+klucz) | SharedPreferences `profiles_secure`, klucz `cfg_pN`, wartość `v1:`+Base64(iv‖ciphertext) | AES-256-GCM, klucz AES-256 w AndroidKeyStore (`alias seth-profile-key`), `setUserAuthenticationRequired(false)`, losowy IV (`KT/SecureStore.kt:99-152`) |
| Stary magazyn (sprzed Keystore) | prefs `profiles` (`cfg_pN`) i `profile` (`cfg`) | migrowany raz, potem kasowany (`KT/SecureStore.kt:205-238`) |
| Certyfikat + klucz klienta (PEM) | `SecureStore`, namespace `ccert`, klucze `cert.<id>`, `key.<id>`, indeks `index` | jak wyżej (`KT/ClientCertStore.kt:61-67`) |
| Lista profili, nazwy | prefs `profiles` (plaintext — nazwy nie są sekretem) | brak |
| Ustawienia monitoringu/hosty | prefs `monitor` (JSON) | brak sekretów |
| Ustawienia startowe | prefs `startup` (`autoConnectOnBoot`, `defaultProfileId`, `autoReconnect`) | brak sekretów (`KT/StartupStore.kt:5-10`) |
| Backup | `allowBackup=false` + reguły wykluczające **wszystkie** `sharedpref` | `AndroidManifest.xml:16-18`, `res/xml/data_extraction_rules.xml` |

Gdy Keystore jest niedostępny, zapis schodzi do plaintextu w prefs `profiles`
i jest to **widoczne**: `LogRing.e` + `ProfileStore.encryptionState() ==
"fallback"` + sekcja Security w Ustawieniach (`KT/Settings.kt:301-329`).

## 7. Import i eksport

| Operacja | Ścieżka | Zachowanie |
|---|---|---|
| Import | SAF `OpenDocument`, MIME `application/octet-stream` + `text/plain` (`KT/MainActivity.kt:262-267`) → `vm.onImportResult` (`KT/AppViewModel.kt:351-386`) | BOM obcinany (`:356`); jeśli tekst zawiera „declare”, musi się sparsować (`:361`); sukces → dialog nazwy, nowy profil |
| Import starych markerów | pliki z ery vc29 z komentarzami `#AndroidAppMode=`/`#AndroidAppList=` | zamieniane na `AndroidOptions.AppMode/AppList` (`:369-381`) |
| Import mini-CFG (`key=value`) | akceptowany tylko wtedy, gdy nie zawiera „declare” — ale taki profil **się nie połączy** (`nativeConnect` go odrzuci) | świadoma luka; `AUDIT.md` §8 |
| Eksport | SAF `CreateDocument`, MIME `application/octet-stream`, nazwa `«nazwa profilu».vpn` (`KT/MainActivity.kt:268-273`) | zapisuje dokładnie `vm.effectiveCfg()` (tekst CFG) |
| Eksport logu | SAF `CreateDocument`, `text/plain`, `softether-log.txt` (`KT/MainActivity.kt:116-128`) | `LogRing.export()` |

## 8. Zachowanie nieznanych kluczy

Zasada: **edycja nie mapuje CFG na model i z powrotem**. `nativeCfgParse`
spłaszcza całe drzewo do triad `(ścieżka, typ, wartość)` (`CPP/se_cfg.c:167-199`),
Kotlin modyfikuje tylko wybrane ścieżki (`tripleSet`/`tripleRemove`,
`KT/SeConfig.kt:6-39`), a `nativeCfgCompose` odtwarza drzewo z triad
(`CPP/se_cfg.c:255-362`). Dzięki temu klucze, których aplikacja nie zna, przeżywają
zapis (m.in. `ServerCert`, `CaList`, `DeviceName`, `MaxConnection`).

Świadome wyjątki (klucz jest usuwany lub nadpisany):

| Klucz | Kiedy | Miejsce |
|---|---|---|
| `AndroidOptions/RoutesMode` | zawsze (migracja na `RoutesMode4/6`) | `KT/SeConfig.kt:188` |
| `AndroidOptions/AppMode`, `AppList` | gdy tryb per-app = `off` | `:199-200` |
| `AndroidOptions/MacAddress` | gdy puste | `:192` |
| `ClientAuth/ClientCert`, `ClientKey` | profil bez certyfikatu | `:235-236` |
| `ClientAuth/HashedPassword`, `EncryptedPassword` | profil z certyfikatem | `:228-229` |

Brak testu round-tripu na realnym pliku z `vpnclient` to nadal luka — testy
`SeConfigAuthTest` pokrywają mapowanie auth/proxy na triadach, nie pełny plik.

## 9. Minimalny profil, który się połączy

Wymagane: `AccountDatabase` → konto → `ClientOption` (`Hostname`, `Port`,
`HubName`) → `ClientAuth` (`AuthType`, `Username` + sekret zależny od typu).
Reszta (`AndroidOptions`, `CheckServerCert`, `Proxy*`) jest opcjonalna —
`KT/SeConfig.kt:281-299` przyjmie tekst bez nich i użyje domyślnych
(`SeConfig()` z `host=""`, `port=5555`, `hub="SERVERVPN"`), ale bez `Hostname`
połączenie nie ma dokąd trafić.
