# AUDIT — klient SoftEther VPN dla Androida (stan zastany)

Dokument opisuje **wyłącznie to, co realnie istnieje w kodzie**. Każda teza ma odwołanie
`plik:linia`. Ścieżki są relatywne do katalogu repozytorium
`D:\Deepseekapp\softetherapp\SoftEtherVPN`. Kod nie był budowany ani uruchamiany w ramach
tego audytu (budowa należy do leada), więc **żadna funkcja nie jest oznaczona jako
przetestowana**.

---

## 0. Aktualizacja po rozszerzeniu (2026-11-27)

Audyt powstał **przed** rozszerzeniem aplikacji. Poniższa sekcja mówi, co się
zmieniło, a dalsze sekcje zostały poprawione w miejscach, których zmiana dotyczy
(oznaczone „**Aktualizacja:**”). Dowody na urządzeniu: `PROJECT_STATUS.md`,
komendy i log: `TESTING.md` §4.

| Obszar | Stan w audycie | Stan obecny |
|---|---|---|
| Kod aplikacji | 13 plików Kotlin (~3,1 tys. linii) | 36 plików Kotlin (~9,7 tys. linii) + `CPP/se_ping.c` |
| Ekrany | 2 (Home, Configuration) | 5 (Home, Configuration, Routing, Host monitoring, Diagnostics) + ekran detalu hosta |
| Routing | tylko auto/manual per rodzina, bez walidacji | 5 nazwanych trybów (`RouteModel.kt`), walidacja CIDR, wykrywanie konfliktów, snapshot „zastosowane” (`AppliedRoutes.kt`) |
| Monitoring hostów | brak kodu | pełny moduł: ICMP przez ping socket (`se_ping.c`), TCP, histereza, statystyki, eventy, powiadomienia, skan podsieci (bez UI) |
| Diagnostyka | brak | ekran z 7 sekcji czytających realny stan + `LogRing` (600 wpisów) + `DnsProbe` (własny klient DNS) |
| Profile i sekrety | jawne SharedPreferences, `allowBackup="true"` | `SecureStore` AES-256-GCM + AndroidKeyStore, migracja, `allowBackup="false"`, reguły backupu |
| Certyfikaty klienta | tylko przez ręczną edycję CFG | import PKCS#12 → `SecureStore` → PEM → `ClientAuth` (AuthType 3), UI w Ustawieniach |
| Auto-start | brak `BOOT_COMPLETED` | `BootReceiver` + profil domyślny w `StartupStore` |
| Widget | receiver przyjmował `WIDGET_TOGGLE` od dowolnego pakietu | token per widget w `PendingIntent` |
| `ProxyType` | nadpisywany na 3 przy każdym zapisie | zachowany typ profilu (0/1/3) |
| Testy | brak katalogów testowych | `app/src/test`, 60 testów JVM, finalna bramka exit 0 |
| Artefakty | brak buildu | `dist/`: x86_64 debug (57 208 925 B), x86_64 release (45 260 777 B), arm64-v8a release (44 670 965 B); każde APK sprawdzone inspekcją ZIP (jedno `lib/<abi>/` + `hamcore.se2`) |
| Dowód działania | brak (nic nie budowano) | build + instalacja (debug **i** release) + realne połączenie do serwera 5.02.5192 + ruch przez tunel + routing end-to-end + cykl życia monitoringu (`PROJECT_STATUS.md` §1) |

Czego nadal **nie** ma: testów instrumentacyjnych/E2E, `lint` w CI, uruchomienia
`arm64-v8a` na sprzęcie (artefakt jest), testu certyfikatów klienta przeciw
serwerowi, pomiarów baterii i stabilności wielogodzinnej.

---

## 1. Audytowane repozytorium i wersja

| Element | Wartość |
|---|---|
| Repozytorium | `SoftEtherVPN` (klon upstream master + katalog `SoftEtherVPN-Android/`) |
| Gałąź | `master` |
| HEAD | `790cad92bf05e2165b8356071698e3e87e0ecff2` |
| Data commita | 2026-11-24 01:24:56 +0100 — „Merge pull request #2349 … oqs-provider-liboqs-pin” |
| Stan drzewa | czysty; jedyny wpis `git status --short` to nieśledzony `SoftEtherVPN-Android/.kotlin/` (artefakt Gradle) |
| Źródło prawdy | kod drzewa + `BUILD_ANDROID.md`; katalog `docs/` nie istniał przed tym audytem, w repo **nie ma** dokumentu ze specyfikacją „master” — wymagania funkcjonalne przyjęto z briefu zadania |
| Zakres odczytu | `SoftEtherVPN-Android/app/src/main/**` (13 plików Kotlin, `se_jni.c`, `se_cfg.c/.h`, manifest, zasoby, `build.gradle.kts`), `SoftEtherVPN-Android/{CMakeLists.txt, build.gradle.kts, settings.gradle.kts, gradle.properties, gradle/wrapper/gradle-wrapper.properties}`, `vcpkg.json`, `src/Cedar/VLanAndroid.c/.h`, `BUILD_ANDROID.md`, `.github/workflows/android.yml`; z `src/Cedar/Client.c`, `Session.c`, `Cedar.h`, `Protocol.c` tylko odczyt formatu CFG i cech klienta |
| Testy | **Aktualizacja:** katalog `app/src/test` istnieje — 4 pliki, 60 testów JVM (`RouteRulesTest` 20, `SeConfigAuthTest` 16, `MonitorEngineTest` 11, `DnsProbeTest` 13), `testDebugUnitTest` zielone; nadal brak `androidTest`, a CI (`.github/workflows/android.yml:98`) uruchamia wyłącznie `assembleRelease assembleDebug` — bez `test`/`lint` |

> **Migawka.** Część opisowa poniżej pochodzi z odczytu drzewa (HEAD `790cad9`)
> **przed** rozszerzeniem. Pliki dodane później (`se_ping.c`, `NativePing.kt`,
> `AppliedRoutes.kt`, `LogRing.kt`, `RouteModel.kt`, `RoutingScreen.kt`,
> `Monitor*.kt`, `MonitoringScreen.kt`, `DiagnosticsScreen.kt`, `DnsProbe.kt`,
> `SecureStore.kt`, `PemCodec.kt`, `ClientCertStore.kt`, `CertificateSection.kt`,
> `StartupStore.kt`, `BootReceiver.kt`, `HostEditorDialog.kt`,
> `HostDetailScreen.kt`, `MonitorSparkline.kt`) oraz zmiany w
> `CMakeLists.txt`, `app/build.gradle.kts`, manifeście i plikach z sekcji
> „Aktualizacja:” są już ujęte — sekcje zmienione po rozszerzeniu są oznaczone
> wprost, a statusy w `FEATURE_MATRIX.md` przewartościowane.

Wielkość kodu aplikacji: 36 plików Kotlin (~9,7 tys. linii), JNI `se_jni.c` 1488
linii, `se_cfg.c` 495 linii, `se_ping.c` 247 linii, `VLanAndroid.c` 1659 linii.

---

## 2. Wymagania toolchainowe wynikające z plików budowy

| Element | Wartość | Źródło |
|---|---|---|
| compileSdk | 36 | `SoftEtherVPN-Android/app/build.gradle.kts:56` |
| minSdk / targetSdk | 29 / 35 | `…/app/build.gradle.kts:61-62` |
| applicationId / namespace | `org.softether.android` | `…/app/build.gradle.kts:55,60` |
| versionCode / versionName | 59 / `1.0-android-preview` | `…/app/build.gradle.kts:63-64` |
| NDK | `30.0.16248370` (r30) | `…/app/build.gradle.kts:57`; `.github/workflows/android.yml:9`; `BUILD_ANDROID.md:42` |
| CMake | `4.1.2` (pakiet SDK) | `…/app/build.gradle.kts:159`; `BUILD_ANDROID.md:42-43` |
| AGP | 9.5.1 | `SoftEtherVPN-Android/build.gradle.kts:2` |
| Gradle | 9.6.1 (wrapper, z sumą SHA-256) | `SoftEtherVPN-Android/gradle/wrapper/gradle-wrapper.properties:3-5` |
| Wtyczka Kotlin/Compose | 2.4.21 | `SoftEtherVPN-Android/build.gradle.kts:3` |
| Java | source/target 17 | `…/app/build.gradle.kts:164-165`; CI: JDK 17 `android.yml:34` |
| Zależności natywne | vcpkg manifest: `libsodium`, `openssl`, `zlib` | `vcpkg.json:5-9`; `…/CMakeLists.txt:56-59` |
| Triplet → ABI | `arm64-android`→`arm64-v8a`, `x64-android`→`x86_64`, `arm-neon-android`→`armeabi-v7a`, domyślnie `arm64-v8a` | `…/app/build.gradle.kts:20-31,66-74` |
| ABI w CI | trzy osobne buildy (macierz) | `.github/workflows/android.yml:19-24` |
| STL | `-DANDROID_STL=none` (brak libc++ w APK) | `…/app/build.gradle.kts:79` |
| Biblioteka JNI | `libsoftether.so` z `se_jni.c` + `se_cfg.c`, linkowana z `cedar mayaqua log m` | `SoftEtherVPN-Android/CMakeLists.txt:84-91` |
| hamcore | generowany w CI (`hamcorebuilder`), nie commitowany | `.github/workflows/android.yml:48-56`; `BUILD_ANDROID.md:110-114` |

Niespójność dokumentacji: `BUILD_ANDROID.md:43-44` deklaruje „tested on Temurin 25”, a
Gradle wymaga Javy 17 (`…/app/build.gradle.kts:164-165`) i CI używa 17
(`android.yml:30-34`). **Aktualizacja:** build i testy w tej sesji wykonano na JDK 21
(Android Studio JBR, `scripts/build-android.ps1:11`); `sourceCompatibility/
targetCompatibility = 17` bez zmian, więc rozbieżność to nadal tylko dokumentacja.

---

## 3. Architektura faktycznie zaimplementowana

### 3.1 Warstwa JNI — pełna lista eksportów

Wszystkie 20 metod zadeklarowanych w `SeNative.kt` ma implementację w `se_jni.c`
(nazwy `Java_org_softether_android_SeNative_*`). Kolejność: deklaracja Kotlin → implementacja C.

**Aktualizacja:** obok shimu Cedar istnieje drugi, niezależny zestaw czterech
eksportów dla monitoringu — `Java_org_softether_android_NativePing_{pingV4,pingV6,
nativeLastError,nativeSupported}` (`CPP/se_ping.c:202-247`). Wcześniej nazwy
symboli nie zgadzały się z deklaracjami `KT/NativePing.kt:55-58`, przez co
diagnostyka raportowała „ICMP not permitted”, mimo że pingi działały; obecnie
nazwy są zgodne (defekt z sekcji §8, naprawiony).

| # | Metoda Kotlin (`SeNative.kt`) | Sygnatura Kotlin | Implementacja C (`app/src/main/cpp/se_jni.c`) |
|---|---|---|---|
| 1 | `nativeSetPaths` :95 | `(String?, String?) -> Unit` | :1267-1280 |
| 2 | `nativeInit` :96 | `() -> Unit` | :465-499 |
| 3 | `nativeRelease` :97 | `() -> Unit` | :501-514 |
| 4 | `nativeGetCoreVersion` :98 | `() -> String` | :1000-1009 |
| 5 | `nativeAddCaCert` :99 | `(ByteArray) -> Int` | :519-559 |
| 6 | `nativeConnect` :105 | `(String, Boolean) -> Long` | :568-834 |
| 7 | `nativeResetAddressCache` :111 | `() -> Unit` | :873-881 |
| 8 | `nativeGetStatus` :112 | `(Long) -> Int` | :952-998 |
| 9 | `nativeGetStatusText` :113 | `(Long) -> String` | :1011-1031 |
| 10 | `nativeGetIPv4Info` :114 | `(Long) -> Array<String>?` (6 elem.) | :1033-1149 |
| 11 | `nativeGetIPv6Config` :115 | `(Long) -> Array<String>?` (5 elem.) | :1156-1237 |
| 12 | `nativeGetConnInfo` :116 | `(Long) -> Array<String>?` (8 elem.) | :1335-1449 |
| 13 | `nativeSetTunFd` :117 | `(Long, Int) -> Unit` | :1239-1245 |
| 14 | `nativeDisconnect` :118 | `(Long) -> Unit` | :1451-1488 |
| 15 | `nativeCfgDefault` :121 | `(String) -> String` | :128-186 |
| 16 | `nativeCfgParse` :122 | `(String) -> Array<String>?` | :188-238 |
| 17 | `nativeCfgCompose` :123 | `(Array<String>) -> String` | :240-284 |
| 18 | `nativeHashPassword` :124 | `(String, String) -> String` | :286-305 |
| 19 | `nativeEncryptPassword` :125 | `(String) -> String` | :307-319 |
| 20 | `nativeDecryptPassword` :126 | `(String) -> String` | :321-347 |

Kontrakty zwracanych tablic:

* `nativeGetIPv4Info` → `[0]=IP, [1]=maska, [2]=brama, [3]=DNS1, [4]=DNS2, [5]=trasy DHCP
  option 121 w formie "dest/plen@gw;…"` (`se_jni.c:1112-1146`); zużycie:
  `VpnEngine.kt:633-649`, trasy `:639-645`.
* `nativeGetIPv6Config` → `[0]=adres klienta, [1]=długość prefiksu (string), [2]=router,
  [3]=routowany prefiks, [4]=DNS` (`se_jni.c:1190-1236`); zużycie `VpnEngine.kt:651-669`.
* `nativeGetConnInfo` → `[0]=encrypt on/off, [1]=wersja TLS, [2]=szyfr, [3]=CN certu
  serwera, [4]=wystawca, [5]=ważny do, [6]=SHA-1, [7]="CA-verified"/"unverified"`
  (`se_jni.c:1373-1423`); zużycie `UiStatus.kt:5-27`.

Martwe API: `nativeRelease` **nigdy nie jest wołane** z Kotliny (brak wywołania w całym
`java/org/softether/android/`), czyli Mayaqua/Cedar nie są zwalniane do końca życia procesu.
`VLanAndroidIsError`, `VLanAndroidGetErrorText`, `VLanAndroidGetMacAddress`
(`src/Cedar/VLanAndroid.h:183-184,203`) nie są wołane z `se_jni.c` — martwe eksporty.

### 3.2 VpnService, TUN i pompa pakietów

* `VpnEngine : VpnService` (`VpnEngine.kt:15`) tworzy interfejs przez
  `Builder().setSession("SoftEtherVPN Android").setBlocking(true).setMtu(1500)…establish()`
  (`VpnEngine.kt:580-670`). MTU jest zaszyte na 1500 (`:583`), sesja ma stałą nazwę (`:581`).
* Deskryptor TUN przekazywany jest do natywki raz: `nativeSetTunFd(h, tun.fd)`
  (`VpnEngine.kt:712`) → `VLanAndroidSetTunFd` (`VLanAndroid.c:1146-1193`), które ustawia
  `O_NONBLOCK` (`:1159`) i **drenuje zastane pakiety** ze starego interfejsu (`:1170-1189`,
  limit `ANDROID_TUN_STALE_DRAIN_MAX=512`, `VLanAndroid.h:25`).
  Uwaga: Java ustawia `setBlocking(true)`, a natywka natychmiast przełącza fd w tryb
  nieblokujący — stanem obowiązującym jest nieblokujący, bo **tylko natywka dotyka fd**.
* **Cały ruch czyta i pisze wyłącznie wątek natywny** (`VLanAndroidThread`): `poll()`+`read()`
  z TUN (`VLanAndroid.c:899-924`), wysyłka do IPC (`IPCSendIPv4`/`IPCIPv6Send`, `:928-939`),
  odbiór z IPC (`IPCRecvIPv4`/`IPCIPv6Recv`) i `write()` do TUN z obsługą częściowego zapisu
  (`:956-1012`). Strona Kotlin nie wykonuje żadnego I/O na fd.
* Rola `VLanAndroid`: to `PACKET_ADAPTER` (`VLanAndroid.c:1024-1039`) mostkujący sesję
  Cedar (L2, Ethernet) z TUN-em (L3, IP). Realizacja: para tube'ów + gniazdo in-process
  (`NewTubePair`, `NewInProcSocket`, `NewIPCBySock` — `:1074-1079`), więc ARP/DHCPv4/ND/RA
  obsługuje maszyna IPC.c w przestrzeni użytkownika, a `VLanAndroid.c` tylko przenosi ramki
  (`VLanAndroidPaGetNextPacket` :379-418, `VLanAndroidPaPutPacket` :421-447).
* Wątek pompy (jeden) wykonuje też `IPCProcessL3EventsEx` (`:830`, dodatkowo `:762,779,949`),
  lease-keep DHCP (`:866-880`), reconcile seeda IPv6 (`:837`) i pacing Router Solicitation
  (`:844-854`). Drugi wątek (`VLanIPv6GateThread`, `:463-510`) **tylko** wysyła RS i nie
  dotyka listy RA (komentarz `:480-486`) — to jedyna równoległość w natywce.
* Kolejność faz: czekanie na `ConnectSucceed` (`:549-571`) → EUI-64 dla RS (`:575-578`) →
  otwarcie stanu IPv6 (`:584-587`) → seed z cache (`:592-595`) → wątek RS (`:600-605`) →
  IPv4 (static `:610-621` / DHCP `:623-726` z ewentualnym użyciem cache `:627-655`) →
  zamknięcie bramki RS (`:740`) → okno RA (`:742-802`) → `ConfigOk = true` (`:809`).
* Błędy konfiguracji: brak DHCP (`:715-722`), brak RA (`:793-801`), utrata sesji
  (`:781-787`) — komunikaty trafiają do `ErrorMsg` (`VLanSetError` :48-58) i dalej do
  `nativeGetStatusText`.

### 3.3 Format konfiguracji (CFG konta)

* Jedyne źródło konfiguracji to tekst CFG konta SoftEther (`declare root { … }`).
  `nativeConnect` **odrzuca** wszystko inne: `SeCfgLoadAccount` (`se_jni.c:630-637`,
  `se_cfg.c:383-495`) wymaga folderu `AccountDatabase` z `CiLoadClientAccount`
  (`Client.c:9367-9430`), który z kolei wymaga `ClientOption` i `ClientAuth`
  (`Client.c:9379-9391`).
* Round-trip: `nativeCfgParse` (`se_jni.c:188-238`) spłaszcza całe drzewo folderów do
  triad `(ścieżka, typ, wartość)` (`SeCfgFlatten`, `se_cfg.c:167-199`), a `nativeCfgCompose`
  (`se_jni.c:240-284`) odtwarza drzewo z triad (`SeCfgFromTriples`, `se_cfg.c:255-362`).
  Dzięki temu **nieznane klucze przeżywają** edycję, bo Kotlin edytuje triadami
  (`SeConfig.kt:99-103`) i nie mapuje ich na model. Wyjątki (świadome usunięcia kluczy
  znanych): `AndroidOptions/RoutesMode` (`SeConfig.kt:168`), `AppMode`/`AppList` przy
  trybie `off` (`:175-181`), `MacAddress` gdy puste (`:169-173`).
* `nativeCfgDefault` (`se_jni.c:128-186`) buduje wzorzec: `ClientOption` + `ClientAuth`
  (`CiWriteClientOption/Auth`, `Client.c:9855,9797`) oraz folder `AndroidOptions`
  z kluczami tylko `UseIPv4/UseIPv6/IPv4Mode/IPv6Mode` (`se_jni.c:175-178`).
  Uwaga: domyślny hub w tym wzorcu to `CUPAYAM` (`se_jni.c:153`), a domyślna wartość
  w modelu Kotlin i w `nativeConnect` to `SERVERVPN` (`SeConfig.kt:56`, `se_jni.c:666`).
* Folder `AndroidOptions` (klucze i miejsca odczytu): `UseIPv4`, `UseIPv6`, `IPv4Mode`,
  `IPv6Mode`, `StaticIp`, `StaticMask`, `StaticGw`, `Dns1`, `Dns2`, `StaticIPv6`,
  `StaticMask6`, `StaticGw6`, `StaticDns6`, `MacAddress`, `RandomMacPerConnect`
  (odczyt: `se_cfg.c:419-490`; zapis: `SeConfig.kt:169-201`). **Aktualizacja:**
  folder ma teraz także klucze, które czyta **wyłącznie Kotlin**:
  `RoutesMode4/6`, `ManualRoutes4/6`, `IgnoreRoutes4/6`, `AppMode`, `AppList`
  (`SeConfig.kt:182-201`; odczyt w `VpnEngine.kt:272-297`), a natywka ich nie zna.
  `UseIPv4`/`UseIPv6` czyta **także** natywka (`se_cfg.c:428-429`) — decydują, czy
  dial w ogóle czeka na IPv4/IPv6. Natywny `ClientOption` nie jest zanieczyszczany
  (`se_cfg.h:13-15`).
* Hasła: `nativeHashPassword` = `HashPassword` (SHA-1 z solą użytkownika) + Base64
  (`se_jni.c:286-305`); `nativeEncryptPassword`/`nativeDecryptPassword` to
  `EncryptPassword`/`DecryptPassword` z Cedar (`Client.c:9965-9991`), tj. szyfrowanie
  **stałym, wkompilowanym kluczem** `"EncryptPassword"` (`Client.c:9969`) — obfuskacja,
  nie kryptografia z kluczem urządzenia.

### 3.4 Wybór typu uwierzytelniania

Reguła w `SeConfig.applyAuth` (`SeConfig.kt:212-262`) — **Aktualizacja:** logika
została przepisana i obsługuje teraz również certyfikat z UI:

1. `authType == 3` **i** oba elementy (`ClientCert`, `ClientKey`) dają się zakodować
   → `AuthType 3`, `ClientCert`/`ClientKey` jako `byte` (Base64 DER), a
   `HashedPassword`/`EncryptedPassword` są **usuwane** (`:222-231`).
2. profil nie-certyfikatowy → `ClientCert`/`ClientKey` są **usuwane** (`:235-236`),
   żeby silnik nie próbował auth certyfikatem bez materiału.
3. `pass == null` (nic nie wpisano) → zachowany dotychczasowy typ; wyjątek: jeśli
   poprzedni typ to 3 (cert właśnie odrzucony), profil schodzi do `AuthType 0`
   (`:242-246`).
4. `pass == ""` → `AuthType 0`, `HashedPassword 0`, `EncryptedPassword 0` (`:248-252`).
5. `authType == 2` (także zapisany w CFG) → `EncryptedPassword` (`:253-256`).
6. pozostałe → `AuthType 1` + `HashedPassword` (`:257-260`).

`ProxyType` nie jest już nadpisywany: `applyProxy` (`SeConfig.kt:267-276`) zachowuje
typ profilu, a SOCKS5 (3) jest tylko domyślną wartością dla starszych profili
z hostem proxy i bez typu.

Po stronie C wszystkie formy czyta `CiLoadClientAuth` (`Client.c:9222-9294`): 0 anonimowe,
1 hashed, 2 plain (odszyfrowanie), 3 certyfikat (`ClientCert`/`ClientKey`), 4 secure device,
5 OpenSSL engine. Konto jest przekazywane do `NewClientSessionEx` (`se_jni.c:793`), więc
sesja dostaje także `CheckServerCert`/`ServerCert` (weryfikacja TLS włączana wyłącznie gdy
`account->CheckServerCert` — `Session.c:2013-2027`) i certyfikat klienta
(`Session.c:1980-1990`). **Aktualizacja:** Kotlin *tworzy* teraz materiał certyfikatu —
`ClientCertStore` importuje PKCS#12, trzyma PEM w `SecureStore`, `PemCodec` zamienia go
na DER/Base64 do CFG (`ClientCertStore.kt:39-71`, `PemCodec.kt:47-86`), a UI wyboru jest
w `CertificateSection.kt:76-163`. Nadal **nie testowano** tego przeciw serwerowi.

### 3.5 Wątki i cykl życia

* Jeden proces aplikacji: `VpnEngine` i `SeNative` działają w procesie UI (brak
  `android:process` w manifeście), więc handlery widgetu/kafelki widzą te same pola statyczne
  (`VpnState.kt:11-18` czyta `SeNative.handle`/`negotiatedIp`/`activeProfileId`).
* `SeNative` trzyma `handle`, `lastError`, `negotiating`, `negotiatedIp`, `retryDeadlineMs`,
  `activeProfileId` jako `@Volatile` pola obiektu (`SeNative.kt:16-35`); `initOnce()` jest
  idempotentne i zsynchronizowane (`:48-55`), ładuje bibliotekę w bloku `init` (`:39-41`).
* Wątek roboczy usługi: `Thread { workerMain() }` (`VpnEngine.kt:111,148`), pętla
  `workerLoop` (`:343-402`), jedno wyjście z `finally` (`:304-323`) — zamyka sesję, TUN,
  czyści pola, rozgłasza stan. `generation` (`:42`) unieważnia starą pętlę przy restarcie
  połączenia bez kończenia wątku (`:104-108`, `:363`).
* `WakeLock` PARTIAL trzymany przez cały czas życia wątku (`:294-298`, zwalniany `:306`).
* `START_STICKY` (`:153`) + obsługa `intent == null` po restarcie procesu (`:140-151`):
  usługa wznawia ostatni profil z `ProfileStore.loadCurrent`.
* `onRevoke` (`:156-167`) i akcja `ACTION_REVOKE` (`:130-139`) kończą sesję i wołają
  `stopSelf()`. Stała `ACTION_REVOKE` nie jest zarejestrowana w manifeście — realną ścieżką
  jest callback platformy `onRevoke`.
* Anulowanie: `stopRequested` + `generation` sprawdzane w `sleepWithWake` (`:207-219`)
  i w pętlach (`:480-483`, `:720`), więc rozłączenie jest odczuwalne w ≤200 ms.
* `AppViewModel` odpytuje stan co 500 ms (`AppViewModel.kt:98-104`), czyta z natywki
  statusy/adresy (`:106-153`); UI nie ma własnego stanu połączenia.

### 3.6 `protect()` i sieć bazowa

* W całym projekcie **nie ma wywołania `VpnService.protect()`** ani
  `setUnderlyingNetworks()`/`bindProcessToNetwork()` (brak trafień w
  `java/org/softether/android/*.kt`).
* **Aktualizacja (zmiana modelu):** wcześniej ochrona przed pętlą routingu
  opierała się na wyłączeniu **całego pakietu aplikacji** z tunelu
  (`addDisallowedApplication(packageName)`). To łamało monitoring: probe'y
  aplikacji omijały tunel, więc „host za tunelem” był mierzony przez sieć
  bazową. Teraz aplikacja jest **w** tunelu (w trybie `allow` jej pakiet jest
  dodawany do listy dozwolonych, `VpnEngine.kt:663-671`), a poza tunel
  wyłączany jest wyłącznie **endpoint transportu** — adresy serwera
  rozwiązane z `ClientOption/Hostname` odejmowane są od tras jako `/32` i
  `/128` (`VpnEngine.kt:626-635,330-348`). Gniazdo TLS sesji Cedar wychodzi
  więc siecią bazową, a pozostały ruch aplikacji (ICMP, DNS, TCP) idzie przez
  tunel — to właśnie daje wiarygodny wynik monitoringu i diagnostyki.
* Konsekwencja: jeśli nazwa serwera nie rozwiąże się w chwili budowy
  interfejsu albo serwer odpowie innym adresem, transport może wejść w tunel
  (pętla) — kod loguje wtedy ostrzeżenie, ale nie przerywa dialu
  (`VpnEngine.kt:342-346`).
* Brak `setUnderlyingNetworks` oznacza, że po zmianie sieci (Wi-Fi→LTE) interfejs nie jest
  przepinany; kod obsługuje to heurystyką „quick drops” i przebudową interfejsu
  (`VpnEngine.kt:866-883`), a nie przepięciem.

### 3.7 Usługa pierwszoplanowa

* `startForeground(NOTIFICATION_ID, …)` z kanałem `vpn` (`VpnEngine.kt:207-211`,
  `VpnNotifier.kt:19-49`), typ `specialUse` z opisem
  (`AndroidManifest.xml:35-46`), uprawnienia `FOREGROUND_SERVICE`,
  `FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS` (`AndroidManifest.xml:10-12`).
* Notyfikacja: tytuł = nazwa aplikacji, treść = tekst fazy, akcja „Disconnect”
  (`VpnNotifier.kt:41-48`); brak adresów IP w treści (komentarz `VpnEngine.kt:213-214`).
* `qsl`/widget odświeżane rozgłosem `ACTION_STATE_CHANGED` + `TileService.requestListeningState`
  (`VpnNotifier.kt:58-74`).

### 3.8 Reconnect

* Backoff 5 s → 30 s (`VpnEngine.kt:23-24`), okno flap 10 s (`:29`), limit szybkich zrzutów
  interfejsu 2 (`:32`).
* Budżet prób pochodzi z profilu: `ClientOption/NumRetry` i `RetryInterval`
  (`VpnEngine.kt:264-267`, użycie `:435-451`), przy czym C wymusza `NumRetry = 0`
  (`se_jni.c:676-689`) — politykę reconnectu realizuje wyłącznie Kotlin.
* Interfejs TUN **przeżywa sesję**: `keptTun`/`keptFingerprint` (`VpnEngine.kt:84-85`),
  decyzja o ponownym użyciu na podstawie odcisku wejść Buildera (`:487-498`, `:525-527`,
  `:646-649`), zamknięcie tylko przy wyjściu wątku/usługi (`:466-477`, `:186`).
* Cache odpowiedzi huba w natywce: lease IPv4 (`se_jni.c:58-67`, odświeżany
  `:1062-1080`) i odpowiedź IPv6 (`:77-92`, `:885-950`) — używane tylko przy
  `reuse_iface=true` i zgodnym MAC (`se_jni.c:757-782`), kasowane przy pełnym stopie
  (`:836-881`).
* „Reused interface not holding” (`VpnEngine.kt:866-883`) po dwóch szybkich zrzutach
  wymusza budowę nowego interfejsu.

---

## 4. Co realnie istnieje w UI

Aplikacja ma **pięć ekranów** (Compose) plus ekran detalu hosta i trzy powierzchnie
systemowe. **Aktualizacja:** nawigacja to `Screen` enum + `rememberSaveable`
(`MainActivity.kt:59-67,89-93`) z `BackHandler` (`:151`), bez NavHost; ekrany
funkcji dostają padding z `Scaffold` (`:173-201`), czego wcześniej brakowało
(rysowały się pod paskiem aplikacji).

### 4.1 Ekran główny (`MainActivity.kt:138-284`)

| Element | Co robi | Realne działanie |
|---|---|---|
| Wiersz profilu + „Profiles” (`:139-192`) | pokazuje nazwę bieżącego profilu, otwiera menu | działa (odczyt `ProfileStore`) |
| Menu profili (`Dialogs.kt:32-74`) | przełącz, nowy, duplikuj, import, eksport, zmień nazwę, w górę, w dół, usuń | wszystkie pozycje podłączone do `AppViewModel`; rename/delete nieaktywne gdy `busy` (`Dialogs.kt:58,71`) |
| „Status: …” (`:194`) | tekst fazy + licznik ponowień | realny, z natywki (`AppViewModel.kt:124-137`) |
| Blok `connInfo` (`:196-202`) | TLS, szyfr, cert serwera, wystawca, ważność, SHA-1, „Verification” | realny odczyt (`UiStatus.kt:5-27`), ale etykieta weryfikacji to `SslOption != NULL` (`se_jni.c:1423`), czyli „weryfikacja **żądana**”, nie „zakończona sukcesem” |
| „Connect” (`:208-219`) | `VpnService.prepare` → zgoda → start usługi | realny |
| „Disconnect” (`:220-227`) | wysyła `ACTION_STOP`; aktywny gdy `sessionAlive` | realny |
| Pola: adres, port, hub, użytkownik, hasło (`:230-275`) | edycja modelu `SeConfig`, autosave 300 ms (`:95-99`) | realne; `readOnly` w trybie raw (`:235,247,256,264,272`); hasło `pass == null` → etykieta „(stored hashed)” |
| „Configuration…” (`:284`) | otwiera ekran ustawień | realny |

### 4.2 Ekran konfiguracji (`Settings.kt:78-262`)

| Sekcja | Linie | Stan |
|---|---|---|
| przełącznik „Advanced configuration (raw)”, edytor CFG, „Load default CFG account” | `:104-127` | realne; „Load default” wstawia `nativeCfgDefault` (`:120`) |
| Encrypt / Compress / Verify server cert | `:129-133` | realne (mapowane na `ClientOption.UseEncrypt/UseCompress`, `CheckServerCert`) |
| IPv4: DHCP vs static, IP/maska/brama/DNS1/DNS2 | `:134-143` | realne; pola statyczne widoczne tylko gdy DHCP wyłączone |
| IPv4 routes: auto/manual + manualne + bypass | `:144-170` | realne, ale bez walidacji wprowadzanych prefiksów |
| IPv6: RA vs static, adres/prefiks/brama | `:172-185` | realne |
| IPv6 DNS (opcjonalny) | `:186` | **pole istnieje, ale w trybie RA jest ignorowane** — `StaticDns6` trafia do natywki tylko przez `VLanAndroidSetStaticIPv6` (`se_jni.c:735-740`) |
| IPv6 routes | `:187-213` | realne |
| Randomize MAC per connect + wyświetlenie MAC | `:219-226` | realne (`AndroidOptions.RandomMacPerConnect`, `MacAddress`) |
| Per-app routing off/only-chosen/except-chosen + wybór aplikacji | `:230-258`, `:334-413` | realne (`AppMode`/`AppList`); podpis „applies on next connect” jest zgodny z kodem (`VpnEngine.kt:579` — zmiana wymusza przebudowę interfejsu) |
| Battery optimization: exempt | `:307-331` | realne (systemowy intent) |
| Proxy: none/HTTP/SOCKS5 + host/port | `:147-172` | **Aktualizacja:** realne; typ jest zapisywany bez nadpisywania (`SeConfig.kt:267-276`) |
| Certyfikat klienta (sekcja) | `CertificateSection.kt:76-163` | **Aktualizacja:** import PKCS#12, wybór, usunięcie; wybór ustawia `AuthType 3` i usuwa hasło |
| Security (stan szyfrowania profili, „Re-check”) | `:301-329` | **Aktualizacja:** pokazuje `keystore`/`fallback` z `ProfileStore.encryptionState` |
| Auto-start: „Connect the default profile on boot” + wybór profilu domyślnego | `:331-365` | **Aktualizacja:** realne (zapis do `StartupStore`); sam boot nie był testowany |

> **Uwaga do numerów linii w tej tabeli:** wiersze sprzed rozszerzenia podają
> numery z wersji pliku, która nie miała jeszcze sekcji Proxy, certyfikatów,
> Security i auto-startu — po ich dodaniu numeracja `Settings.kt` przesunęła się.
> Wiersze oznaczone „Aktualizacja” mają numery bieżące; dla pozostałych punktem
> odniesienia jest struktura pliku (nagłówki sekcji), nie numer.

### 4.3 Powierzchnie systemowe

* Quick Settings tile (`SeTileService.kt`): przełącza **bieżący** profil, trójstan z ikon
  (pełna/zgaszona migająca), pollingu 500 ms własnym handlerem (`:26-31,62-73`) — działa,
  bo `VpnState` czyta pola statyczne procesu.
* Widget 1×1 (`VpnWidgetProvider.kt`): przypisany do profilu przez
  `WidgetConfigActivity` (`:151-181`), trójstan (`:88-128`), tap = toggle tego profilu
  (`:130-145`). **Aktualizacja:** receiver jest nadal `exported="true"`, ale akcja
  `WIDGET_TOGGLE` wymaga **tokenu per widget** (`tok_<id>` w prefs `widgets`,
  `PendingIntent.FLAG_IMMUTABLE`); broadcast bez zgodnego tokenu jest ignorowany
  i logowany (`:42-59,109-126`).
* Notyfikacja: patrz 3.7.

### 4.4 Ekrany dodane w rozszerzeniu

| Ekran | Plik | Co pokazuje / robi |
|---|---|---|
| Routing | `RoutingScreen.kt` | 5 trybów (Automatic / Full tunnel / Split / Manual / Mixed) z podpowiedziami, lista tras IPv4 i IPv6 z przełącznikiem routuj/bypass, dialog CIDR z walidacją, sekcja „Route checks” (duplikaty, pokrycie, default, podsieć VPN), znacznik „zastosowane” z `AppliedRoutes`, „Save routes” zapisuje CFG |
| Host monitoring | `MonitoringScreen.kt` | banner stanu tunelu, stan silnika + powód, Start/Stop/Check all now/Add host, filtry statusów (All/Up/Down/Unknown), lista hostów z RTT/stratą, arkusz ustawień, usuwanie z potwierdzeniem |
| Detal hosta | `HostDetailScreen.kt` | live runtime z `StateFlow`, statystyki (min/avg/max, strata, liczby sprawdzeń), wykres latencji z eventów (`MonitorSparkline.kt`), konfiguracja, ostatnie eventy, „Check now” |
| Edytor hosta | `HostEditorDialog.kt` | nazwa, IPv4/IPv6/DNS, opis, grupa, metoda ICMP/TCP/BOTH, port, interwał/timeout/próby, enabled, powiadomienia — z walidacją pól |
| Diagnostyka | `DiagnosticsScreen.kt` | sekcje Engine, VPN interface (snapshot), Connection (TLS/auth/proxy/cert), DNS (3 źródła resolverów + realne zapytania), Host monitoring, Reachability (ICMP socket, ping, TCP probe), Logs (podgląd, kopiowanie, eksport) |

Czego w UI **nadal nie ma**: konfiguracji UDP acceleration, portu UDP, `MaxConnection`,
MTU, listy zaufanych certyfikatów serwera, ekranu „o programie” poza wersją rdzenia
w nagłówku, wyboru języka, trybu ciemnego, historii sesji (trwałego logu połączeń)
oraz skanu podsieci (funkcja istnieje w `MonitorEngine.scanSubnet`, ale **żaden ekran
jej nie woła**).

---

## 5. Luki względem specyfikacji master

| Obszar | Stan w kodzie | Luka |
|---|---|---|
| Profile: tworzenie/edycja/kasowanie/kopia/rename/kolejność | pełne, `AppViewModel.kt:254-347`, `ProfileStore` (`Profiles.kt`) | brak walidacji pól; pojęcie „profil domyślny” istnieje teraz osobno (`StartupStore`) |
| Profile: walidacja | import (`AppViewModel.kt:351-386`) + walidacja tras w `RoutingScreen`; brak walidacji hosta/portu/masek adresacji | błędy parsowania CFG nadal lądują w `SeNative.lastError`, nie przy polu |
| Import/eksport CFG | `AppViewModel.kt:351-386`, `MainActivity.kt:98-128,262-273` | jeden plik = jeden profil; brak importu mini-CFG (świadomie) |
| Zachowanie nieznanych pól | triady (`SeConfig.kt:135-207`, `se_cfg.c:167-199,255-362`) | nadal brak testu round-tripu pełnego pliku |
| Certyfikaty klienta X.509 | **Aktualizacja:** import PKCS#12 → `ClientCertStore` → `SecureStore` → CFG (`AuthType 3`), UI `CertificateSection.kt` | **nie testowane przeciw serwerowi**; brak weryfikacji, czy hub akceptuje łańcuch |
| Weryfikacja certyfikatu serwera | `CheckServerCert` + CA z systemowego trust store (`SeNative.kt:60-71`, `se_jni.c:519-559`) | nadal brak UI listy CA/pinningu; etykieta weryfikacji nadal znaczy „żądano”, nie „przeszło” |
| Routing: tryby/full/split/manual/mixed | **Aktualizacja:** 5 trybów w `RouteModel.kt`, walidacja, konflikty, snapshot `AppliedRoutes` | `auto`, `split` i `full` zweryfikowane na urządzeniu (tabela jądra, 65 tras, znacznik `N of M`); Manual/Mixed, walidacja CIDR i „Route checks” w UI — bez testu |; brak zmiany tras na żywo (ograniczenie API) |
| Routing: trasy bramowe DHCP 121 | prefiksy routowane, brama ignorowana (`VpnEngine.kt:719-725`) | API `VpnService` nie ma wariantu z bramą — ograniczenie platformy |
| Monitoring hostów | **Aktualizacja:** pełny moduł (`Monitor*.kt`, `MonitoringScreen.kt`, `se_ping.c`) — ICMP/TCP/histereza/statystyki/eventy/powiadomienia/skan | ICMP/TCP i cykl życia sprawdzone na urządzeniu; powiadomienia, edytor, wykres i skan podsieci (brak UI) nie sprawdzone; chip „Unknown” obejmuje też `NO_VPN` |
| DNS: auto | z DHCP (`VpnEngine.kt:730-739`) i ze statyki przez round-trip natywny (`se_jni.c:1052-1053`) | brak RDNSS (RA huba go nie niesie) |
| DNS: ręczny | IPv4 i IPv6 w `AndroidOptions` (`Dns1/Dns2/StaticDns6`) i teraz **nadpisuje** DNS huba (`VpnEngine.kt:728-731`) | IPv6 DNS nadal tylko w trybie static; brak split-DNS (brak API) |
| DNS: diagnostyka | **Aktualizacja:** `DnsProbe` + `DnsWire` + sekcja DNS (resolvery interfejsu/sieci/profilu, A/AAAA do wskazanego serwera, resolver systemowy) | ścieżka socketowa nie testowana na urządzeniu (testy tylko kodeka) |
| Ekran diagnostyczny | **Aktualizacja:** `DiagnosticsScreen.kt` — 7 sekcji z realnych źródeł, polling 1 s | brak historii sesji i pomiarów wydajności |
| Tło / always-on / boot | FGS + wakelock + `START_STICKY` + **`BootReceiver`** + profil domyślny | brak obsługi lock-down; boot na Androidzie 12+ może zostać odrzucony przez system |
| Bezpieczeństwo: Keystore | **Aktualizacja:** `SecureStore` AES-256-GCM + AndroidKeyStore, migracja, `allowBackup="false"` + reguły backupu | brak weryfikacji na urządzeniu (`run-as`, backup) |
| Testy | **Aktualizacja:** 60 testów JVM zielonych (`app/src/test`) | brak testów instrumentacyjnych/E2E i `lint` w CI |

---

## 6. Twarde ograniczenia i ograniczenia wynikające z kodu

1. **TUN jest L3, hub jest L2** — konwersja odbywa się w IPC.c; wszystko, co nie jest IP,
   jest odrzucane (`VLanAndroid.c:936-938`). Brak mostu Ethernet, brak obsługi ARP z
   aplikacji innych niż IP.
2. **Jeden czytelnik TUN** — pompę obsługuje wyłącznie wątek natywny; `nativeSetTunFd` wolno
   wołać tylko po `nativeConnect` i przed zakończeniem sesji (komentarz `VpnEngine.kt:728-734`).
   Adresy/routing/DNS są niezmienne w czasie życia interfejsu: każda zmiana wymaga
   `establish()` (nowy interfejs = dla Androida zmiana sieci).
3. **Brak `protect()`; aplikacja jest w tunelu** — transport wyklucza się adresowo
   (`/32`,`/128` z `Hostname`), a nie przez wyłączenie pakietu. Każda nowa droga
   wyjścia z procesu aplikacji (nowe gniazdo, własny resolver) musi trafić do
   bypassów albo spowoduje pętlę (§3.6).
4. **MTU 1500 zaszyte** (`VpnEngine.kt:583`) i wchodzi do odcisku interfejsu (`:429`).
5. **`NumRetry` w C jest zerowane** (`se_jni.c:689`) — reconnect jest w 100% po stronie
   Kotliny; nie wolno „wrócić” do retry w sesji bez przepisania `workerLoop`.
6. **DHCPv6 nie istnieje** w tym kliencie (`VLanAndroid.h:196-199`, `VpnEngine.kt:608-619` —
   komentarze wprost), więc
   hub bez autonomous-flag w RA daje interfejs tylko z link-local (`VpnEngine.kt:608-619`).
7. **RA huba nie niesie RDNSS** — DNS przez IPv6 z RA jest zawsze pusty
   (`VLanAndroid.c:1640-1643`).
8. **Brak ICMP/DNS jako transportu po stronie klienta** — w tym drzewie VPN over ICMP/DNS
   istnieje wyłącznie jako listener serwera (`src/Cedar/Server.c:1345,6266-6269,6899-6903`);
   w `Client.c`/`Session.c`/`Protocol.c` nie ma ścieżki klienta.
9. **UDP acceleration nieaktywne** — wymaga `ClientOption.PortUDP != 0`
   (`Protocol.c:4458`), a aplikacja nigdy nie ustawia `PortUDP`; NAT-T działa niezależnie
   (`Protocol.c:6276`).
10. **Kontrola certyfikatu serwera to „żądanie weryfikacji”** — `SslOption` powstaje tylko
    przy `CheckServerCert` (`Session.c:2013-2027`), a UI pokazuje „CA-verified” na podstawie
    samego `SslOption != NULL` (`se_jni.c:1423`).
11. **`AuthType 4/5` (secure device, OpenSSL engine)** są w kodzie Cedar
    (`Client.c:9273-9291`), ale na Androidzie nie mają dostawcy — nieużywalne.
12. **`nativeRelease` nie jest wołane** — brak teardownu Mayaqua (`SeNative.kt:97`).
13. **Bezpieczeństwo manifestu**: `VpnWidgetProvider` jest nadal `exported="true"`
    (`AndroidManifest.xml:79-90`) — musi, bo launcher dostarcza kliknięcia — ale
    `WIDGET_TOGGLE` bez zgodnego tokenu per widget jest ignorowany
    (`VpnWidgetProvider.kt:42-59`), więc obcy pakiet nie przełączy już VPN.
    `STATE_CHANGED` pozostaje nieszkodliwe (tylko odświeża widok).
    `QUERY_ALL_PACKAGES` (`AndroidManifest.xml:7`) jest wymagane przez wybór
    aplikacji do per-app routingu (`Settings.kt:61-81`) — polityka Play wymaga
    uzasadnienia. `allowBackup` jest teraz `false` z regułami backupu
    (`AndroidManifest.xml:16-18`).

---

## 7. Ryzyka przy rozbudowie — gdzie dotykać, czego nie psuć

1. **`VpnEngine.establishSession` (`VpnEngine.kt:500-893`)** to najbardziej wrażliwe miejsce:
   kolejność `nativeConnect` → polling statusu → `nativeGetIPv4Info`/`nativeGetIPv6Config` →
   `Builder.establish()` → `nativeSetTunFd` jest kontraktem z natywką. Zmiana kolejności
   (np. „najpierw interfejs, potem DHCP”) zerwie dopasowanie adresów i spowoduje
   `establish()` z pustymi adresami.
2. **`ifaceFingerprint` (`:487-498`)** — każde nowe wejście Buildera (DNS, MTU, trasy, app
   filter) musi tam trafić, inaczej reconnect zostawi stary interfejs z nieaktualną
   konfiguracją.
3. **`g_lock` w `se_jni.c` (`:47`)** serializuje dostęp do `g_v` i cache; każda nowa funkcja
   JNI dotykająca `VLAN_ANDROID` musi go wziąć (wzór: `nativeGetStatus` `:952-998`).
4. **Lista `IPC->IPv6RouterAdvs` ma jednego pisarza** (wątek pompy); getter JNI tylko czyta
   (`VLanAndroid.c:1539-1545`). Dodanie usuwania/dodawania wpisów z wątku JNI wprowadzi
   wyścig z `IPCIPv6AddRouterPrefixes`.
5. **`VLanAndroidSetTunFd` drenuje kolejkę** (`:1170-1189`) — przy dodaniu własnej kolejki w
   Kotlinie trzeba pamiętać, że pakiety sprzed przejęcia fd są świadomie wyrzucane.
6. **`ProfileStore` nie może dotykać `SeNative`** (`Profiles.kt:11-13`) — czyta go usługa
   przed inicjalizacją natywki (`VpnEngine.kt:192`). Dodanie tam wywołań JNI = crash przy
   starcie po restarcie procesu.
7. **Reindeksacja profili** (`Profiles.kt:73-91`) przenosi `cfg_*` i aktualizuje
   `SeNative.activeProfileId` (`AppViewModel.kt:328-347`); nowe miejsce trzymające
   identyfikator profilu musi być aktualizowane tak samo.
8. **`ProxyType` — naprawione.** Poprzednio `toCfg` wymuszał SOCKS5, gdy
   `proxyHost` był niepusty, i psuł profile HTTP. Teraz `applyProxy`
   (`SeConfig.kt:267-276`) zachowuje typ profilu (0/1/3), a 3 jest tylko
   domyślną wartością dla starych profili bez typu.
9. **Dokumentacja vs kod**: `BUILD_ANDROID.md:135-136` twierdzi, że „starszy liniowy mini-CFG
   istnieje jako legacy fallback”, ale `nativeConnect` odrzuca wszystko poza CFG konta
   (`se_jni.c:630-637`); resztki obsługi legacy są tylko w `VpnEngine.parseRetryParams`
   (`:274-289`). Import takiego pliku kończy się profilem, który się nie połączy.
10. **Start aplikacji blokuje wątek UI**: `AppViewModel.load()` woła `prepareAndInit` →
    `nativeInit` (InitMayaqua/InitCedar) synchronicznie (`AppViewModel.kt:82`,
    `SeNative.kt:48-55`). Każda nowa praca startowa tam dołożona pogorszy zimny start.
11. **Brak testów i brak bramki testowej** — każda zmiana w natywce (JNI, VLanAndroid) jest
    weryfikowalna wyłącznie na urządzeniu; CI nie uruchomi nawet `lint`.

---

## 8. Wykryte defekty i niespójności (do decyzji leada)

| # | Objaw | Miejsce |
|---|---|---|
| 1 | ~~`ProxyType` przepisywany na SOCKS5 przy każdym zapisie profilu z proxy~~ — **naprawione** (`SeConfig.kt:267-276`) | `SeConfig.kt:267-276` vs `Cedar.h:285-288` |
| 2 | Domyślny hub we wzorcu CFG (`CUPAYAM`) różny od domyślnego w modelu (`SERVERVPN`) | `se_jni.c:153`, `SeConfig.kt:56`, `se_jni.c:666` |
| 3 | „Legacy fallback” mini-CFG nie może się połączyć (dokumentacja ≠ kod) | `BUILD_ANDROID.md:135-136`, `se_jni.c:630-637` |
| 4 | IPv6 DNS w UI widoczny w trybie RA, ale ignorowany | `Settings.kt:186`, `se_jni.c:735-740` |
| 5 | Etykieta „CA-verified” = „weryfikacja włączona”, nie „przeszła” | `se_jni.c:1423`, `UiStatus.kt:23` |
| 6 | **Zmienione:** `AndroidOptions.RoutesMode` nadal jest usuwany, ale teraz istnieje jego zamiennik `RoutesMode4/6` (odczyt z fallbackiem, `SeConfig.kt:355-357`); brak wersjonowania migracji | `SeConfig.kt:182-188` |
| 7 | `nativeRelease` zadeklarowane, nieużywane; brak teardownu Mayaqua | `SeNative.kt:97`, `se_jni.c:501-514` |
| 8 | `ACTION_REVOKE` zdefiniowane, ale nieosiągalne (brak w manifeście) | `VpnEngine.kt:33,130` |
| 9 | ~~`exported` receiver widgetu pozwala obcemu pakietowi przełączyć VPN~~ — **naprawione**: token per widget (`VpnWidgetProvider.kt:42-59,109-126`) | `AndroidManifest.xml:79-90` |
| 10 | ~~`allowBackup="true"` bez reguł ekstrakcji dla profili z sekretami~~ — **naprawione**: `allowBackup="false"` + `data_extraction_rules.xml` (`AndroidManifest.xml:16-18`) | — |
| 11 | `isMinifyEnabled = false` w release (brak R8), brak reguł keep dla JNI | `app/build.gradle.kts:147` |
| 12 | Deklaracja Javy 17 vs dokumentacja „Temurin 25” | `app/build.gradle.kts:164-165`, `BUILD_ANDROID.md:44` |
| 13 | `setBlocking(true)` natychmiast nadpisane przez `O_NONBLOCK` w natywce (mylące) | `VpnEngine.kt:582`, `VLanAndroid.c:1159` |

---

## 9. Czego ten audyt **nie** stwierdza

Część pierwotna (sprzed rozszerzenia):

* Nie budowano APK ani nie uruchamiano aplikacji — ówczesne statusy „IMPLEMENTED_*”
  w `FEATURE_MATRIX.md` były wynikiem analizy kodu, nie testu.
* Nie weryfikowano zachowania huba (DHCP/RA, weryfikacja certyfikatów, RADIUS) — to zależy
  od konfiguracji serwera.
* Nie analizowano wydajności pompy pakietów ani zużycia baterii.

Po rozszerzeniu (2026-11-27) **nadal nie stwierdzono**:

* zachowania huba dla RADIUS/NT-domain/AD i certyfikatów klienta — klient przekazuje
  dane 1:1, ale żaden z tych trybów nie był testowany;
* transmisji IPv6 (serwer testowy bez IPv6), więc ścieżka RA/static w danych jest
  niesprawdzona;
* stabilności wielogodzinnej, zużycia baterii i CPU;
* zachowania pod always-on/lock-down, po restarcie urządzenia (`BootReceiver`)
  i na `arm64-v8a` (artefakt istnieje w `dist/`, brak urządzenia);
* powiadomień monitoringu i skanu podsieci.

Defekty wykryte i naprawione w trakcie pracy (szczegóły w `PROJECT_STATUS.md` §5):
brakujący `hamcore.se2` w APK (crash przy starcie), niezgodne symbole JNI
`nativeSupported`/`nativeLastError`, nieuwierzytelniony `WIDGET_TOGGLE`, profile
w jawnym tekście w SharedPreferences, nadpisywany `ProxyType`, ekrany rysowane pod
paskiem aplikacji, brak przewijania `RoutingScreen` (przycisk „Save routes”
nieosiągalny), `onVpnLost` nie zatrzymywał monitoringu, gdy scheduler sam
zauważył spadek, auto-start raportowany jako „Started by you”.
