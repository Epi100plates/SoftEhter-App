# ROADMAP — etapy realizacji i świadome wyłączenia z zakresu

Dokument opisuje **etapy faktycznie wykonane** w tym drzewie oraz to, co
świadomie pominięto. Kolejność etapów odpowiada kolejności pracy; „dowód” wskazuje
na `PROJECT_STATUS.md` i `TESTING.md`, gdzie są komendy i wyniki.

---

## 1. Etapy zakończone

| # | Etap | Co powstało | Dowód |
|---|---|---|---|
| 1 | **Audyt stanu zastanego** | `AUDIT.md` (analiza 13 plików Kotlin, JNI, CFG, VLanAndroid) i `FEATURE_MATRIX.md` — bez budowania, statusy wyłącznie z kodu | §1–§9 `AUDIT.md` (sprzed rozszerzenia); sekcja „Aktualizacja po rozszerzeniu” u góry |
| 2 | **Build bazowy** | `scripts/build-android.ps1`, `scripts/agent-check.ps1` (serializacja Gradle przez `work\gradle.lock`), `scripts/gen-hamcore.ps1`; `:app:assembleDebug` dla `x64-android` przechodzi, APK zawiera `lib/x86_64/{libcedar,libmayaqua,libsoftether}.so` + `assets/hamcore.se2`; później także `assembleRelease` dla x86_64 i arm64-v8a → trzy artefakty w `dist/` | `TESTING.md` §1–§3 |
| 3 | **Naprawa blokad silnika** | brakujący `hamcore.se2` (crash przy starcie) → generator hosta; niezgodność symboli JNI `nativeSupported`/`nativeLastError` (`NativePing`); `ProxyType` nadpisywany na SOCKS5 przy każdym zapisie → zachowanie typu; ekrany rysowane pod paskiem aplikacji → `Scaffold` padding | `AUDIT.md` §Aktualizacja, `FINAL_REPORT.md` §4 |
| 4 | **Routing** | `RouteModel.kt` (5 trybów, walidacja CIDR, konflikty, mapowanie na pola CFG), `NetRoutes.kt` (matematyka prefiksów, `netSubtract`), `RoutingScreen.kt`, `AppliedRoutes.kt` + snapshot w `VpnEngine` | `ROUTING.md`, 20 testów `RouteRulesTest` |
| 5 | **Monitoring hostów** | `MonitorModels.kt`, `MonitorStore.kt`, `MonitorProber.kt`, `MonitorEngine.kt` (+`MonitorCore`), `MonitorNotifications.kt`, `MonitoringScreen.kt`, `HostEditorDialog.kt`, `HostDetailScreen.kt`, `MonitorSparkline.kt`, `se_ping.c` + `NativePing.kt` | `MONITORING.md`, 11 testów `MonitorEngineTest` |
| 6 | **Diagnostyka** | `DiagnosticsScreen.kt` (7 sekcji z realnych źródeł), `LogRing.kt`, `DnsProbe.kt` (+`DnsWire`), sekcja Reachability na `NativePing` | `TESTING.md` §6 (zrzut stanu z urządzenia) |
| 7 | **Bezpieczeństwo** | `SecureStore.kt` (AES-256-GCM + AndroidKeyStore, migracja), `ProfileStore` na `SecureStore`, `data_extraction_rules.xml`, `allowBackup=false`, token per widget w `VpnWidgetProvider`, `ClientCertStore.kt` + `PemCodec.kt` + `CertificateSection.kt` | `CONFIGURATION.md` §6, `AUDIT.md` §8 |
| 8 | **Auto-start i stan** | `StartupStore.kt` (profil domyślny, przełącznik boot), `BootReceiver.kt` (`BOOT_COMPLETED`/`MY_PACKAGE_REPLACED`), `RECEIVE_BOOT_COMPLETED` w manifeście | `ANDROID_LIMITATIONS.md` §4, `TODO.md` poz. 4 |
| 9 | **Wydanie / dokumentacja** | trzy APK w `dist/` (x86_64 debug/release, arm64-v8a release) + cały zestaw `docs/`, instrukcje build/instalacja/konfiguracja/trasy/monitoring/diagnostyka | `FINAL_REPORT.md` §12–§13, `TESTING.md` §2 |

Etapy 1–2 nie zmieniają zachowania aplikacji; 3–8 zmieniają kod aplikacji
(pliki w `FINAL_REPORT.md` §5–§6); 9 to dokumentacja.

Poprawki znalezione dopiero w testach na urządzeniu (przewijanie `RoutingScreen`,
auto-stop monitoringu po zerwaniu tunelu, powód `auto_vpn` dla auto-startu)
wykonano po etapach 4–6; lista w `TESTING.md` §4 i `PROJECT_STATUS.md` §5.

---

## 2. Świadomie poza zakresem

| Obszar | Dlaczego nie | Co byłoby potrzebne |
|---|---|---|
| **Funkcje serwera** (huby, użytkownicy, polityki, SecureNAT/NAT, listener'y, certyfikaty serwera, backup konfiguracji) | klient nie administruje serwerem; to zadanie `vpncmd`/`vpnserver` (upstream, w tym drzewie budowane przez `scripts/build-server.ps1` wyłącznie na potrzeby testów) | osobny produkt / integracja z `vpncmd` przez `Server` API |
| **Konfiguracja Local Bridge** | mostek L2 działa po stronie serwera i wymaga adaptera TAP na hoście serwera; aplikacja na Androidzie nie ma TAP-a | nic w kliencie — tylko dokumentacja po stronie serwera |
| **Always-on VPN / lock-down UI** | to funkcja systemu (Ustawienia → VPN → ikona „always-on”), nie aplikacji; aplikacja nie może jej włączyć za użytkownika | `VpnService` musi jedynie poprawnie działać pod always-on; weryfikacja na urządzeniu — `TODO.md` poz. 1 |
| **UDP acceleration** | wymaga `ClientOption.PortUDP != 0` (`CEDAR/Protocol.c:4458`), a aplikacja nigdy nie ustawia tej opcji; brak pomiaru zysku na LTE | pole w profilu + pomiar — `TODO.md` poz. 8 |
| **VPN over ICMP / DNS (jako transport)** | w tym drzewie istnieje **tylko listener serwera** (`CEDAR/Server.c:1345,6266-6269,6899-6903`); w `Client.c`/`Session.c`/`Protocol.c` nie ma ścieżki klienta | implementacja klienta w rdzeniu — poza zakresem klienta Android |
| **Push/pull konfiguracji z chmury, multi-tenant** | brak takiego wymagania w briefie; profile są lokalne | backend + API |
| **i18n UI** | cały interfejs jest po angielsku (teksty w kodzie Compose); brak `values-*` poza `values/strings.xml` (tylko nazwa aplikacji, kafelek, widget) | wydzielenie stringów + tłumaczenia |
| **Testy instrumentacyjne / E2E w CI** | brak `androidTest`; CI (`.github/workflows/android.yml:98`) uruchamia tylko `assembleDebug`/`assembleRelease` | emulator w CI — `TODO.md` poz. 11 |
| **Podpisywanie release kluczem projektu** | `isMinifyEnabled = false` (`app/build.gradle.kts:147`), brak R8/keep-rules dla JNI; podpis release tylko gdy podane `signing.*` (`:108-132`) | konfiguracja klucza + reguły R8 |

---

## 3. Kolejność dalszej pracy (skrót)

1. Weryfikacja na urządzeniu arm64 + always-on/lock-down (`TODO.md` poz. 1–3).
2. Powiadomienia monitoringu i boot auto-connect na realnym sprzęcie (poz. 5–6).
3. IPv6 monitoring i certyfikaty klienta przeciw serwerowi (poz. 4, 7).
4. Wydajność: UDP acceleration, pomiary baterii (poz. 8).
5. Higiena: split-DNS, armeabi-v7a, re-apply tras na żywo (poz. 9–12).

Pełna lista z uzasadnieniami i proponowanym podejściem: `TODO.md`.
