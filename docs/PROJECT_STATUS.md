# PROJECT STATUS — stan aktualny klienta

Data zebrania dowodów: **2026-11-27** (sesja budowy i testu opisanego
w `TESTING.md` §4). Dokument rozdziela to, co **udowodnione na urządzeniu**, od
tego, co tylko **skompilowane**, i od tego, czego **nie testowano**.

Wersje: Android SDK 36, NDK 30.0.16248370, CMake 4.1.2, AGP 9.5.1, Gradle 9.6.1,
Kotlin 2.4.21, JDK 21; `org.softether.android`, `1.0-android-preview`, versionCode
59, minSdk 29 / targetSdk 35.

---

## 1. Udowodnione na urządzeniu

Środowisko: emulator **Android 14 (API 34, x86_64)**; serwer: SoftEther VPN
Server **5.02 Build 5192** zbudowany z tego samego drzewa, hub `DEFAULT`,
użytkownik `testuser`, SecureNAT włączony; transport TLS.

| Co | Dowód |
|---|---|
| Build `:app:assembleDebug` dla `x64-android` i instalacja APK | APK `app-debug.apk` 57 208 925 B, zawiera `lib/x86_64/libcedar.so`, `libmayaqua.so`, `libsoftether.so`, `assets/hamcore.se2` (12 163 255 B) |
| Aplikacja startuje (po naprawie brakującego `hamcore.se2`) | brak crashu przy starcie, `assets/hamcore.se2` ekstrahowany do `filesDir` (`KT/VpnEngine.kt:895-904`) |
| Połączenie z realnym hubem po TLS | `Status: Connected.`; `tun0 = 192.168.30.10/24` (lease SecureNAT), DNS `192.168.30.1` |
| Automatyczny routing IPv4 (tryb `auto`) | 32 prefiksy IPv4 w interfejsie; log silnika: `interface rebuilt: 192.168.30.10/24 dns=[192.168.30.1] routes v4=32 v6=0 auto4=true auto6=true` |
| DNS z huba zastosowany na interfejsie | `applied DNS 192.168.30.1` (ekran diagnostyczny + log) |
| Przejście danych przez tunel | `ping 192.168.30.1` (brama SecureNAT, osiągalna **tylko** przez tunel) OK; `ping 8.8.8.8` OK |
| Natywny ICMP w aplikacji **wewnątrz** tunelu | probe do `192.168.30.1` → `answered in 160 ms`; poprzednio cały pakiet aplikacji był wykluczony z VPN, więc probe omijał tunel — teraz wykluczany jest tylko endpoint transportu (per-adres) |
| Monitoring hostów: ICMP | host `Up`, `last 103 ms`, `loss 0 %` |
| Monitoring hostów: TCP | host TCP:53 `Down`, powód `connect failed` (realny wynik negatywny) |
| Stany i filtry monitoringu | `All 2 / Up 1 / Down 1 / Unknown 0` |
| Ekran diagnostyczny czyta realny stan | core `5.02.5192`, handle `CONFIG_OK`, `Connected.`, `192.168.30.10/24`, applied DNS `192.168.30.1`, lista prefiksów routowanych, listy manual/ignored, gniazdo ICMP `available` |
| Testy jednostkowe | `:app:testDebugUnitTest` zielone: 60 testów, 0 porażek (`TESTING.md` §2.2) |
| Wariant **release** na urządzeniu | APK `dist/softether-vpnclient-1.0-x86_64-release.apk` (45 260 777 B) zainstalowany na emulatorze API 34, uruchomiony, połączony z serwerem testowym (`tun0 = 192.168.30.10/24`), ping przez tunel OK, monitoring wystartował automatycznie — runtime wariantu release jest udowodniony, nie tylko `assembleDebug` |
| Routing end-to-end (split) | eksport CFG z aplikacji → kopia z `RoutesMode4 manual` + `ManualRoutes4 192.168.30.0/24` → import przez aplikację → w jądrze **tylko** `192.168.30.0/24 dev tun0` (bez trasy domyślnej), `ping 192.168.30.1` przez tunel OK |
| Routing end-to-end (full tunnel) | przełączenie na „Full tunnel” w UI → `Save routes` → reconnect → **65** wpisów tras na `tun0` (default route dzielony), ruch przez tunel |
| Znacznik „zastosowane” na ekranie tras | ekran pokazał `Applied in the running VPN: 1 of 1 route(s)`; po zmianie trybu poprawnie `0 of 1` |
| Import/eksport CFG i profile | import utworzył profil `p2` (`p1`/`p2` w `profiles.xml`); wyeksportowany plik to poprawny CFG konta (`declare root`/`AccountDatabase/Account0` z `ClientOption`, `ClientAuth` `AuthType 1` + `HashedPassword`, `AndroidOptions`) |
| Cykl życia monitoringu | po połączeniu ekran: „Auto-started when the VPN connected”; po rozłączeniu log `vpn lost: probing already paused by the scheduler` + `stop: vpn_lost`, hosty w „No VPN”, wyniki prob w locie odrzucone (`probe result dropped (tunnel is down)`), statystyki zachowane |
| ICMP z procesu aplikacji przez tunel | `ICMP socket: available`; natywny probe `192.168.30.1 answered in 160 ms` (aplikacja wewnątrz interfejsu VPN) |

Dodatkowo, jako dowód pośredni (kod + artefakt, nie scenariusz urządzeniowy):
trzy APK w `dist/` sprawdzone inspekcją ZIP — każdy ma dokładnie jedno drzewo
`lib/<abi>/` z `libcedar.so`, `libmayaqua.so`, `libsoftether.so` oraz
`assets/hamcore.se2` (12 163 255 B).

---

## 2. Skompilowane, ale bez testu na urządzeniu

| Obszar | Stan |
|---|---|
| `arm64-v8a` | **zbudowany, nie uruchomiony**: `dist/softether-vpnclient-1.0-arm64-v8a-release.apk` (44 670 965 B) istnieje i ma poprawne `lib/arm64-v8a/`, ale nie było urządzenia arm64 do testu |
| `armeabi-v7a` | skonfigurowany triplet `arm-neon-android` (`app/build.gradle.kts:71`), **nie zbudowany** |
| Tryby tras Manual i Mixed | `auto`/`split`/`full` zweryfikowane end-to-end; Manual (auto off, pusta lista) i Mixed nie były przełączane na żywym tunelu; walidacja CIDR i sekcja „Route checks” nieklikane na urządzeniu |
| Ekran monitoringu — dodawanie/edycja/usuwanie hostów, detale, sparkline, ustawienia | kod + 11 testów `MonitorCore`; na urządzeniu sprawdzone listy/statusy/filtry i cykl auto-start/auto-stop, nie sprawdzono edytora i wykresu |
| Skan podsieci (`MonitorEngine.scanSubnet`) | kod istnieje, **żadne UI go nie woła** (brak referencji poza `MonitorEngine.kt`) — funkcja nieosiągalna dla użytkownika |
| Powiadomienia monitoringu (`MonitorNotifications`) | kod + kanał `monitor`; nie wywołane na urządzeniu |
| Auto-connect po restarcie (`BootReceiver`) | kod + przełącznik w Ustawieniach; nie testowane |
| Szyfrowanie profili (`SecureStore`, AES-GCM/Keystore) | kod + migracja; nie zweryfikowane na urządzeniu (brak testu `run-as`/backup) |
| Token per widget (`VpnWidgetProvider`) | kod; nie testowane wysłaniem obcego broadcastu |
| Certyfikaty klienta (`ClientCertStore`, `PemCodec`, `CertificateSection`) | kod; import PKCS#12 i auth `AuthType 3` **nie testowane przeciw serwerowi** |
| Proxy HTTP/SOCKS5 w UI | pole i zachowanie `ProxyType` (`KT/Settings.kt:150-171`, `KT/SeConfig.kt:267-276`); brak testu z realnym proxy |
| IPv6 w danych | brak IPv6 na serwerze testowym (`routes v6=0`); ścieżka RA/static niesprawdzona w transmisji |
| Rozłączenie i ponowne połączenie (czysty stop, reconnect, backoff) | kod; w tej sesji nie wykonano scenariusza stop/reconnect z pomiarem |
| Motyw/ciemny tryb, i18n | brak implementacji (UI po angielsku, `MaterialTheme` domyślny) |

---

## 3. Nie testowane (z przyczyną)

| Obszar | Przyczyna |
|---|---|
| Certyfikaty klienta X.509 przeciw serwerowi | brak skonfigurowanego huba z auth certyfikatowym; wymaga wystawienia CA i wpisu w `vpncmd` |
| Powiadomienia (monitoring, kanał `monitor`) | nie wywołane; wymaga zgodnego scenariusza „host padł” i zgody `POST_NOTIFICATIONS` |
| Always-on VPN / lock-down | funkcja systemowa; wymaga włączenia w Ustawieniach i restartu; zachowanie usługi pod always-on nieznane (`ANDROID_LIMITATIONS.md` §4) |
| Boot auto-connect | wymaga restartu urządzenia i Android 12+ potrafi odmówić startu FGS z tła (`KT/BootReceiver.kt:51-58`) |
| `arm64-v8a` na realnym sprzęcie | artefakt istnieje (`dist/…-arm64-v8a-release.apk`), ale w tej sesji nie było urządzenia/emulatora arm64 |
| IPv6 w transmisji | serwer testowy bez IPv6 |
| RADIUS / NT-domain / AD | konfiguracja huba; klient nie ma własnej logiki (przekazuje login 1:1) |
| Stabilność wielogodzinna | test trwał jedną sesję |
| Bateria/CPU | brak pomiarów (`dumpsys batterystats`, `top`) |
| SMB/RDP do realnego LAN-u przez tunel | brak hosta w sieci za hubem; sprawdzono tylko bramę SecureNAT i 8.8.8.8 |
| Zachowanie pod OEM killers (ColorOS/MIUI) | brak takiego urządzenia; kafelek ma obejście pollem 500 ms (`KT/SeTileService.kt:17-18`) |

---

## 4. Bieżące ograniczenia (skrót)

1. **TUN jest L3** — brak mostu Ethernet, broadcastu i VLAN-ów; pakiety nie-IP
   są odrzucane (`ANDROID_LIMITATIONS.md` §1).
2. **`addRoute` bez next-hop** — brama z DHCP option 121 jest informacyjna;
   trasy lądują w tunelu (`KT/VpnEngine.kt:676-679`).
3. **Zmiana tras/DNS wymaga przebudowy interfejsu** — czyli rozłączenia
   i połączenia; ekran tras mówi to wprost (`KT/RoutingScreen.kt:210-213`).
4. **Monitoring żyje tylko z procesem usługi VPN** — brak WorkManagera; po
   ubiciu procesu nie ma probe'ów (`ARCHITECTURE.md` §4).
5. **IPv6: brak DHCPv6** — hub bez flagi autonomous daje tylko link-local
   (`KT/VpnEngine.kt:608-619`).
6. **Sekrety w profilu** są szyfrowane kluczem urządzenia, ale hasło w formie
   `AuthType 1` jest hashem SHA-1 z solą użytkownika — to format SoftEther, nie
   dodatkowa ochrona.
7. **`nativeRelease` nie jest wołane** — Mayaqua/Cedar żyją do końca procesu
   (`KT/SeNative.kt:97`).
8. **Brak `lint`/testów instrumentacyjnych w CI** — jedyna bramka to kompilacja
   i 60 testów JVM.

---

## 5. Naprawione błędy (potwierdzone w tej sesji)

| Objaw | Przyczyna | Poprawka |
|---|---|---|
| Crash przy starcie | brak `assets/hamcore.se2` w APK (upstreamowy CMake go nie generował) | `scripts/gen-hamcore.ps1` + kopia do `app/src/main/assets` (`TESTING.md` §2.1) |
| Diagnostyka pokazywała „ICMP not permitted”, choć pingi działały | niezgodność nazw symboli JNI dla `nativeSupported`/`nativeLastError` | symbole w `CPP/se_ping.c:230-247` zgodne z `KT/NativePing.kt:55-58` |
| Obca aplikacja mogła przełączyć VPN | `VpnWidgetProvider` przyjmował `WIDGET_TOGGLE` od dowolnego nadawcy | token per widget w `PendingIntent` (`KT/VpnWidgetProvider.kt:42-59,109-126`) |
| Profile w jawnym tekście w SharedPreferences | brak szyfrowania | `SecureStore` AES-256-GCM + Keystore, migracja, `allowBackup=false` (`CONFIGURATION.md` §6) |
| `ProxyType` nadpisywany na SOCKS5 przy każdym zapisie | `toCfg` wymuszał 3, gdy host proxy niepusty | zachowanie typu profilu (`KT/SeConfig.kt:267-276`) |
| Ekrany rysowane pod paskiem aplikacji | brak paddingu `Scaffold` na ekranach funkcji | `Modifier.padding(padding)` (`KT/MainActivity.kt:173-201`) |
| „Save routes” i „Route checks” nieosiągalne na ekranie tras | korzeń `RoutingScreen` nie miał przewijania w pionie | `fillMaxSize()` + `verticalScroll(rememberScrollState())` (`KT/RoutingScreen.kt:85-86`) |
| Monitoring nie zatrzymywał się po zerwaniu tunelu | `onVpnLost` kończyło się wcześnie, gdy scheduler sam zauważył spadek — `autoStopOnVpnLoss` nigdy nie działał | decyzja o stopie niezależna od tego, kto zauważył spadek (`KT/MonitorEngine.kt:199-210`) |
| Auto-start monitoringu raportowany jako „Started by you” | brak powodu odróżniającego start automatyczny | nowy powód `auto_vpn` → „Auto-started when the VPN connected” (`KT/MonitorEngine.kt:180-183`, `KT/MonitoringScreen.kt:778-786`) |
