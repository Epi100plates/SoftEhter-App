# FINAL REPORT — dostawa rozszerzonego klienta SoftEther VPN na Androida

Raport wykonawczy zgodny z §79 planu. Struktura: co zrobiono → co było → co
zmieniono → pliki → co działa/przetestowano → ograniczenia → instrukcje.
Dowody i granice weryfikacji: `PROJECT_STATUS.md`, `TESTING.md`.

Repozytorium: `D:\Deepseekapp\softetherapp\SoftEtherVPN` (HEAD `790cad9`),
aplikacja w `SoftEtherVPN-Android/`. Data pracy i dowodów: **2026-11-27**.

---

## 1. Co zostało zaimplementowane

Warstwy dodane w całości (wcześniej nie istniały w aplikacji):

1. **Routing** — 5 trybów (Automatic, Full tunnel, Split, Manual, Mixed),
   walidacja CIDR z komunikatami, wykrywanie duplikatów/pokrycia/domyślnej
   trasy/kolizji z podsiecią VPN, snapshot „co jest realnie zastosowane”.
2. **Monitoring hostów** — ICMP przez ping socket (bez roota), TCP, hybryda
   ICMP+TCP, histereza progów, statystyki RTT/straty, eventy, powiadomienia,
   skan podsieci (silnik; bez UI), edytor hosta, ekran detalu z wykresem.
3. **Diagnostyka** — ekran z 7 sekcji czytających realny stan silnika,
   interfejsu i sieci; pierścień logów w pamięci; własny klient DNS (A/AAAA,
   resolver systemowy); testy ping/TCP/DNS wykonywane na żądanie.
4. **Bezpieczeństwo** — szyfrowanie CFG profili AES-256-GCM kluczem
   AndroidKeyStore + migracja starych danych, wyłączony backup, token per widget,
   certyfikaty klienta (PKCS#12 → PEM → `AuthType 3`).
5. **Auto-start** — profil domyślny + `BOOT_COMPLETED`/`MY_PACKAGE_REPLACED`.
6. **Testy** — 60 testów JVM na czystej logice (routing, auth/proxy, scheduler
   monitoringu, kodek DNS).

## 2. Co było już w oryginalnym projekcie (upstream)

- Klient Android w `SoftEtherVPN-Android/`: `MainActivity`, `Settings`, `Dialogs`,
  `Profiles`, `SeConfig`, `SeNative`, `VpnEngine` (VpnService + worker + retry),
  `VpnNotifier`, `SeTileService`, `VpnWidgetProvider`, `VpnState`, `UiStatus`,
  `AppViewModel`, `NetRoutes`, `AndroidManifest.xml`, `build.gradle.kts`,
  `CMakeLists.txt`, JNI `se_jni.c` i `se_cfg.c`.
- Rdzeń SoftEther: Cedar, Mayaqua, libhamcore, `src/bin/hamcore`, `VLanAndroid.c`
  (PACKAGE_ADAPTER L2↔L3), `vcpkg.json`.
- Zachowania zastane (nie zmieniane w tym zadaniu): transport TCP+TLS do huba,
  DHCP/RA przez `VLanAndroid`, cache lease, reconnect z backoffem, trójstan
  kafelka/widgetu, per-app filter, `CheckServerCert` + kotwice CA z systemu.

## 3. Co zostało zmienione (zachowanie)

| Zmiana | Powód |
|---|---|
| Aplikacja jest **w** tunelu; poza tunel wykluczany jest tylko endpoint transportu (per-adres) | poprzednio cały pakiet był wykluczony, więc probe'y i DNS omijały tunel — monitoring mierzył złą drogę |
| `SecureStore` zamiast jawnych SharedPreferences | hasła/klucze w backupie i w `run-as` |
| `ProxyType` zachowany przy zapisie | profil HTTP był po cichu zmieniany na SOCKS5 |
| Token per widget w `WIDGET_TOGGLE` | obcy pakiet mógł przełączyć VPN |
| `allowBackup=false` + reguły backupu | profile z sekretami nie wychodzą z urządzenia |
| Snapshot `AppliedRoutes` + komunikaty „zastosowane” | użytkownik rozróżnia „zapisane w profilu” od „włączone na interfejsie” |
| Auto-start (boot) + profil domyślny | brakowało wcześniej jakiegokolwiek mechanizmu |
| Padding `Scaffold` na ekranach funkcji | treść rysowała się pod paskiem aplikacji |
| `hamcore.se2` generowany poza Gradle | upstreamowy CMake nie umiał go zbudować dla Androida → crash przy starcie |
| Nazwy symboli JNI `NativePing.*` | diagnostyka raportowała „ICMP not permitted”, choć pingi działały |

## 4. Pliki dodane

Aplikacja (`SoftEtherVPN-Android/`):

```
app/src/main/cpp/se_ping.c
app/src/main/java/org/softether/android/{AppliedRoutes,BootReceiver,CertificateSection,
  ClientCertStore,DiagnosticsScreen,DnsProbe,HostDetailScreen,HostEditorDialog,LogRing,
  MonitorEngine,MonitorModels,MonitorNotifications,MonitorProber,MonitorSparkline,
  MonitorStore,MonitoringScreen,NativePing,PemCodec,RouteModel,RoutingScreen,
  SecureStore,StartupStore}.kt
app/src/main/res/xml/data_extraction_rules.xml
app/src/test/java/org/softether/android/{RouteRulesTest,SeConfigAuthTest,
  MonitorEngineTest,DnsProbeTest}.kt
```

Narzędzia i dokumentacja (`D:\Deepseekapp\softetherapp\`):

```
scripts/{build-android,agent-check,gen-hamcore,build-server}.ps1
SoftEtherVPN/docs/{AUDIT,FEATURE_MATRIX,ARCHITECTURE,ROADMAP,TESTING,PROJECT_STATUS,
  TODO,THIRD_PARTY_LICENSES,CONFIGURATION,ROUTING,MONITORING,ANDROID_LIMITATIONS,
  FINAL_REPORT}.md
```

## 5. Pliki zmodyfikowane

`git diff --stat` (10 plików, +671/−125):

| Plik | Zmiana |
|---|---|
| `SoftEtherVPN-Android/CMakeLists.txt` | `se_ping.c` w bibliotece `softether` |
| `SoftEtherVPN-Android/app/build.gradle.kts` | zależności testowe (`junit`, `kotlinx-coroutines-test`) |
| `app/src/main/AndroidManifest.xml` | `RECEIVE_BOOT_COMPLETED`, `BootReceiver`, `allowBackup=false` + reguły, widget (token) |
| `…/AppViewModel.kt` | import/eksport, adopcja CFG z ekranu tras, migracja MAC/per-app |
| `…/MainActivity.kt` | 5 ekranów + nawigacja, launchery SAF (CFG, log), padding |
| `…/Profiles.kt` | CFG przez `SecureStore`, `encryptionState`, reindeks z profilem domyślnym |
| `…/SeConfig.kt` | `applyAuth` (w tym certyfikat), `applyProxy`, nowe klucze `AndroidOptions` |
| `…/Settings.kt` | proxy, certyfikaty, security, auto-start, wybór aplikacji |
| `…/VpnEngine.kt` | trasy/bypassy/endpoint transportu, snapshot `AppliedRoutes`, hooki monitoringu, filtr aplikacji |
| `…/VpnWidgetProvider.kt` | token per widget |

## 6. Co działa (potwierdzone na urządzeniu)

Emulator Android 14 (API 34, x86_64) + SoftEther VPN Server **5.02 Build 5192**
(hub `DEFAULT`, user `testuser`, SecureNAT), transport **TLS**:

- start aplikacji (po dodaniu `assets/hamcore.se2`), brak crashu;
- wariant **release** (`dist/…-x86_64-release.apk`) zainstalowany i uruchomiony
  na tym samym emulatorze — połączenie i ruch przez tunel działają tak samo jak
  w debug;
- połączenie: `Status: Connected.`, `tun0 = 192.168.30.10/24`, DNS
  `192.168.30.1`, **32 prefiksy IPv4** (tryb auto), log:
  `interface rebuilt: 192.168.30.10/24 dns=[192.168.30.1] routes v4=32 v6=0 auto4=true auto6=true`;
- dane przez tunel: `ping 192.168.30.1` (brama SecureNAT — tylko przez tunel) OK,
  `ping 8.8.8.8` OK;
- natywny ICMP **z wnętrza tunelu** (proces aplikacji): `answered in 160 ms`;
- routing end-to-end: split przez CFG (`RoutesMode4 manual` +
  `ManualRoutes4 192.168.30.0/24`) → jądro ma **tylko** `192.168.30.0/24 dev
  tun0`; full tunnel z UI → **65** tras na `tun0`; znacznik
  `Applied in the running VPN: 1 of 1 route(s)` i `0 of 1` po zmianie trybu;
- import/eksport CFG: import utworzył profil `p2`, wyeksportowany plik jest
  poprawnym CFG konta (`ClientOption` + `ClientAuth` `AuthType 1` +
  `HashedPassword` + `AndroidOptions`);
- monitoring: ICMP `Up` / `103 ms` / `loss 0 %`; TCP:53 `Down` („connect failed”);
  filtry `All 2 / Up 1 / Down 1 / Unknown 0`; cykl życia: „Auto-started when the
  VPN connected” → po rozłączeniu `stop: vpn_lost`, hosty „No VPN”, statystyki
  zachowane;
- diagnostyka: core `5.02.5192`, `CONFIG_OK`, `Connected.`, adres, applied DNS,
  lista prefiksów, listy manual/ignored, ICMP socket `available`.

## 7. Co zostało przetestowane

| Test | Wynik |
|---|---|
| `:app:assembleDebug` (x64-android) | SUCCESS, APK 57 208 925 B z `lib/x86_64/{libcedar,libmayaqua,libsoftether}.so` + `assets/hamcore.se2` (12 163 255 B) |
| `:app:assembleRelease` (x86_64 i arm64-v8a) | SUCCESS; `dist/softether-vpnclient-1.0-x86_64-release.apk` 45 260 777 B, `dist/softether-vpnclient-1.0-arm64-v8a-release.apk` 44 670 965 B; inspekcja ZIP: jedno drzewo `lib/<abi>/` + `assets/hamcore.se2` w każdym |
| `:app:testDebugUnitTest` (finalna bramka) | exit 0: 60 testów, 0 porażek, 0 błędów |
| Instalacja + start na emulatorze (debug i release) | OK |
| Połączenie TLS do realnego serwera | OK |
| DHCP z SecureNAT + trasy auto + DNS | OK |
| Ruch danych przez tunel (ping do bramy huba i do internetu) | OK |
| Split tunnel z CFG (tylko `192.168.30.0/24` w tabeli jądra) | OK |
| Full tunnel z UI (65 tras, default dzielony) | OK |
| Znacznik „zastosowane” (`1 of 1` → `0 of 1`) | OK |
| Import/eksport CFG (profil `p2`, poprawny `declare root`) | OK |
| Monitoring ICMP i TCP (wynik dodatni i ujemny) | OK |
| Cykl życia monitoringu (auto-start, `vpn_lost`, `NO_VPN`, odrzucone probe'y) | OK |
| Ekran diagnostyczny (odczyt realnego stanu, ICMP przez tunel) | OK |

## 8. Co nie zostało przetestowane (i dlaczego)

Certyfikaty klienta przeciw serwerowi (brak huba z auth certyfikatowym),
powiadomienia monitoringu, always-on/lock-down, auto-connect po restarcie,
`arm64-v8a` na sprzęcie (artefakt jest w `dist/`, brak urządzenia arm64),
`armeabi-v7a` (nie zbudowany), transmisja IPv6 (serwer bez IPv6),
RADIUS/NT-domain/AD, stabilność wielogodzinna, bateria/CPU, SMB/RDP do LAN-u,
proxy z realnym serwerem proxy, tryby tras Manual i Mixed, walidacja CIDR
i „Route checks” w UI, skan podsieci (brak UI), edytor hosta i wykres
(nieklikane na urządzeniu), eksport logu do pliku.

Żaden test nie **nie przeszedł**; powyższe po prostu nie zostały uruchomione.

## 9. Ograniczenia Androida

TUN jest L3 (brak L2/broadcast/VLAN), `addRoute` bez next-hop (brama DHCP 121
informacyjna), ICMP zależy od uprawnienia ping-socket, brak split-DNS API,
always-on/lock-down to funkcje systemu, zmiana tras/DNS wymaga nowego
`establish()`, monitoring żyje tylko z procesem usługi VPN, OEM killers mogą
zabić proces. Szczegóły: `ANDROID_LIMITATIONS.md`.

## 10. Co wymaga roota (opcjonalne, **nie** zaimplementowane)

TAP/bridge L2, surowe gniazda ICMP, `iptables`/policy routing, programowe
always-on, zmiana MAC urządzenia. Aplikacja działa bez roota i nie próbuje go
używać (`ANDROID_LIMITATIONS.md` §8).

## 11. Co zależy od serwera

DHCP/RA i przydział adresów, DNS huba, obsługa RADIUS/NT-domain/AD, certyfikaty
klienta i serwera, polityki SecureNAT/Local Bridge, UDP acceleration (wymaga
`PortUDP`), VPN over ICMP/DNS (w tym drzewie tylko po stronie serwera).

## 12. Jak zbudować APK

```powershell
# 1) zasób hamcore (raz, po zmianie src/bin/hamcore)
powershell -File scripts\gen-hamcore.ps1

# 2) APK dla emulatora x86_64 (debug)
powershell -File scripts\build-android.ps1 -Triplet x64-android

# 3) APK release (x86_64 i arm64-v8a) — tak powstały artefakty w dist\
powershell -File scripts\build-android.ps1 -Triplet x64-android -Task assembleRelease
powershell -File scripts\build-android.ps1 -Triplet arm64-android -Task assembleRelease

# 4) testy jednostkowe (finalna bramka)
powershell -File scripts\agent-check.ps1 -Task testDebugUnitTest
```

Wynik Gradle: `SoftEtherVPN-Android/app/build/outputs/apk/{debug,release}/`.
Wydane artefakty (skopiowane do `dist/`): patrz tabela ABI wyżej.
Toolchain: SDK 36, NDK 30.0.16248370, CMake 4.1.2, AGP 9.5.1, Gradle 9.6.1,
Kotlin 2.4.21, JDK 21.

**ABI (stan faktyczny):** `dist/` zawiera trzy artefakty, każdy sprawdzony
inspekcją ZIP (jedno drzewo `lib/<abi>/` z `libcedar.so`, `libmayaqua.so`,
`libsoftether.so` + `assets/hamcore.se2` 12 163 255 B):

| Artefakt | Rozmiar | ABI | Stan |
|---|---|---|---|
| `dist/softether-vpnclient-1.0-x86_64-debug.apk` | 57 208 925 B | x86_64 | **zbudowany + uruchomiony** na emulatorze API 34 |
| `dist/softether-vpnclient-1.0-x86_64-release.apk` | 45 260 777 B | x86_64 | **zbudowany + uruchomiony** (instalacja, połączenie, tunel, monitoring) |
| `dist/softether-vpnclient-1.0-arm64-v8a-release.apk` | 44 670 965 B | arm64-v8a | **zbudowany, nie uruchomiony** — brak urządzenia arm64 |

`armeabi-v7a` **nie został zbudowany** (triplet `arm-neon-android` jest
skonfigurowany, `app/build.gradle.kts:66-74`).

## 13. Jak zainstalować

```powershell
# release (x86_64) — wariant używany w testach na urządzeniu
adb install -r D:\Deepseekapp\softetherapp\dist\softether-vpnclient-1.0-x86_64-release.apk

# debug (x86_64) — gdy potrzebny run-as / debugger
adb install -r D:\Deepseekapp\softetherapp\dist\softether-vpnclient-1.0-x86_64-debug.apk

# arm64-v8a — na telefon z tym ABI (nie testowany: brak urządzenia)
adb install -r D:\Deepseekapp\softetherapp\dist\softether-vpnclient-1.0-arm64-v8a-release.apk

adb shell am start -n org.softether.android/.MainActivity
```

## 14. Jak utworzyć profil

1. Uruchom aplikację → **Connect** przy dowolnym profilu wymusi zgodę VPN
   (albo najpierw wypełnij formularz).
2. Na ekranie głównym wypełnij: **Server address**, **Port** (domyślnie 5555),
   **Virtual Hub**, **Username**, **Password**. Zapis jest automatyczny po 300 ms.
3. Alternatywnie: **Profiles → Import** i wskaż plik CFG konta (`declare root`)
   z klienta desktop; **Export** zapisuje bieżący profil jako `.vpn`.
4. **Configuration…** → transport (encrypt/compress), weryfikacja certyfikatu
   serwera, proxy (none/HTTP/SOCKS5), IPv4 (DHCP/static + DNS), trasy IPv4/IPv6,
   MAC, per-app routing, certyfikat klienta (PKCS#12), auto-start z profilem
   domyślnym, stan szyfrowania profili, wyłączenie optymalizacji baterii.
5. **Routing** → wybierz tryb i ewentualne trasy/bypassy → **Save routes**.
6. **Monitoring → Add host** → adres (IPv4/IPv6/DNS), metoda (ICMP/TCP/BOTH),
   port dla TCP, interwał/timeout/próby → **Start**.
7. **Diagnostics** → sprawdź stan silnika, interfejsu, DNS i gniazd; **Ping**,
   **TCP probe**, **Resolve** wykonują realne testy.

## 15. Blok dowodowy (skrót; pełny w `TESTING.md` §4)

```text
toolchain  SDK 36 / NDK 30.0.16248370 / CMake 4.1.2 / AGP 9.5.1 / Gradle 9.6.1 /
           Kotlin 2.4.21 / JDK 21 (Android Studio JBR); minSdk 29 targetSdk 35
build      :app:assembleDebug x64-android SUCCESS; APK 57 208 925 B;
           lib/x86_64/{libcedar,libmayaqua,libsoftether}.so; assets/hamcore.se2 12 163 255 B
release    dist/: x86_64-release 45 260 777 B, arm64-v8a-release 44 670 965 B,
           x86_64-debug 57 208 925 B; ZIP: jedno lib/<abi>/ + hamcore.se2 w każdym
           x86_64 release zainstalowany i uruchomiony na API 34 (połączenie + tunel)
tests      :app:testDebugUnitTest exit 0; 60 testów (20/16/11/13), 0 porażek, 0 błędów
device     Android 14 emulator API 34 x86_64 ↔ SoftEther VPN Server 5.02 Build 5192
           TLS, hub DEFAULT, user testuser, SecureNAT
           tun0 192.168.30.10/24, DNS 192.168.30.1, 32 prefiksy v4, "Connected."
           log: interface rebuilt: 192.168.30.10/24 dns=[192.168.30.1]
                routes v4=32 v6=0 auto4=true auto6=true
data       ping 192.168.30.1 OK; ping 8.8.8.8 OK; in-app ICMP "answered in 160 ms"
routing    split via CFG: kernel only "192.168.30.0/24 dev tun0", ping gateway OK;
           UI full tunnel -> 65 routes on tun0; "Applied in the running VPN: 1 of 1
           route(s)", after editing mode "0 of 1"; import created profile p2
monitoring ICMP Up 103 ms loss 0 %; TCP:53 Down "connect failed";
           filtry All 2 / Up 1 / Down 1 / Unknown 0;
           "Auto-started when the VPN connected"; on disconnect
           "vpn lost: probing already paused by the scheduler" + "stop: vpn_lost",
           hosts No VPN, "probe result dropped (tunnel is down)", stats kept
diagnostics core 5.02.5192, CONFIG_OK, Connected., 192.168.30.10/24,
           applied DNS 192.168.30.1, prefiksy + manual/ignored, ICMP socket available
```

## 16. Naprawione błędy (wykryte w pracy)

brak `assets/hamcore.se2` (crash przy starcie) · niezgodne symbole JNI
`nativeSupported`/`nativeLastError` · `WIDGET_TOGGLE` bez uwierzytelnienia ·
profile w jawnym tekście · `ProxyType` nadpisywany na SOCKS5 · ekrany pod paskiem
aplikacji · brak przewijania `RoutingScreen` („Save routes”/„Route checks”
nieosiągalne) · `MonitorEngine.onVpnLost` nie zatrzymywał monitoringu, gdy
scheduler sam zauważył spadek · auto-start raportowany jako „Started by you”
zamiast „Auto-started when the VPN connected”. Wszystkie z dowodem w kodzie
i w `PROJECT_STATUS.md` §5.
