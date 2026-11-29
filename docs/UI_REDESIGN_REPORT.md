# Raport z przeprojektowania UI — SoftEther VPN Android

Data: **2026-11-29**. Zakres: warstwa prezentacji i nawigacji. Silnik SoftEther,
JNI, `VpnService`, magazyny profili/hostów, routing, DNS, logi i widget pozostały
nienaruszone funkcjonalnie.

Wersja aplikacji: `1.0-android-preview`, `versionCode 59`, `minSdk 29`,
`targetSdk 35`. Artefakty w `dist/`:

| Plik | Rozmiar | Status |
|---|---|---|
| `softether-vpnclient-ui-redesign-arm64-v8a-release.apk` | 44 912 630 B | **dla telefonów (arm64-v8a)**; zainstalowany i uruchomiony na emulatorze przez tłumaczenie ARM, połączenie i ping przez tunel OK |
| `softether-vpnclient-ui-redesign-debug-x86_64.apk` | 58 296 332 B | emulator x86_64; zainstalowany i przetestowany |
| `softether-vpnclient-ui-redesign-release-x86_64.apk` | 45 502 442 B | emulator/Chromebook x86_64; zbudowany |
| SHA-256 arm64 release | `6D00472CA44D9AEBFC5B07698C5B0336DA8F71538DC3A7BB568CCCE486EF55E6` | |
| SHA-256 debug x86_64 | `DC43CD78B15E0F246E2C18916B3C954CD2AFD99571357E20C9A18D7005ADA048` | |
| SHA-256 release x86_64 | `29D3E5CD22CDDEE2260A0D147C3938E217A6704F3FA5948E8338299B63EEDFC3` | |

Dokumentacja projektowa:

- `docs/UI_AUDIT.md` — audyt stanu zastanego z dowodami ze zrzutów.
- `docs/UI_INFORMATION_ARCHITECTURE.md` — mapa nawigacji, ekrany, właściciele stanu.
- `docs/UI_DESIGN_SYSTEM.md` — paleta, typografia, siatka, komponenty, dostępność.
- Zrzuty: `docs/screenshots/before/` i `docs/screenshots/after/`.

---

## 1. Co zostało zbudowane

### Nawigacja

Cztery sekcje w dolnej nawigacji: **Connection, Monitoring, Routing, Profiles**.
Diagnostyka i Ustawienia są akcjami paska na ekranie połączenia; ustawienia
monitoringu i edytor hosta są ekranami drugiego poziomu; routing jest dostępny
z edytora profilu. Głębokość nawigacji: maksymalnie 3 poziomy.

- Stan kart zachowany przez `SaveableStateHolder` (scroll, filtry).
- Back na karcie wraca do Connection; z drugiego poziomu — do poprzedniego ekranu.
- Wyjście z niezapisanego edytora profilu, edytora hosta i szkicu tras wymaga
  potwierdzenia. Zmiana karty z niezapisanym routingiem również.
- Nie ma „More” ani menu z kilkunastoma pozycjami.

### System projektowy

`ui/theme/Theme.kt`: role semantyczne jasne i ciemne, typografia (Roboto +
monospace dla danych technicznych z `tnum`), siatka 4 dp, promienie 4/6/8/12 dp,
wysokości kontrolek. `ui/components/`: `AppTopBar`, `AppButton`, `AppTextField`,
`SectionHeader`, `InfoRow`, `Metric`, `StatusDot/StatusLine`, `ChoiceRow`,
`SegmentedFilter`, `SettingSwitchRow`, `EmptyState`, `NoticeBanner`, `AppDialog`,
`AppMenu`, `ActionBar`, `BottomNav`, własne ikony wektorowe (`ic_ui_*`).

Paleta: neutralne powierzchnie, jeden akcent (harbor blue `#125B84` / `#7CC0E4`),
kolory statusów tylko z etykietą tekstową. Brak gradientów, glassmorphism,
cieni pod komponentami i dekoracyjnych ikon.

### Ekrany

| Ekran | Najważniejsze elementy |
|---|---|
| Connection | profil + wybór, stan 28 sp z kropką statusu, jedna akcja (Connect/Cancel/Disconnect), parametry tunelu, realne liczniki transferu (`tun0` albo liczniki UID na API < 31), wejście w diagnostykę |
| Monitoring | status VPN i monitoringu, podsumowanie up/down/unknown, Start/Stop, Check all, filtry z licznikami, pogrupowana lista, menu wiersza, pełne stany puste/błędu |
| Host detail | status, Check now, metryki last/avg/min/max/loss/checks, wykres historii z uczciwym opisem źródła próbek, konfiguracja, zdarzenia |
| Host editor | pełnoekranowy formularz: nazwa + adresy + metoda, zaawansowane (interwał, timeout, próby, grupa, opis, powiadomienia), walidacja przy polu, sticky Save |
| Routing | tryb jako 5 kompaktowych opcji z opisem wybranego, status „zastosowano” z `AppliedRoutes`, trasy IPv4/IPv6 z dodawaniem/edycją/usuwaniem/przełączaniem, automatyczne trasy, konflikty, sticky Save/Discard z ochroną niezapisanych zmian |
| Profiles | lista z serwerem/hubem, znaczniki Active/Connected/Boot, menu: edycja, duplikat, eksport, domyślny, kolejność, usuwanie z potwierdzeniem, import i dodawanie w pasku |
| Profile editor | sekcje Connection/Authentication/Network/Routing/Advanced/Raw, certyfikat PKCS#12, proxy, szyfrowanie/kompresja, weryfikacja certu, MAC, per-app, jawny zapis i dialog porzucenia |
| Diagnostics | stan sesji, silnik, interfejs (adresy, DNS, trasy zwiń/rozwiń), narzędzia DNS (system/profil/hub), ICMP/TCP, logi z filtrem poziomu, wyszukiwaniem, kopiowaniem, eksportem i potwierdzeniem czyszczenia |
| Settings | auto-reconnect (podłączony do silnika), boot + profil domyślny, bateria, monitoring, bezpieczeństwo magazynu, diagnostyka, About |

---

## 2. Zachowanie funkcjonalności

Zachowane bez zmian w logice: połączenie i rozłączenie, profile i hasła,
certyfikaty, import/eksport CFG, `AuthType` 0/1/2/3, `ProxyType`, IPv4/IPv6
(DHCP/static), DNS, trasy i bypassy, tryby routingu, ICMP/TCP, histereza
monitoringu, eventy, powiadomienia, `LogRing`, `SecureStore`, boot, widget i kafel.

Dodane/zmienione po stronie danych:

- `SeNative.connectedAtMs` — czas startu sesji dla licznika „Connected for”.
- `TrafficMeter` — liczniki `TrafficStats` (API 31+ per interfejs, niżej UID).
- `VpnEngine`: `ACTION_STOP` czyści stary błąd; reconnect respektuje
  `StartupStore.autoReconnect`; sesja publikuje `connectedAtMs` i zaczyna/kończy
  licznik transferu.
- Edytor profilu zapisuje przez istniejące `ProfileStore`/`SecureStore` i
  `SeConfig.toCfg()`; format CFG, identyfikatory profili i dane użytkownika się nie
  zmieniają. Brak migracji schematu.

Usunięte martwe UI: stary `MonitoringScreen`, `RoutingScreen`, `DiagnosticsScreen`,
`Settings.kt`, `HostDetailScreen`, `HostEditorDialog`, `Dialogs`, `CertificateSection`
(package `org.softether.android`) oraz nieużywane ikony. Nowe ekrany są w
`ui/screens/`.

---

## 3. Dowody

### Bramki projektu

| Komenda | Wynik |
|---|---|
| `.\gradlew.bat :app:assembleDebug` | **BUILD SUCCESSFUL** |
| `.\gradlew.bat :app:testDebugUnitTest` | **160 testów, 0 porażek** (16 klas; nowe `VpnPhaseTest` 8 i `FormatTest` 9) |
| `.\gradlew.bat :app:lintDebug` | **BUILD SUCCESSFUL**, 0 błędów; 52 ostrzeżenia i 10 podpowiedzi, głównie istniejące wcześniej (`UseKtx` 27, `GradleDependency` 5, `StaticFieldLeak` 2 w `MonitorEngine`) |
| `.\gradlew.bat :app:assembleRelease` | **BUILD SUCCESSFUL** |

### Urządzenie

Emulator Pixel 9 Pro, Android 16/API 37, x86_64, debug APK, serwer SoftEther VPN
5.02.5192 na hoście (`10.0.2.2:443`, hub `DEFAULT`, `testuser`).

| Scenariusz | Dowód |
|---|---|
| Połączenie TLS | ekran „Connected”, `tun0 = 192.168.30.10/24`, DNS `192.168.30.1` (`63`/`61`) |
| Transfer | liczniki `16.6 kB` / `11.4 kB`, prędkości `B/s`, podpis źródła `tun0` (`70`) |
| Ruch przez tunel | `ping 192.168.30.1` → 287 ms |
| Monitoring ICMP | host `Gateway` UP, 45–279 ms, 0 % strat, 36 ok / 0 fail (`63`, `72`) |
| Dodanie trasy | `10.0.0.0/24` w edytorze, zapis, status „Applied 1 of 1 manual routes”, `ip route` pokazuje `10.0.0.0/24 dev tun0` (`73`) |
| Zapis ≠ zastosowanie | po zapisie bez reconnectu wiersz „Not applied — reconnect”; po reconnectcie „Applied” (`33` → `34`/`73`) |
| DNS przez tunel | `example.com` → A `104.20.23.154`, AAAA `2606:4700:10::6814:179a` w 310 ms (`46`) |
| CRUD profili | duplikat `3: Lab copy`, usunięcie z potwierdzeniem, powrót do 2 profili (`42`–`45`) |
| Ochrona formularzy | „Discard changes?” dla profilu (`48`) i tras (`59`) |
| Ustawienia monitoringu | zapis interwału 60 s i odczyt po ponownym otwarciu |
| Per-app / certyfikat / raw CFG | picker ładuje aplikacje (`56`), sekcja certyfikatu (`57`), edytor CFG z realną treścią konta (`58`) |
| Motyw ciemny | wszystkie główne ekrany (`70`–`76`) |
| Telefon arm64 | wydanie `arm64-v8a` zainstalowane na emulatorze (tłumaczenie ARM), aplikacja wstała, połączyła się (`tun0 = 192.168.30.10/24`), ping przez tunel 242 ms |
| Tablet 800×1280 dp | treść wyśrodkowana do 720 dp, bez rozciągnięcia (`37`) |
| Skala tekstu 130 % | brak ucięć w nagłówku, formularzach i nawigacji (`55`) |

### Zrzuty

- Przed: `before/01-home.png` … `before/08-add-host.png`.
- Po (jasny): `after/60-final-connection-disconnected.png`,
  `61-final-connection-connected.png`, `62-final-monitoring.png`,
  `63-final-host-detail.png`, `64-final-routing.png`, `65-final-profiles.png`,
  `66-final-profile-editor.png`, `67-final-diagnostics.png`,
  `68-final-diagnostics-tools.png`, `69-final-settings.png`.
- Po (ciemny): `70`–`76`.
- Stany i dialogi: `31`–`33` (routing), `39` (picker), `40` (menu hosta),
  `42`–`45` (profile), `46` (DNS), `47` (profil domyślny), `48` (discard),
  `49` (ustawienia monitoringu), `50`–`51` (host editor), `56` (per-app),
  `57` (certyfikat), `58` (raw), `59` (guard tras).

---

## 4. Czego nie sprawdzono

| Obszar | Stan |
|---|---|
| `armeabi-v7a` (stare 32-bitowe telefony) | nie zbudowano; dostępne wydania obejmują arm64-v8a i x86_64 |
| Release APK na fizycznym telefonie | arm64 zainstalowany i uruchomiony na emulatorze przez tłumaczenie ARM; brak testu na fizycznym urządzeniu |
| Import certyfikatu PKCS#12 / logowanie certyfikatem | UI i kod zachowane, ale scenariusza nie powtórzono na urządzeniu w tej sesji |
| Auto-reconnect = OFF po zerwaniu sesji | przełącznik podłączony do `VpnEngine`; zerwanie serwera nie było symulowane |
| Powiadomienia monitoringu na Android 13+ | brak wniosku o `POST_NOTIFICATIONS` (stan zastany); nie testowano |
| Widget i kafel QS | poza zakresem wizualnym; nie retestowane |
| i18n | UI po angielsku, teksty nadal w kodzie (stan zastany); brak nowych tłumaczeń |
| TalkBack | `contentDescription` dodane do akcji ikonowych; pełny przebieg z czytnikiem nie wykonany |
| Lint | 0 błędów, ale 52 ostrzeżenia (m.in. `UseKtx`, wersje zależności, `StaticFieldLeak` w istniejącym `MonitorEngine`) |
