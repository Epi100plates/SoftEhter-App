# RAPORT Z TESTÓW WYKONAWCZYCH — klient SoftEther VPN dla Androida

Data: 2026-11-27/28. Autor: sesja weryfikacyjna (testy na urządzeniu, nie tylko
kompilacja). Wszystkie wyniki poniżej pochodzą z **uruchomionej aplikacji** na
emulatorze z realnym serwerem SoftEther; miejsca, których nie udało się
wykonać, są jawnie oznaczone wraz z przyczyną.

## 1. Środowisko

| Element | Wartość |
|---|---|
| Urządzenie | emulator `MotoE15_API34` — Android 14 (API 34), x86_64, 720×1600 |
| Aplikacja | `org.softether.android` 1.0-android-preview, **wariant release** (nie-debugowalny) |
| Silnik | Cedar/Mayaqua 5.02 Build 5192 (`libcedar.so`, `libmayaqua.so`, `libsoftether.so`) |
| Serwer | SoftEther VPN Server 5.02 Build 5192 z tego samego drzewa, host Windows, tryb `/test` |
| Huby | `DEFAULT` (hasło), `ANON` (anonimowe), `RADIUS` (RADIUS/PAP), `CERT` (certyfikat klienta), SecureNAT na każdym |
| Transport | TLS 1.3 `TLS_AES_256_GCM_SHA384`, port 4443/443 |
| Serwer RADIUS | `work/e2e/radius_server.py` (UDP 1812, secret `testsecret`, PAP) |
| Narzędzia testowe | `work/e2e/dev.ps1` (adb/uiautomator helper), `block1/2/3/3b.ps1`, logi `work/e2e/results-*.txt` |

## 2. Podsumowanie

- **Sprawdzone na urządzeniu i działające: ponad 50 punktów kontrolnych** w siedmiu
  obszarach — połączenie i cykl życia (§3.1), błędy połączenia (§3.2),
  uwierzytelnianie (§3.3), routing (§3.4), monitoring (§3.5), diagnostyka/DNS/logi
  (§3.6) i praca w tle (§3.7) — każdy z dowodem.
- **Wykryte defekty: 2** (UI/UX — §5).
- **Brakujące funkcje wymagane przez Plan.md: 9** (§6, potwierdzone w kodzie,
  nie tylko „na oko”).
- **Niewykonalne w tym środowisku: 9** (§7, z przyczyną).

Odpowiedź na pytanie „czy aplikacja spełnia wszystkie założenia projektu”:
**nie — brakuje 9 pozycji, a 2 zachowania wymagają naprawy.** Szczegóły niżej.

## 3. Co działa — dowody z urządzenia

### 3.1 Połączenie i cykl życia (§14, §15, §72)

| Sprawdzenie | Wynik |
|---|---|
| Połączenie hasłem do huba `DEFAULT` | `Status: Connected.`, `tun0 inet 192.168.30.10/24`, DNS `192.168.30.1`, MTU 1500 |
| Szyfrowanie i certyfikat serwera w UI | `TLS TLSv1.3 · TLS_AES_256_GCM_SHA384 (encrypt on)`, `Server cert: DESKTOP-HHEOHLM`, `Issuer`, `Expires: 2037-12-31`, `SHA-1: FE:AC:…:3E:90` |
| Trasy w interfejsie | `0.0.0.0/0` rozłożone na prefiksy, **endpoint transportu `10.0.2.2/32` wykluczony** (widoczne `10.0.2.0/31`, `10.0.2.3/32`), `192.168.30.0/24 → tun0` |
| Rozłączenie | `Status: Idle`, `ip addr show tun0` → `Device "tun0" does not exist` |
| Sesja żyje przy wykluczonym endpoincie | 6 kolejnych połączeń bez zerwania pętli transportu |

### 3.2 Błędy połączenia (§52)

| Scenariusz | Komunikat na urządzeniu |
|---|---|
| błędne hasło | `User authentication failed. (9)` → `retry 1/3…3/3`, odliczanie 10→7→2 s |
| błędny Virtual Hub | `The specified Virtual Hub does not exist on the server. (8)` + 3 ponowienia |
| zamknięty port | `Connection to the server failed. Check network connection and make sure that address and port number of destination server are correct. (1)` + 3 ponowienia |
| nieistniejący serwer (`no-such-host.invalid`) | jak wyżej `(1)` + 3 ponowienia |
| rozłączenie w trakcie ponowień | licznik znika, serwer nie dostaje kolejnych prób (log serwera milczy) |
| utrata Internetu (`svc wifi disable`) | `(1) retry 1/3 → 2/3` |
| powrót Internetu | automatyczne `Status: Connected.` w < 20 s |
| powrót do poprawnych danych | `Status: Connected.` |

### 3.3 Uwierzytelnianie (§13, §53, §73)

| Metoda | Dowód | Status |
|---|---|---|
| hasło SoftEther (AuthType 1) | log serwera: `auth type provided is "Password authentication"`; `Connected.` | **działa** |
| anonimowe (AuthType 0) | hub `ANON`, puste hasło → `Connected.` + `tun0 192.168.30.10/24` | **działa** |
| RADIUS/PAP (AuthType 2) | `radius.log`: `user='radiususer' pass='RADIUSpass1' code=2 (Access-Accept)`; UI `Connected.` | **działa, ale wymaga importu CFG** (patrz §6.1) |
| RADIUS — złe hasło | `radius.log`: `code=3 (Access-Reject) reason=bad-password`; UI `(9)` | **działa** |
| certyfikat klienta X.509 (AuthType 3) | log serwera: `auth type provided is "Certificate authentication"` + `accepted its contents as the certificate for when user "certuser" logs in: CN=certuser, O=SoftEther-E2E…`; UI `Connected.` | **działa** (import PKCS#12 w UI) |
| błędny certyfikat | ten sam cert do huba `DEFAULT` → `(9)` | **odrzucany poprawnie** |
| hasło obfuskowane (AuthType 2) | wysłane `EncryptedPassword`, hub odtworzył hasło → RADIUS zadziałał | **działa** |

### 3.4 Routing (§22–§26, §55)

| Tryb | Dowód z jądra (`ip route get`) |
|---|---|
| Automatyczny | 34–36 prefiksów; `8.8.8.8 dev tun0` |
| Full tunnel | trasa domyślna w tunelu; ostrzeżenia: `Default route: all traffic goes through the tunnel` i `Covers the VPN's own subnet (192.168.30.0/24)` |
| Split tunnel | tylko `192.168.30.0/24` na `tun0`; `8.8.8.8 via 10.0.2.2 dev wlan0`, `192.168.30.1 dev tun0` |
| Ręczny | trasa `10.0.0.0/24` → `10.0.0.5 dev tun0`, `8.8.8.8 via … dev wlan0` |
| Mieszany + bypass | `8.8.8.8 → dev wlan0` (bypass `IgnoreRoutes4 8.8.8.0/24`), `203.0.113.5 → dev tun0` (trasa ręczna), `1.1.1.1 → dev tun0` (trasa automatyczna) |
| Walidacja prefiksu | `10.0.0.0` + `33` → `Prefix length must be between 0 and 32.` |
| Zła rodzina adresów | `::1` w wierszu IPv4 → `That is an IPv6 address; this row is IPv4.` |
| Duplikat trasy | `Error: Duplicate route (listed 2 times).` (inline i w „Route checks”) |
| Trwałość trybu | tryb Mixed po zapisie i ponownym odczycie nadal `Mixed` (`IPv4 routes (1 routed, 1 bypassed)`, `Bypassed prefixes: 8.8.8.0/24`) |
| Zachowanie nieznanych kluczy CFG | `string ZzUnknownProbe keep-me-42` przeżył import → eksport |
| Per-app (tylko wybrane aplikacje) | z trybem „Only chosen” i pustą listą: `adb shell ping 192.168.30.1` → 100 % strat, `ip route get 192.168.30.1` → `dev wlan0`; **jednocześnie** sondy w aplikacji: Up 3 / Down 3 → aplikacja jest w tunelu, powłoka nie |
| Zmiana tras wymaga przełączenia | UI: `Routes are installed when the VPN interface is built: while connected, disconnect and connect again` |

### 3.5 Monitoring hostów (§27–§36, §56, §75)

| Sprawdzenie | Dowód |
|---|---|
| Host ICMP przez tunel | `SecureNAT gateway 192.168.30.1 · ICMP` → `Up · last 78 ms · loss 0 %` |
| Host w sieci LAN za serwerem | `HostLANkk 192.168.1.209 · ICMP` → `Up · 85–375 ms · loss 0 %` |
| Host pod nazwą DNS | `dns-host one.one.one.one · ICMP` → `Up · 45 ms`; log: `monitor: resolved one.one.one.one -> 1.1.1.1 / 1.0.0.1 / 2606:4700:4700::1111` |
| Host TCP | `SecureNAT DNS (TCP 53)` → `Down · connect failed` (realny test TCP) |
| Host nieodpowiadający | `dead-host 192.168.30.99` → `Down · loss 100 %` |
| Host IPv6 | `v6-host 2001:db8::99` → `Down` + powiadomienie `send failed (connect: No route to host)` |
| Kilka hostów równocześnie | 6 hostów, `concurrency 4`, `All 6 / Up 3 / Down 3 / Unknown 0` |
| Auto-start po połączeniu | `Monitoring: running` + `Auto-started when the VPN connected` |
| Auto-stop po rozłączeniu | `Monitoring: stopped` + `Stopped because the VPN dropped` + hosty `No VPN` + liczniki `Unknown 6` |
| Wznowienie po ponownym połączeniu | `Auto-started when the VPN connected`, sondy wracają do Up |
| Historia i statystyki | ekran szczegółów: `Last 78 ms / Average 135 ms / Minimum 44 ms / Maximum 252 ms / Loss 0 %`, `158 ok / 0 fail`, `History 15 samples · fastest 70 ms · slowest 311 ms` |
| Trwałość po restarcie aplikacji | po `force-stop` + starcie: te same 6 hostów i ostatnie statusy (`Up 3 / Down 3`) |
| Powiadomienia | kanał `monitor`: `dead-host` → `DOWN — 192.168.30.99: timeout (timeout after 2000 ms)`, `v6-host` → `DOWN — 2001:db8::99: send failed (connect: No route to host)` |
| Walidacja adresu hosta | `999.1.1.1` → `Not a plain IPv4 address`, zapis zablokowany |

### 3.6 Diagnostyka i logi (§46, §37)

- Silnik: `Core version 5.02.5192`, `Native library loaded, Mayaqua/Cedar initialized`, `Handle status 1 CONFIG_OK`, `Status text Connected.`
- Interfejs: `Assigned address 192.168.30.10/24`, `DNS servers (applied) 192.168.30.1`, `Automatic routes IPv4 on · IPv6 on`
- Prefiksy tras: 48 pozycji z poprawnym odejmowaniem bypassu (`8.128.0.0/9 … 8.8.9.0/24` wokół `8.8.8.0/24`) + trasa ręczna `203.0.113.0/24`
- DNS: `hub DNS A/AAAA via 192.168.30.1` → `A · OK · 87 ms · 192.168.30.1` (2 adresy), `AAAA · OK · 89 ms` (2 adresy); `system resolver · A · OK · 114 ms`
- Log w pamięci: `73 entries in the ring`, wpisy `engine: interface rebuilt: 192.168.30.10/24 dns=[192.168.30.1] routes v4=49 v6=0 auto4=true auto6=true`, `monitor: vpn connected: monitoring auto-started`, `monitor: HostLANkk: UP rtt=85ms loss=0%`
- Eksport logu: plik `softether-log.txt` (76 linii, nagłówek + znaczniki czasu); **skan sekretów: brak** haseł, hashy, klucza prywatnego

### 3.7 Praca w tle (§16)

- `dumpsys activity services`: `isForeground=true foregroundId=2 types=40000000 foregroundNoti=Notification(channel=vpn …)`
- Powiadomienia monitoringu na osobnym kanale `monitor`
- Aktywność i usługa przeżywają zgaszenie ekranu i `am start` z innego kontekstu

### 3.8 Bramka testów jednostkowych (wykonana w tej sesji)

```
gradlew testDebugUnitTest --rerun-tasks   (25 tasks executed, BUILD SUCCESSFUL, exit 0)
suma z app/build/test-results/testDebugUnitTest/TEST-*.xml:
  suites=14  tests=143  failures=0  errors=0
```

Nowe klasy testowe dodane w tej sesji (10 plików, 83 testy): `RouteCidrTest`,
`RouteConflictTest`, `RouteModeCfgTest`, `SeConfigRoundTripTest`,
`MonitorCoreBehaviourTest`, `NetRoutesTest`, `PemCodecTest`, `UiStatusTest`,
`LogRingTest`, `ProfileStoreTest`.

Uwaga o artefakcie: testowana APK to **release** z poprzedniej sesji
(`dist/softether-vpnclient-1.0-x86_64-release.apk`); w tej sesji nie zmieniano
kodu produkcyjnego (tylko testy i dokumentację), więc binarka odpowiada źródłom.


## 4. Zgodność z kryteriami odbioru (§72–§76)

| Kryterium | Status |
|---|---|
| §72 instalacja, oryginalny silnik, realne połączenie, rozłączanie, profile, diagnostyka, tło | **spełnione** (wszystkie punkty sprawdzone na urządzeniu) |
| §73 hasło, metody domenowe, RADIUS/NPS, certyfikaty | **częściowo**: hasło, RADIUS, certyfikat — OK; RADIUS wymaga obejścia przez import CFG (§6.1); NT domain/NPS/AD — niewykonalne w tym środowisku |
| §74 IPv4, IPv6, DNS, hosty w sieci zdalnej, SecureNAT, trasy auto/ręczne, diagnostyka błędów routingu | **częściowo**: IPv4/DNS/SecureNAT/trasy/diagnostyka — OK; **IPv6 — brak ścieżki danych** (serwer nie ogłasza prefiksu, patrz §7.1), Local Bridge — niewykonalne |
| §75 monitoring (dodawanie, zapis, start po VPN, ICMP, TCP, czasy, statusy, historia, stop, wznowienie) | **spełnione** |
| §76 końcowa macierz zgodności z uzasadnieniami | jest (`FEATURE_MATRIX.md`), ale **zawiera nieaktualne statusy** — zaktualizowana w tej sesji |

## 5. Defekty wykryte w testach (do naprawy)

### 5.1 Formularz połączenia „zawija się” po nieudanej próbie (UI)

Po nieudanej próbie połączenia ekran główny potrafi wyrenderować tylko 2 z 5
pól (`Server address`, `Port`) — brak `Virtual Hub`, `Username`, `Password`,
a gest przewijania nie działa. Stan naprawia dopiero restart aktywności.

Dowód: trzykrotnie w logach `work/e2e/results-block1.txt` oraz zrzuty
`uiautomator` z `EditText` = 2 zamiast 5; po `am force-stop` + `am start` pola
wracają. Wpływ: użytkownik nie może poprawić danych po błędzie bez ubicia aplikacji.

### 5.2 Okno „Add host” i klawiatura zasłaniają przyciski

Gdy klawiatura jest otwarta, `Save`/`Cancel` w dialogu leżą pod nią —
`uiautomator` raportuje ich współrzędne, ale dotknięcie trafia w klawisz
(w teście pole `Name` zyskiwało znak `k` po każdym „kliknięciu Save”).
Sekcje `Method`/`Interval`/`Timeout`/`Attempts` są osiągalne tylko po
zamknięciu klawiatury. Wpływ: realny użytkownik może nie móc zapisać hosta
o niestandardowym interwale lub metodzie TCP.

## 6. Braki względem Plan.md (potwierdzone w kodzie)

### 6.1 Brak wyboru formy hasła w UI — RADIUS/NT domain niedostępne „z pudełka”

`SeConfig.applyAuth` (`SeConfig.kt:212-262`) wybiera `AuthType 1` (hash),
chyba że profil *już* ma `AuthType 2` z importowanego CFG. Serwer RADIUS
potrzebuje hasła jawnego (PAP), więc **bez ręcznej edycji CFG logowanie RADIUS
nie zadziała** — potwierdzone: hub `RADIUS` + dane poprawne + domyślne UI →
`(9)` i **zero pakietów do serwera RADIUS**. To samo dotyczy NT domain.
Brak przełącznika „hasło jawne (dla RADIUS/NT domain)” w ekranie konfiguracji.

### 6.2 Brak statystyk ruchu i czasu połączenia (§41, §46)

W całym kodzie aplikacji nie ma liczników bajtów/pakietów (`grep rxBytes|txBytes`
— 0 trafień), a ekran główny nie pokazuje czasu od zestawienia sesji.
Plan wymaga ich w §41 (ekran główny) i §46 (diagnostyka).

### 6.3 Brak ekranu ustawień z automatycznym ponownym łączeniem (§47)

Ustawienia są wbudowane w ekran „Configuration” (szyfrowanie, kompresja,
proxy, certyfikat, MAC, per-app, bezpieczeństwo, boot). Nie ma natomiast
przełącznika „automatyczne ponowne łączenie”, a `StartupStore.autoReconnect`
(`StartupStore.kt:33-35`) **nie jest nigdzie odczytywany** — martwy kod.

### 6.4 Wykrywanie podsieci nieosiągalne z UI (§35)

`MonitorEngine.scanSubnet` istnieje (`MonitorEngine.kt:249`), ale **żaden ekran
go nie wywołuje** — funkcja jest dla użytkownika nieistniejąca.

### 6.5 Brak rollbacku tras po błędzie (§26.4)

Nieudane `establish()` kończy się `closeKeptTun` (`VpnEngine.kt:775-782`);
nie ma powrotu do poprzedniej konfiguracji tras.

### 6.6 `VpnService.protect()` nie jest wołane (§15.4)

Transport jest wykluczany z tunelu wyłącznie matematyką tras
(`VpnEngine.kt:330-348,626-635`). Działa w testach, ale przy nierozwiązywalnej
nazwie serwera lub przekroczeniu limitu 96 prefiksów gniazdo transportu
wpadłoby w tunel (pętla). `protect()` występuje tylko w komentarzach.

### 6.7 Weryfikacja certyfikatu serwera domyślnie wyłączona (§48)

`checkServerCert = false` (`SeConfig.kt:101`); UI pokazuje wtedy
`Verification: unverified` (widoczne na urządzeniu). Plan wprost zabrania
wyłączania weryfikacji jako domyślnego rozwiązania.

### 6.8 Eksport CFG bez ostrzeżenia o sekretach (§12.6)

Eksport (`MainActivity.kt:102-114`) zapisuje `HashedPassword` /
`EncryptedPassword` / `ClientKey` do pliku tekstowego. Dowód: wyeksportowany
`work/e2e/export-profile4.vpn` zawiera `byte HashedPassword Bjh1lHAaUyu3h0qeRvachZCCsVI=`
— wartość **identyczna** z `AuthPassword` użytkownika w `vpn_server.config`,
czyli równoważnik hasła. Brak ostrzeżenia i brak opcji „eksport bez sekretów”.

### 6.9 Komponenty eksportowane poza kontrolą tokenu (§48.7)

Token per-widget chroni tylko `WIDGET_TOGGLE`; `ACTION_APPWIDGET_UPDATE`
w `VpnWidgetProvider` jest nieuwierzytelnione, a `WidgetConfigActivity` jest
eksportowana bez uprawnienia. Szczegóły i pozostałe ryzyka statyczne:
`work/e2e/sec-review.md`.

## 7. Czego nie udało się przetestować (i dlaczego)

1. **IPv6 w ścieżce danych** — serwer 5.02/5192 nie potrafi przydzielić adresu
   IPv6 klientowi (brak RA/DHCPv6 po stronie huba; `Hub.c` zeruje Router
   Lifetime, `SecureNat.c`/`Nat.c` nie mają IPv6). Klient IPv6 obsługuje
   (konfiguracja, parsowanie RA, trasy `::/0`), ale nie ma z czym się połączyć.
   Na urządzeniu: `v6-host` → `No route to host`.
2. **NT Domain / RADIUS+NPS / Active Directory** — brak kontrolera domeny i NPS
   w środowisku.
3. **Local Bridge do prawdziwego LAN (SMB/RDP/NAS)** — brak drugiej maszyny
   w sieci za serwerem; dostęp do hosta przez SecureNAT sprawdzony (ICMP
   192.168.1.209 działa przez tunel), ale to nie to samo co most L2.
4. **Always-on VPN / lock-down** — wymaga ustawień systemowych i restartu
   urządzenia; nie testowano.
5. **Auto-connect po restarcie telefonu** — wymaga restartu emulatora i
   włączonego przełącznika; nie testowano.
6. **Kafelek QS i widget** — nie testowano interakcji (tylko inspekcja kodu
   i ochrona tokenem).
7. **Stabilność wielogodzinna, bateria, przepustowość** — brak testu
   długotrwałego; sesja żyła ~40 min z monitoringiem co 10–30 s bez zerwania.
8. **Certyfikat wygasły** — wygenerowany certyfikat jest ważny do 2036;
   wystawienie wygasłego wymagałoby cofnięcia zegara.
9. **arm64-v8a na prawdziwym telefonie** — brak urządzenia; artefakt zbudowany.

## 8. Rekomendacje (kolejność)

1. Dodać wybór formy uwierzytelniania (hash / hasło jawne) — odblokowuje RADIUS
   i NT domain bez edycji CFG (§6.1).
2. Naprawić zawijanie formularza po błędzie połączenia i układ dialogów pod
   klawiaturą (§5.1, §5.2).
3. Dodać liczniki ruchu i czas sesji (§6.2).
4. Dodać przełącznik auto-reconnect i podłączyć `StartupStore.autoReconnect` (§6.3).
5. Ostrzeżenie + opcja „eksport bez sekretów” w eksporcie CFG (§6.8).
6. Włączyć weryfikację certyfikatu serwera domyślnie lub wyraźnie ostrzec (§6.7).
7. Wywołać `VpnService.protect()` na gnieździe transportu (§6.6).
8. Podłączyć `scanSubnet` do UI (§6.4) i dodać rollback tras (§6.5).
9. Domknąć eksportowane komponenty (§6.9).

## 9. Artefakty tej sesji

- `work/e2e/results.md`, `results-block1.txt`, `results-block2.txt`,
  `results-block3.txt`, `results-block3b.txt` — surowe logi przebiegów
- `work/e2e/export-profile4.vpn`, `export-current.vpn`, `export-mixed.vpn`,
  `mixed-bypass.vpn`, `radius-plain.vpn`, `cert-profile.cfg` — pliki CFG z testów
- `work/e2e/exported-log.txt` — log wyeksportowany z aplikacji
- `work/e2e/plan-audit.md` — audyt Plan.md vs kod (328 wymagań)
- `work/e2e/sec-review.md` — przegląd bezpieczeństwa i weryfikacja twierdzeń
- `work/e2e/env-report.md` — konfiguracja serwerowa hubów testowych
- `work/shots/*.png` — zrzuty ekranu
