# TESTING — budowa, testy i procedura weryfikacji na urządzeniu

Wszystkie komendy uruchamiane na hoście `D:\Deepseekapp\softetherapp` (Windows,
PowerShell). Skrypty zakładają lokalny toolchain: Android Studio JBR 21, SDK w
`%LOCALAPPDATA%\Android\Sdk`, NDK `30.0.16248370`, vcpkg w `work\vcpkg`.

---

## 1. Toolchain (stan zweryfikowany)

| Element | Wartość | Źródło |
|---|---|---|
| Android SDK | 36 (`compileSdk 36`) | `SoftEtherVPN-Android/app/build.gradle.kts:56` |
| NDK | `30.0.16248370` | `app/build.gradle.kts:57`; `scripts/build-android.ps1:14` |
| CMake | 4.1.2 (pakiet SDK) | `app/build.gradle.kts:159` |
| AGP / Gradle / Kotlin | 9.5.1 / 9.6.1 / 2.4.21 | `SoftEtherVPN-Android/build.gradle.kts:2-3`, `gradle/wrapper/gradle-wrapper.properties:3` |
| JDK | 21 (Android Studio JBR) | `scripts/build-android.ps1:11` |
| minSdk / targetSdk | 29 / 35 | `app/build.gradle.kts:61-62` |
| applicationId / version | `org.softether.android`, `1.0-android-preview`, versionCode 59 | `app/build.gradle.kts:60-64` |
| Zależności natywne | `libsodium`, `openssl`, `zlib` (vcpkg manifest) | `vcpkg.json`; `CMakeLists.txt:56-59` |

---

## 2. Budowa APK

```powershell
# x86_64 (emulator) — triplet x64-android
powershell -File scripts\build-android.ps1 -Triplet x64-android

# arm64-v8a (telefon) — triplet arm64-android
powershell -File scripts\build-android.ps1 -Triplet arm64-android

# ogólnie: dowolny task Gradle + własne argumenty
powershell -File scripts\build-android.ps1 -Triplet x64-android -Task assembleDebug -ExtraArgs @('--stacktrace')
```

`build-android.ps1` ustawia `JAVA_HOME`, `ANDROID_HOME`/`ANDROID_SDK_ROOT`,
`ANDROID_NDK_HOME`, `VCPKG_ROOT` i przekazuje `-Pvcpkg.root` oraz
`-Pvcpkg.triplet` do `gradlew.bat`. Mapowanie triplet → ABI:
`arm64-android`→`arm64-v8a`, `x64-android`→`x86_64`,
`arm-neon-android`→`armeabi-v7a` (`app/build.gradle.kts:66-74`).

Artefakt Gradle: `SoftEtherVPN-Android/app/build/outputs/apk/{debug,release}/`.
Wydane APK są kopiowane do `D:\Deepseekapp\softetherapp\dist\`:

| Plik w `dist/` | Rozmiar | ABI | Stan |
|---|---|---|---|
| `softether-vpnclient-1.0-x86_64-debug.apk` | 57 208 925 B | x86_64 | zbudowany + testowany na urządzeniu |
| `softether-vpnclient-1.0-x86_64-release.apk` | 45 260 777 B | x86_64 | zbudowany + testowany na urządzeniu |
| `softether-vpnclient-1.0-arm64-v8a-release.apk` | 44 670 965 B | arm64-v8a | zbudowany, **nie uruchomiony** (brak urządzenia arm64) |

Każdy APK sprawdzony inspekcją ZIP: dokładnie jedno drzewo `lib/<abi>/`
z `libcedar.so`, `libmayaqua.so`, `libsoftether.so` oraz `assets/hamcore.se2`
(12 163 255 B). `armeabi-v7a` nie został zbudowany.

### 2.1 `hamcore.se2` (wymagany zasób)

APK musi zawierać `assets/hamcore.se2`; bez niego aplikacja wywala się przy
starcie (`KT/VpnEngine.kt:895-904`, `KT/SeNative.kt:75-84`). Upstreamowy build
Android **nie generuje** tego pliku (binarka `hamcorebuilder` zbudowana pod
Androida nie uruchomi się na hoście budującym), więc archiwum powstaje
skryptem hosta:

```powershell
powershell -File scripts\gen-hamcore.ps1
# wynik: SoftEtherVPN-Android/app/src/main/assets/hamcore.se2 (~11.6 MB)
```

Skrypt kompiluje `src/libhamcore` + `src/hamcorebuilder` cl.exe (MSVC), linkuje
z `zlib:x64-windows` z vcpkg i woła `hamcorebuilder.exe hamcore.se2
<repo>\src\bin\hamcore` (`scripts/gen-hamcore.ps1:1-76`).

### 2.2 Testy jednostkowe i bramka kompilacji

```powershell
# testy jednostkowe (JVM) — 60 testów
powershell -File scripts\agent-check.ps1 -Task testDebugUnitTest

# sama kompilacja Kotlina
powershell -File scripts\agent-check.ps1

# APK przez tę samą, serializowaną ścieżkę
powershell -File scripts\agent-check.ps1 -Task assembleDebug

# wariant release (tak powstały artefakty w dist\)
powershell -File scripts\build-android.ps1 -Triplet x64-android -Task assembleRelease
powershell -File scripts\build-android.ps1 -Triplet arm64-android -Task assembleRelease
```

`agent-check.ps1` bierze lock `work\gradle.lock` (jeden Gradle na projekt
równolegle), ustawia env jak `build-android.ps1`, loguje do
`work\check-<HHmmss>-<PID>.log` i zwraca kod wyjścia Gradle.

Testy: `SoftEtherVPN-Android/app/src/test/java/org/softether/android/`

| Plik | Liczba `@Test` | Co pokrywa |
|---|---|---|
| `RouteRulesTest.kt` | 20 | walidacja/normalizacja CIDR (v4+v6), `parseList`, tryby tras, `netSubtract`, konflikty, `RouteApplied` |
| `SeConfigAuthTest.kt` | 16 | `applyAuth` (0/1/2/3), `applyProxy`, zachowanie nieznanych kluczy/trójki |
| `MonitorEngineTest.kt` | 11 | histereza, `NO_VPN`, statystyki, kolejność probe, scan CIDR |
| `DnsProbeTest.kt` | 13 | `DnsWire`: budowa zapytania, parsowanie odpowiedzi/RCODE/TC, nazwy |

Konfiguracja: JUnit 4.13.2 + `kotlinx-coroutines-test` (`app/build.gradle.kts:185-186`).

---

## 3. Serwer testowy SoftEther (do testu end-to-end)

```powershell
powershell -File scripts\build-server.ps1
# buduje vpnserver.exe + vpncmd.exe w work\server-build (MSVC + vcpkg x64-windows)
```

Skrypt konfiguruje CMake z `-DBUILD_NUMBER=5192` i `-D__SSE2__` (obejście
`3rdparty/BLAKE2/sse`, `scripts/build-server.ps1:40-45`), więc serwer ma tę samą
linię protokołu co klient.

Konfiguracja użyta do testu (`vpncmd`; składnię opcjonalnych flag potwierdź
`vpncmd /HELP` dla tej wersji):

```text
vpncmd /SERVER localhost /CMD ServerStatusGet          # kontrola, że serwer żyje
vpncmd /SERVER localhost /CMD HubCreate DEFAULT
vpncmd /SERVER localhost /HUB:DEFAULT /CMD UserCreate testuser /GROUP:none /REALNAME:none /NOTE:none
vpncmd /SERVER localhost /HUB:DEFAULT /CMD UserPasswordSet testuser /PASSWORD:<hasło>
vpncmd /SERVER localhost /HUB:DEFAULT /CMD SecureNatEnable
```

Stan serwera w wykonanym teście: SoftEther VPN Server **5.02 Build 5192**,
hub `DEFAULT`, użytkownik `testuser`, SecureNAT włączony (przydziela
`192.168.30.0/24`). W profilu klienta: host = adres hosta serwera, port `5555`,
`UseEncrypt=true` (TLS).

---

## 4. Wykonany log testów (dowód)

```text
[build]  :app:assembleDebug (x64-android)                       SUCCESS
         APK: app/build/outputs/apk/debug/app-debug.apk (57 208 925 B)
         zawartość: lib/x86_64/libcedar.so, lib/x86_64/libmayaqua.so,
                    lib/x86_64/libsoftether.so, assets/hamcore.se2 (12 163 255 B)
         (ten APK jest x86_64-only; arm64-v8a jest osobnym artefaktem w dist/,
          patrz [release])

[tests]  :app:testDebugUnitTest                                 SUCCESS
         60 testów, 0 porażek:
           RouteRulesTest     20
           SeConfigAuthTest   16
           MonitorEngineTest  11
           DnsProbeTest       13

[device] Android 14 emulator (API 34, x86_64)
         połączenie do SoftEther VPN Server 5.02 Build 5192 (hub DEFAULT,
         user testuser, SecureNAT), transport TLS:
           tun0 = 192.168.30.10/24      (lease z SecureNAT)
           DNS huba = 192.168.30.1
           trasy IPv4 = 32 prefiksy, IPv6 = 0
           status = "Connected."
           log silnika: "interface rebuilt: 192.168.30.10/24 dns=[192.168.30.1]
                         routes v4=32 v6=0 auto4=true auto6=true"

[data]   ping 192.168.30.1 (brama SecureNAT, osiągalna tylko przez tunel)  OK
         ping 8.8.8.8                                                     OK
         natywny probe ICMP w aplikacji do 192.168.30.1: "answered in 160 ms"
           (aplikacja jest w tunelu; wcześniej upstream wykluczał cały pakiet
            aplikacji z interfejsu VPN, przez co probe omijał tunel — teraz
            wykluczany jest per-adres tylko endpoint transportu)

[monitor] tunel w górze, 2 hosty:
           ICMP host:  Up, last 103 ms, loss 0 %
           TCP:53 host: Down, "connect failed"   (realny wynik, nie atrapa)
           filtry: All 2 / Up 1 / Down 1 / Unknown 0

[diag]   ekran diagnostyczny czyta realny stan:
           core 5.02.5192, handle CONFIG_OK, "Connected.",
           assigned 192.168.30.10/24, applied DNS 192.168.30.1,
           lista prefiksów routowanych, listy manual/ignored,
           gniazdo ICMP: available

[release] :app:assembleRelease (x86_64 i arm64-v8a)                SUCCESS
          dist/softether-vpnclient-1.0-x86_64-release.apk        45 260 777 B
          dist/softether-vpnclient-1.0-arm64-v8a-release.apk     44 670 965 B
          dist/softether-vpnclient-1.0-x86_64-debug.apk          57 208 925 B
          ZIP: jedno drzewo lib/<abi>/ (libcedar, libmayaqua, libsoftether)
               + assets/hamcore.se2 12 163 255 B w każdym
          x86_64 release zainstalowany na API 34: start, połączenie do serwera,
          tun0 = 192.168.30.10/24, ping przez tunel OK, monitoring wystartował
          arm64-v8a: NIE uruchomiony (brak urządzenia arm64)
          armeabi-v7a: nie zbudowany

[routing] eksport CFG z aplikacji → poprawny plik "declare root" /
          AccountDatabase/Account0 z ClientOption, ClientAuth (AuthType 1 +
          HashedPassword), AndroidOptions
          kopia z RoutesMode4=manual + ManualRoutes4=192.168.30.0/24 →
          import przez aplikację → profil p2 (profiles.xml: p1, p2)
          jądro: TYLKO "192.168.30.0/24 dev tun0" (bez trasy domyślnej)
          ping 192.168.30.1 przez tunel                                      OK
          routing UI: "Applied in the running VPN: 1 of 1 route(s)"
          po zmianie trybu (bez reconnectu): "0 of 1"
          UI "Full tunnel" + Save routes + reconnect → 65 tras na tun0,
          ruch przez tunel                                                    OK

[monitor-lifecycle] po połączeniu ekran: "Auto-started when the VPN connected"
          po rozłączeniu log: "vpn lost: probing already paused by the scheduler"
                              "stop: vpn_lost"
          hosty: No VPN; wynik proby w locie odrzucony:
          "probe result dropped (tunnel is down)"; statystyki zachowane

[final-gate] :app:testDebugUnitTest                                exit 0
          60 testów, 0 porażek, 0 błędów
            RouteRulesTest 20 · SeConfigAuthTest 16 · MonitorEngineTest 11 ·
            DnsProbeTest 13
```

**Błędy znalezione dopiero na urządzeniu i naprawione** (nie były widoczne
z analizy kodu):

| Objaw | Przyczyna | Poprawka |
|---|---|---|
| „Save routes” i „Route checks” nieosiągalne na ekranie tras | korzeń `RoutingScreen` bez przewijania w pionie | `fillMaxSize()` + `verticalScroll` (`KT/RoutingScreen.kt:85-86`) |
| Monitoring nie zatrzymywał się po zerwaniu tunelu | `onVpnLost` kończyło się wcześnie, gdy scheduler sam zauważył spadek | decyzja o stopie niezależna od tego, kto zauważył spadek (`KT/MonitorEngine.kt:199-210`) |
| Auto-start raportowany jako „Started by you” | brak powodu odróżniającego start automatyczny | powód `auto_vpn` (`KT/MonitorEngine.kt:180-183`, `KT/MonitoringScreen.kt:778-786`) |

Czego ten log **nie** obejmuje: patrz `PROJECT_STATUS.md` §3 (m.in. certyfikaty
klienta przeciw serwerowi, powiadomienia, always-on, boot auto-connect, arm64 na
sprzęcie, IPv6 w danych, RADIUS/NT-domain/AD, stabilność wielogodzinna,
bateria/CPU, SMB/RDP, skan podsieci, edytor hosta i wykres, eksport logu).

---

## 5. Procedura testu na urządzeniu (adb)

Wymagania: emulator lub telefon z API ≥ 29, APK z ABI zgodnym z urządzeniem
(`x86_64` dla emulatora x86, `arm64-v8a` dla telefonu).

```powershell
# 0. urządzenie widoczne?
adb devices

# 1. instalacja (nadpisanie istniejącej wersji) — artefakty wydane są w dist\
adb install -r D:\Deepseekapp\softetherapp\dist\softether-vpnclient-1.0-x86_64-release.apk
#    debug (run-as/debugger): dist\…-x86_64-debug.apk
#    telefon arm64:           dist\…-arm64-v8a-release.apk

# 2. start aplikacji
adb shell am start -n org.softether.android/.MainActivity

# 3. logi aplikacji (tag SETH = LogRing + Log.i; filtr po PID)
adb logcat -c
adb shell pidof org.softether.android
adb logcat --pid=<PID> -s SETH:V

# 4. w aplikacji: wpisz host/port/hub/użytkownika/hasło → Connect → zgoda VPN
adb shell dumpsys activity services org.softether.android | Select-String -Pattern 'VpnEngine'

# 5. interfejs i trasy (dowód, że tun0 ma adres huba i prefiksy)
adb shell ip addr show tun0
adb shell ip route show table tun0

# 6. ruch przez tunel: brama SecureNAT i adres publiczny
adb shell ping -c 3 192.168.30.1
adb shell ping -c 3 8.8.8.8

# 7. DNS zainstalowany przez tunel
adb shell dumpsys connectivity | Select-String -Pattern 'DnsAddresses' -Context 0,2

# 8. monitoring: dodaj 2 hosty (jeden ICMP, jeden TCP:53), Start,
#    sprawdź statusy i filtry; lista hostów jest w prefs (JSON):
adb shell run-as org.softether.android cat shared_prefs/monitor.xml

# 9. diagnostyka: otwórz ekran, sprawdź sekcje Engine/Interface/DNS/
#    Reachability (ICMP socket: available) i wykonaj ping + TCP probe

# 10. zrzut ekranu (w PowerShell nie używać samego ">" — psuje binarny PNG)
cmd /c "adb exec-out screencap -p > screen.png"

# 11. rozłączenie i brak wycieku: po Disconnect tun0 musi zniknąć
adb shell ip addr show tun0
adb shell dumpsys activity services org.softether.android
#    a monitoring musi się zatrzymać i przejść w NO_VPN (log SETH):
#    "vpn lost: probing already paused by the scheduler" / "stop: vpn_lost"

# 12. routing split: Profiles → Export (zapisz plik), zmień w kopii
#     AndroidOptions: RoutesMode4=manual, ManualRoutes4=192.168.30.0/24,
#     Profiles → Import → połącz się; w jądrze ma być TYLKO ta trasa:
adb shell ip route show table tun0

# 13. routing full: Routing → "Full tunnel" → Save routes → rozłącz/podłącz;
#     liczba tras na tun0 rośnie (default dzielony wokół bypassów):
adb shell ip route show table tun0 | Measure-Object -Line

# 14. znacznik „zastosowane”: na ekranie tras ma być
#     "Applied in the running VPN: N of M route(s)"; po zmianie trybu bez
#     reconnectu — "0 of M"
```

Kontrola błędów: w logu nie może być `FATAL EXCEPTION`, `ANR`, a `SETH` nie
może zawierać haseł ani materiału kluczy (`LogRing` tego pilnuje,
`KT/LogRing.kt:8-11`).

---

## 6. Bramki, których w tym drzewie **nie ma**

| Bramka | Stan |
|---|---|
| `lintDebug` / detekt | brak — CI buduje tylko APK (`.github/workflows/android.yml:98`) |
| Testy instrumentacyjne (`androidTest`) | brak katalogu |
| E2E w CI | brak emulatora w workflow |
| Testy natywne (`se_ping.c`, JNI) | brak; weryfikacja wyłącznie na urządzeniu |

Dlatego każda zmiana w `CPP/` albo w `CEDAR/VLanAndroid.c` wymaga ręcznego testu
na urządzeniu według §5.
