# FEATURE MATRIX — klient SoftEther VPN dla Androida

Macierz pokrycia funkcji klienta Windows SoftEther VPN Client oraz wymagań
specyfikacji docelowej, zestawiona z **faktycznym kodem**.

## 0. Aktualizacja po rozszerzeniu (2026-11-27)

Macierz powstała przed rozszerzeniem (commit `790cad9`). Poniżej stan po
rozszerzeniu; dowody na urządzeniu: `PROJECT_STATUS.md` §1, log: `TESTING.md` §4.

- Status `IMPLEMENTED_AND_TESTED` występuje **tylko** tam, gdzie dowód z urządzenia
  go potwierdza (buildy z `dist/` + emulator API 34 + realny serwer 5.02.5192).
- Testy na urządzeniu objęły dodatkowo: wariant **release** (x86_64),
  **routing end-to-end** (split przez CFG, full tunnel przez UI, znacznik
  „zastosowane”), **cykl życia monitoringu** i **import/eksport CFG** (profil `p2`).
- `arm64-v8a` jest **zbudowany** (`dist/…-arm64-v8a-release.apk`), ale nie
  uruchomiony — brak urządzenia arm64; `armeabi-v7a` nie zbudowany.
- Nowe pozycje wierszy: routing (5 trybów, walidacja, konflikty, snapshot
  „zastosowane”), monitoring hostów (ICMP/TCP, histereza, statystyki, eventy,
  powiadomienia, skan), diagnostyka (ekran + `LogRing` + `DnsProbe`), szyfrowanie
  profili, certyfikaty klienta, auto-start, token widgetu, backup, testy JVM.
- Nadal `NOT_IMPLEMENTED`: UDP acceleration, `MaxConnection`, MTU, własny bundle
  CA, trwała historia sesji, testy instrumentacyjne, `lint` w CI.

Legenda statusów: `IMPLEMENTED_AND_TESTED`, `IMPLEMENTED_NOT_TESTED`,
`PARTIALLY_IMPLEMENTED`, `NOT_IMPLEMENTED`, `ANDROID_LIMITATION`, `ROOT_REQUIRED`,
`SERVER_DEPENDENT`, `ENGINE_LIMITATION`, `NOT_APPLICABLE`, `NEEDS_RESEARCH`.

Ścieżki skrócone: `KT/` = `SoftEtherVPN-Android/app/src/main/java/org/softether/android/`,
`CPP/` = `SoftEtherVPN-Android/app/src/main/cpp/`, `CEDAR/` = `src/Cedar/`,
`TEST/` = `SoftEtherVPN-Android/app/src/test/java/org/softether/android/`.

## 0a. Korekta po testach wykonawczych (2026-11-28)

Pełny raport z przebiegu na urządzeniu: **`TEST_REPORT.md`**. Wiersze poniżej
zmieniają status na podstawie dowodów z emulatora API 34 i serwera 5.02.5192:

| Wiersz | Było | Jest | Dowód |
|---|---|---|---|
| §5 Uwierzytelnianie: RADIUS/NPS | `SERVER_DEPENDENT` | **IMPLEMENTED_AND_TESTED (z zastrzeżeniem)** | `radius.log`: `code=2 (Access-Accept)`; ale tylko z `AuthType 2` z importu CFG — brak UI (TODO 14) |
| §5 Uwierzytelnianie: certyfikat klienta X.509 | `IMPLEMENTED_NOT_TESTED` | **IMPLEMENTED_AND_TESTED** | log serwera: `auth type provided is "Certificate authentication"` + `accepted … CN=certuser` |
| §5 Uwierzytelnianie: anonimowe | `IMPLEMENTED_NOT_TESTED` | **IMPLEMENTED_AND_TESTED** | hub `ANON`, puste hasło → `Connected.` |
| §9 Routing: 5 trybów | `PARTIALLY_IMPLEMENTED` | **IMPLEMENTED_AND_TESTED** | Auto/Full/Split/Manual/Mixed sprawdzone w jądrze (`ip route get`) |
| §9 Routing: walidacja i konflikty | `IMPLEMENTED_NOT_TESTED` | **IMPLEMENTED_AND_TESTED** | `Prefix length must be between 0 and 32.`, `That is an IPv6 address…`, `Duplicate route (listed 2 times).` |
| §9 Routing: per-app | `IMPLEMENTED_NOT_TESTED` | **IMPLEMENTED_AND_TESTED** | tryb „Only chosen” z pustą listą: powłoka `dev wlan0`, aplikacja w tunelu |
| §10 Monitoring: harmonogram, histereza, statystyki, historia, powiadomienia | `IMPLEMENTED_NOT_TESTED` | **IMPLEMENTED_AND_TESTED** | 6 hostów, `Up/Down/Unknown`, `158 ok / 0 fail`, powiadomienia `DOWN — … timeout` |
| §10 Monitoring: wykrywanie podsieci | `IMPLEMENTED_NOT_TESTED` | **NOT_IMPLEMENTED (brak wywołania w UI)** | `scanSubnet` bez konsumenta — TODO 12 |
| §8 DNS: diagnostyka DNS | `IMPLEMENTED_NOT_TESTED` | **IMPLEMENTED_AND_TESTED** | `A · OK · 87 ms · 192.168.30.1`, `AAAA · OK · 89 ms` |
| §12 Logi: eksport | `IMPLEMENTED_NOT_TESTED` | **IMPLEMENTED_AND_TESTED** | plik `softether-log.txt`, 76 linii, brak sekretów |
| §11 Praca w tle: FGS | `IMPLEMENTED_NOT_TESTED` | **IMPLEMENTED_AND_TESTED** | `isForeground=true foregroundId=2 … channel=vpn` |
| §3 Profile: import/eksport CFG i nieznane klucze | `IMPLEMENTED_NOT_TESTED` | **IMPLEMENTED_AND_TESTED** | `ZzUnknownProbe keep-me-42` przeżył round-trip |
| §1 Połączenie: ponawianie z backoffem | `IMPLEMENTED_NOT_TESTED` | **IMPLEMENTED_AND_TESTED** | `retry 1/3…3/3`, odliczanie 10→2 s, po budżecie stop |
| §7 Adresacja IPv6 (ścieżka danych) | `IMPLEMENTED_NOT_TESTED` | **ENGINE/SERVER_LIMITATION** | serwer nie ogłasza prefiksu; host IPv6 → `No route to host` |
| (nowe) Statystyki ruchu i uptime | — | **NOT_IMPLEMENTED** | brak liczników w kodzie — TODO 15 |
| (nowe) Wybór formy hasła w UI | — | **NOT_IMPLEMENTED** | TODO 14 |
| (nowe) `VpnService.protect()` na gnieździe transportu | — | **NOT_IMPLEMENTED** | tylko komentarze w kodzie |
| (nowe) Rollback tras po błędzie | `NOT_IMPLEMENTED` | **NOT_IMPLEMENTED (potwierdzone)** | `VpnEngine.kt:775-782` zamyka TUN bez przywracania |

Dwa defekty UI z tego przebiegu (formularz zwija się po błędzie; dialog pod
klawiaturą) są w `TODO.md` poz. 16–17.

---

## 1. Zarządzanie połączeniem

| Funkcja | Status | Źródło | Implementacja | Braki | Test akceptacyjny |
|---|---|---|---|---|---|
| Nawiązanie połączenia (Connect) | **IMPLEMENTED_AND_TESTED** | `BUILD_ANDROID.md:8-22` | `KT/MainActivity.kt:301-312` → `KT/VpnEngine.kt:104-164,500-811` → `CPP/se_jni.c:568-834` | — | **Wykonane:** TLS do serwera 5.02.5192, `Status: Connected.`, tun0 `192.168.30.10/24`; także z wariantu **release** (debug i release) |
| Rozłączenie (Disconnect/stop) | **IMPLEMENTED_AND_TESTED** | `BUILD_ANDROID.md:31` | `KT/VpnEngine.kt:124-139` (+ `KT/VpnNotifier.kt:36-47`, `KT/SeTileService.kt:75-79`) | brak pomiaru czasu reakcji i testu stopu z kafelka/widgetu | **Wykonane:** rozłączenie w teście cyklu życia — log `stop: vpn_lost`, hosty „No VPN”, monitoring zatrzymany |
| Automatyczne ponawianie z backoffem | IMPLEMENTED_NOT_TESTED | brief | `KT/VpnEngine.kt:23-32,403-462` | brak testu na żywym zerwaniu | Wyłącz serwer → status „link down…”, ponowienia 5→30 s |
| Budżet prób z profilu (NumRetry/RetryInterval) | IMPLEMENTED_NOT_TESTED | `CEDAR/Client.c:9331-9332` | `KT/VpnEngine.kt:239-324,435-451`; `CPP/se_jni.c:676-689` | brak UI (tylko raw CFG) | Profil `NumRetry=1` → dokładnie 2 próby |
| Timeout fazy łączenia (90 s) | IMPLEMENTED_NOT_TESTED | — | `KT/VpnEngine.kt:25,537-565` | próg niekonfigurowalny | Hub nieosiągalny → „Connection timed out.” |
| Zachowanie interfejsu TUN między sesjami | IMPLEMENTED_NOT_TESTED | — | `KT/VpnEngine.kt:84-98,466-504,641-649` | brak testu regresji | 3× reconnect → ten sam tun0 |
| Cache lease IPv4 / odpowiedzi IPv6 | IMPLEMENTED_NOT_TESTED | — | `CPP/se_jni.c:58-92,836-950`; `KT/VpnEngine.kt:578-607` | brak testu reconnectu bez DHCP | Reconnect bez DHCP → adres zachowany |
| Wznowienie po zabiciu procesu (START_STICKY) | IMPLEMENTED_NOT_TESTED | — | `KT/VpnEngine.kt:150-163` | brak testu | `am force-stop` + powrót → usługa wznawia profil |
| Auto-connect po starcie urządzenia | IMPLEMENTED_NOT_TESTED | Windows: konta startowe `CEDAR/Client.c:9399` | `KT/BootReceiver.kt:19-60`, `KT/StartupStore.kt:11-41`, przełącznik `KT/Settings.kt:331-365` | **nie testowane**; Android 12+ może odmówić FGS z tła | Restart telefonu → tun0 wstaje sam |
| Always-on VPN / lock-down | NEEDS_RESEARCH | Android docs | brak odczytu `isLockdownEnabled()`; usługa ma `BIND_VPN_SERVICE` (`AndroidManifest.xml:35-46`) | zachowanie pod always-on nieznane | Włącz always-on → VPN wstaje po restarcie, brak wycieku |

## 2. Statusy i prezentacja stanu

| Funkcja | Status | Źródło | Implementacja | Braki | Test |
|---|---|---|---|---|---|
| Tekst fazy + licznik ponowień | IMPLEMENTED_NOT_TESTED | — | `CPP/se_jni.c:376-463`; `KT/UiStatus.kt:32-43`; `KT/AppViewModel.kt:124-152` | teksty tylko EN | Fazy widoczne w UI (**widziano** „Connected.”) |
| Adresy IPv4/IPv6 na ekranie | **IMPLEMENTED_AND_TESTED** | — | `KT/UiStatus.kt:45-49`; `KT/AppViewModel.kt:138-152` | — | **Wykonane:** „IPv4 192.168.30.10/24” |
| Info o TLS i szyfrze | IMPLEMENTED_NOT_TESTED | — | `CPP/se_jni.c:1335-1449`; `KT/UiStatus.kt:10-12` | — | Wiersz „TLS … · cipher …” |
| Info o certyfikacie serwera | IMPLEMENTED_NOT_TESTED | Windows: okno statusu | `CPP/se_jni.c:1377-1409`; `KT/UiStatus.kt:14-24` | brak odcisku SHA-256 | CN/wystawca/ważność/SHA-1 |
| Werdykt weryfikacji certyfikatu | PARTIALLY_IMPLEMENTED | `CEDAR/Session.c:2013-2027` | `CPP/se_jni.c:1423` (etykieta z `SslOption != NULL`) | „żądano weryfikacji”, nie wynik | Cert self-signed + `CheckServerCert` → odrzucone |
| Status w notyfikacji | IMPLEMENTED_NOT_TESTED | — | `KT/VpnEngine.kt:207-221`; `KT/VpnNotifier.kt:41-56` | brak akcji „reconnect” | Treść zmienia się z fazą |
| Status w kafelku QS (trójstan) | IMPLEMENTED_NOT_TESTED | — | `KT/SeTileService.kt:33-94`; `KT/VpnState.kt:11-18` | poll 500 ms (obejście ColorOS) | Kafelek: pełna = connected, migająca = connecting |
| Status w widgecie 1×1 | IMPLEMENTED_NOT_TESTED | — | `KT/VpnWidgetProvider.kt:88-128` | brak potwierdzenia tokenu na urządzeniu | Widget pokazuje stan profilu |

## 3. Profile

| Funkcja | Status | Źródło | Implementacja | Braki | Test |
|---|---|---|---|---|---|
| Lista i przełączanie profili | IMPLEMENTED_NOT_TESTED | — | `KT/Profiles.kt:21-45`; `KT/Dialogs.kt:32-38`; `KT/AppViewModel.kt:296-302` | — | 3 profile → przełączanie zmienia formularz |
| Tworzenie profilu | IMPLEMENTED_NOT_TESTED | — | `KT/AppViewModel.kt:274-295` | brak kreatora | „New” → nowy wpis `pN` |
| Edycja profilu | IMPLEMENTED_NOT_TESTED | — | `KT/MainActivity.kt:352-397`; `KT/Settings.kt:86-370`; autosave `KT/MainActivity.kt:130-135` | brak walidacji pól formularza | Zmiana portu zapisana po 300 ms |
| Usuwanie profilu | IMPLEMENTED_NOT_TESTED | — | `KT/AppViewModel.kt:303-327`; `KT/Profiles.kt:73-91` | brak potwierdzenia | Usuń środkowy → przenumerowanie, `cur` spójny |
| Kopiowanie profilu (duplicate) | IMPLEMENTED_NOT_TESTED | — | `KT/MainActivity.kt:258-261`; `KT/AppViewModel.kt:274-295` | kopia dostaje nowy MAC (nowy profil = nowy MAC) | Duplikat identyczny poza `MacAddress` |
| Zmiana nazwy (rename + auto-nazwa) | IMPLEMENTED_NOT_TESTED | — | `KT/AppViewModel.kt:252-273`; `KT/Dialogs.kt:77-108` | auto-nazwa nadpisuje ręczną tylko gdy `custom=false` | Pusta nazwa → „user @ host” |
| Zmiana kolejności (move up/down) | IMPLEMENTED_NOT_TESTED | — | `KT/AppViewModel.kt:328-347`; `KT/Profiles.kt:73-91` | — | „Move down” zamienia, `activeProfileId` śledzi sesję |
| Profil bieżący (`cur`) | IMPLEMENTED_NOT_TESTED | — | `KT/Profiles.kt:42-45,119-127` | — | Restart apki → ten sam profil |
| Profil startowy / auto-connect | IMPLEMENTED_NOT_TESTED | `CEDAR/Client.c:9399` | `KT/StartupStore.kt:19-37,44-58`; `KT/BootReceiver.kt:25-52` | brak testu na urządzeniu | Profil domyślny wstaje po restarcie |
| Walidacja danych profilu | PARTIALLY_IMPLEMENTED | brief | import `KT/AppViewModel.kt:351-386`; trasy `KT/RouteModel.kt:190-217`; host/port/maska bez walidacji | brak walidacji adresacji | Port „0”, zły prefiks → pole podświetlone |
| Ochrona przed duplikatami nazw | IMPLEMENTED_NOT_TESTED | `KT/Profiles.kt:5-9` | nazwy mogą się powtarzać (świadomie), unikalny jest `id` | — | Dwie identyczne nazwy → numer w liście rozróżnia |

## 4. Import/eksport CFG

| Funkcja | Status | Źródło | Implementacja | Braki | Test |
|---|---|---|---|---|---|
| Import CFG konta (SAF) | **IMPLEMENTED_AND_TESTED** | `BUILD_ANDROID.md:116-130` | `KT/AppViewModel.kt:351-386`; `KT/MainActivity.kt:262-267` | jeden plik = jeden profil | **Wykonane:** import utworzył profil `p2` (`p1`/`p2` w `profiles.xml`), sesja wstała |
| Import starych markerów `#AndroidApp*` | IMPLEMENTED_NOT_TESTED | — | `KT/AppViewModel.kt:369-381` | brak testu | Plik vc29 → `AppMode`/`AppList` w CFG |
| Eksport CFG | **IMPLEMENTED_AND_TESTED** | `BUILD_ANDROID.md:116-125` | `KT/MainActivity.kt:102-114,268-273` | MIME `application/octet-stream`, nazwa `.vpn` | **Wykonane:** wyeksportowany plik to poprawny CFG konta (`declare root`/`AccountDatabase/Account0`, `ClientOption`, `ClientAuth` `AuthType 1` + `HashedPassword`, `AndroidOptions`) |
| Zachowanie nieznanych pól | IMPLEMENTED_NOT_TESTED | `BUILD_ANDROID.md:122-125` | `KT/SeConfig.kt:135-207`; `CPP/se_cfg.c:167-199,255-362` | brak testu round-tripu pełnego pliku | CFG z nieznanym kluczem → zachowany 1:1 |
| Import mini-CFG (`key=value`) | NOT_IMPLEMENTED | `BUILD_ANDROID.md:135-136` (deklaruje fallback) | import akceptuje (`KT/AppViewModel.kt:360-361`), `nativeConnect` odrzuca (`CPP/se_jni.c:630-637`) | realna obsługa formatu legacy | Import `host=…` → czytelny błąd |
| Sanityzacja importu (BOM, `declare`, rozmiar) | PARTIALLY_IMPLEMENTED | — | BOM `KT/AppViewModel.kt:356`; limit 1 MiB `CPP/se_jni.c:592-608` | brak limitu rozmiaru po stronie Kotliny | Plik 50 MB → odrzucony bez ANR |
| Import wielu profili / archiwum | NOT_IMPLEMENTED | Windows: katalog `accounts/` | — | cały mechanizm | — |

## 5. Uwierzytelnianie

| Funkcja | Status | Źródło | Implementacja | Braki | Test |
|---|---|---|---|---|---|
| Hasło (HashedPassword, AuthType 1) | IMPLEMENTED_NOT_TESTED | `CEDAR/Cedar.h:376`; `CEDAR/Client.c:9243-9245` | `KT/SeConfig.kt:257-260`; `CPP/se_jni.c:286-305` | typ auth nie był osobno weryfikowany (logowanie do huba działało) | Login+hasło → sesja jako user |
| Anonimowe (AuthType 0) | IMPLEMENTED_NOT_TESTED | `CEDAR/Cedar.h:375` | `KT/SeConfig.kt:242-252`; `CPP/se_jni.c:163` | — | Puste hasło → hub bez hasła |
| Hasło jawne / EncryptedPassword (AuthType 2) | PARTIALLY_IMPLEMENTED | `CEDAR/Client.c:9247-9256` | `KT/SeConfig.kt:253-256`; `CPP/se_jni.c:307-347` | szyfrowanie stałym kluczem `"EncryptPassword"` (`CEDAR/Client.c:9969`) = obfuskacja | Profil AuthType 2 → hasło odszyfrowane |
| Formaty domen w loginie (`user@domena`) | IMPLEMENTED_NOT_TESTED | Windows: pole „domena” | brak logiki — login 1:1 (`CEDAR/Client.c:9236`) | brak walidacji, brak pola domeny | Login `user@domena` → hub uwierzytelnia |
| NT domain auth | SERVER_DEPENDENT | hub/RADIUS | tylko przekazanie loginu | konfiguracja huba | `DOMENA\user` uwierzytelniony |
| RADIUS / NPS | SERVER_DEPENDENT | `CEDAR/Radius.c` | jak wyżej | brak testu | Hub z RADIUS → logowanie przechodzi |
| Certyfikat klienta X.509 (AuthType 3) | **IMPLEMENTED_NOT_TESTED** | `CEDAR/Client.c:9258-9271`; `CEDAR/Session.c:1980-1990` | import PKCS#12 `KT/ClientCertStore.kt:39-71`, PEM→CFG `KT/PemCodec.kt:47-86`, zapis `KT/SeConfig.kt:222-231`, UI `KT/CertificateSection.kt:76-163` | **nie testowane przeciw serwerowi** | Profil z certem → hub uwierzytelnia certem |
| Secure device (AuthType 4) | NOT_APPLICABLE | `CEDAR/Client.c:9273-9276` | brak dostawcy na Androidzie | — | — |
| OpenSSL engine (AuthType 5) | NOT_APPLICABLE | `CEDAR/Client.c:9278-9290` | brak engine'ów w bionic | — | — |
| Weryfikacja certyfikatu serwera | IMPLEMENTED_NOT_TESTED | `CEDAR/Session.c:2013-2027` | `KT/Settings.kt:147-149`; `KT/SeNative.kt:60-71`; `CPP/se_jni.c:519-559` | brak UI listy CA | Włączone + self-signed → odrzucone |
| Pinning zaufanego certu (TOFU, `ServerCert`) | PARTIALLY_IMPLEMENTED | `CEDAR/Client.c:9407-9412` | odczyt z CFG i przekazanie do sesji; brak UI zapisu | brak „zaufaj temu certowi” | Zmiana certu po akceptacji → odrzucone |
| Własny bundle CA z pliku | NOT_IMPLEMENTED | Windows: „AddDefaultCA” | tylko systemowy trust store (`KT/SeNative.kt:60-71`) | import własnego CA | Hub podpisany tym CA przechodzi |

## 6. Transport

| Funkcja | Status | Źródło | Implementacja | Braki | Test |
|---|---|---|---|---|---|
| TCP + SSL do huba (port 5555) | **IMPLEMENTED_AND_TESTED** | `BUILD_ANDROID.md:4` | `CPP/se_jni.c:568-834` → `NewClientSessionEx`; domyślny port `CPP/se_jni.c:32,668-671` | — | **Wykonane:** TLS do 5.02.5192, sesja w hubie `DEFAULT` |
| Szyfrowanie (`UseEncrypt`) | IMPLEMENTED_NOT_TESTED | `CEDAR/Client.c:9335` | `KT/Settings.kt:129`; `KT/SeConfig.kt:157` | brak testu „off” | Wyłączone → „encrypt off” |
| Kompresja (`UseCompress`) | IMPLEMENTED_NOT_TESTED | `CEDAR/Client.c:9336` | `KT/Settings.kt:130`; `KT/SeConfig.kt:158` | brak pomiaru zysku | Sesja działa nadal |
| Half connection | PARTIALLY_IMPLEMENTED | `CEDAR/Client.c:9337` | `KT/SeConfig.kt:160` (dopisywane `true`, jeśli brak) | brak UI | Profil z `false` zachowuje wartość |
| MaxConnection > 1 | NOT_IMPLEMENTED | `CEDAR/Client.c:9334` | `CPP/se_jni.c:672-675` wymusza 1 | cały mechanizm | — |
| UDP acceleration | NOT_IMPLEMENTED | `CEDAR/Client.c:9348`; wymóg `PortUDP != 0` (`CEDAR/Protocol.c:4458`) | `PortUDP` nigdy nie ustawiany | konfiguracja + UI + pomiar | Ruch szybszy, log pokazuje UDP |
| NAT traversal (NAT-T) | IMPLEMENTED_NOT_TESTED | `CEDAR/Protocol.c:6268-6291` | ścieżka rdzenia, bez konfiguracji | brak statusu w UI | Za NAT-em sesja wstaje |
| HTTP proxy | PARTIALLY_IMPLEMENTED | `CEDAR/Cedar.h:286` | UI: `KT/Settings.kt:41-45,150-171`; zapis `KT/SeConfig.kt:267-276` (typ zachowany) | brak testu z realnym proxy; brak auth proxy w UI | Profil `ProxyType=1` pozostaje HTTP po zapisie |
| SOCKS4/SOCKS5 proxy | PARTIALLY_IMPLEMENTED | `CEDAR/Cedar.h:287-288` | UI tylko SOCKS5 (`KT/Settings.kt:45`); SOCKS4 brak | brak UI dla SOCKS4 | Połączenie przez SOCKS5 |
| VPN over ICMP | SERVER_DEPENDENT | listener serwera `CEDAR/Server.c:1345,6266-6269` | brak ścieżki klienta | klient ICMP nie istnieje w drzewie | — |
| VPN over DNS | SERVER_DEPENDENT | `CEDAR/Server.c:1389,6269,6903` | j.w. | j.w. | — |
| Port UDP / BindLocalIP / BindLocalPort | NOT_IMPLEMENTED | `CEDAR/Client.c:9320,9349-9350` | brak w modelu Kotlin | konfiguracja + UI | — |
| MTU | NOT_IMPLEMENTED | Android `VpnService.Builder.setMtu` | zaszyte 1500 (`KT/VpnEngine.kt:653`, odcisk `:489`) | brak konfiguracji | MTU 1400 widoczne w `ip link` |

## 7. Adresacja IPv4 / IPv6

| Funkcja | Status | Źródło | Implementacja | Braki | Test |
|---|---|---|---|---|---|
| IPv4 automatycznie (DHCP przez IPC) | **IMPLEMENTED_AND_TESTED** | `BUILD_ANDROID.md:18-21` | `CEDAR/VLanAndroid.c:623-726`; `KT/VpnEngine.kt:713-740` | — | **Wykonane:** `192.168.30.10/24` z SecureNAT |
| IPv4 statyczne | IMPLEMENTED_NOT_TESTED | `CEDAR/Client.c` (VPN_IP) | `KT/Settings.kt:176-186`; `KT/SeConfig.kt:171-177`; `CPP/se_jni.c:725-730` | brak walidacji adresów | Tryb static → tun0 ma wskazany adres |
| Trasy z DHCP option 121 | **IMPLEMENTED_AND_TESTED** | RFC 3442 | `CPP/se_jni.c:1084-1110`; `KT/VpnEngine.kt:719-725` | brama ignorowana (API bez next-hop) — `ANDROID_LIMITATION` | **Wykonane:** 32 prefiksy IPv4 w interfejsie |
| IPv6 RA / SLAAC | IMPLEMENTED_NOT_TESTED | `VLanAndroid.h:27-51` | `CEDAR/VLanAndroid.c:575-607,742-802`; `KT/VpnEngine.kt:741-768` | brak IPv6 na serwerze testowym | Hub ogłasza prefiks autonomiczny → adres na tun0 |
| IPv6 statyczne | IMPLEMENTED_NOT_TESTED | — | `KT/Settings.kt:213-227`; `CPP/se_jni.c:735-740` | brak walidacji prefiksu | Static v6 → adres i prefiks na tun0 |
| DHCPv6 | ENGINE_LIMITATION | `VLanAndroid.h:196-199` | brak klienta DHCPv6 | cały mechanizm | — |
| Most L2 / ruch nie-IP | ANDROID_LIMITATION | `CEDAR/VLanAndroid.c:4-9` | `CEDAR/VLanAndroid.c:928-939` — nie-IP odrzucane | brak mostu Ethernet (TUN ≠ TAP) | — |
| Interfejs z tylko link-local przy braku autonomous prefix | IMPLEMENTED_NOT_TESTED | RFC 4861 §4.6.2 | `KT/VpnEngine.kt:608-619` | — | Hub bez flagi A → tylko `fe80::`, sesja żyje |
| Stały MAC wewnętrzny per profil | IMPLEMENTED_NOT_TESTED | — | `KT/SeConfig.kt:43-51`; `KT/AppViewModel.kt:69-76`; `CPP/se_jni.c:656-658,706-723` | — | Dwa połączenia → ten sam MAC |
| Losowy MAC na połączenie | IMPLEMENTED_NOT_TESTED | — | `KT/Settings.kt:260-265`; `CEDAR/VLanAndroid.c:1066-1071` | — | MAC inny po każdym reconnect |

## 8. DNS

| Funkcja | Status | Źródło | Implementacja | Braki | Test |
|---|---|---|---|---|---|
| DNS automatyczny z DHCP | **IMPLEMENTED_AND_TESTED** | — | `KT/VpnEngine.kt:730-739` (z `info[3..4]`) | — | **Wykonane:** applied DNS `192.168.30.1` |
| DNS ręczny IPv4 | IMPLEMENTED_NOT_TESTED | Windows: VPN_IP | `KT/Settings.kt:182-183`; `KT/SeConfig.kt:176-177`; **nadpisuje** DNS huba (`KT/VpnEngine.kt:728-731`) | brak testu z ręcznym resolverem | Tryb DHCP + ręczny DNS → resolver ustawiony |
| DNS ręczny IPv6 | PARTIALLY_IMPLEMENTED | — | pole `KT/Settings.kt:227`; `KT/SeConfig.kt:181`; do natywki tylko w trybie static (`CPP/se_jni.c:735-740`), ale resolver i tak trafia do `Builder` (`KT/VpnEngine.kt:758-767`) | statyczna adresacja IPv6 a DNS6 to dwa różne efekty jednego pola | RA + ręczny DNS6 → resolver ustawiony |
| DNS z RDNSS w RA | ENGINE_LIMITATION | RFC 8106 | `CEDAR/VLanAndroid.c:1640-1643` | RA huba nie niesie RDNSS | — |
| Diagnostyka DNS (resolvery, zapytanie testowe) | **IMPLEMENTED_NOT_TESTED** | brief | `KT/DnsProbe.kt:32-184` (A/AAAA, resolver systemowy, resolvery interfejsu) + sekcja `KT/DiagnosticsScreen.kt:358-495` | ścieżka socketowa bez testu na urządzeniu (testy tylko kodeka `TEST/DnsProbeTest.kt`) | Wpisanie nazwy → serwer, czas, wynik |

## 9. Routing

| Funkcja | Status | Źródło | Implementacja | Braki | Test |
|---|---|---|---|---|---|
| Pięć trybów (Auto/Full/Split/Manual/Mixed) | PARTIALLY_IMPLEMENTED | brief | `KT/RouteModel.kt:10-35,336-393`; UI `KT/RoutingScreen.kt:103-127` | Auto, Split i Full zweryfikowane end-to-end; Manual i Mixed nie były przełączane na żywym tunelu | Wybór trybu → odpowiednie klucze `AndroidOptions` |
| Tryb auto (trasa domyślna w tunelu + option 121) | **IMPLEMENTED_AND_TESTED** | brief | `KT/VpnEngine.kt:715-726`; `KT/NetRoutes.kt:11-18` | — | **Wykonane:** `auto4=true`, 32 prefiksy |
| Full tunnel (0.0.0.0/0, ::/0) | **IMPLEMENTED_AND_TESTED** | brief | `KT/RouteModel.kt:371-385` → `KT/VpnEngine.kt:707-712` | brak testu IPv6 (`::/0`); IPv4 potwierdzony | **Wykonane:** „Full tunnel” w UI + reconnect → 65 tras na `tun0`, ruch przez tunel |
| Split tunnel (lista prefiksów) | **IMPLEMENTED_AND_TESTED** | brief | `KT/RouteModel.kt:386-391`; `KT/VpnEngine.kt:707-712` | — | **Wykonane:** `RoutesMode4 manual` + `ManualRoutes4 192.168.30.0/24` → jądro tylko `192.168.30.0/24 dev tun0` |
| Tryb mieszany (auto + manual) | IMPLEMENTED_NOT_TESTED | brief | `KT/RouteModel.kt:392`; `KT/VpnEngine.kt:715-727` | brak testu | Auto + 2 prefiksy → default + 2 trasy |
| Trasy bypass/ignore | IMPLEMENTED_NOT_TESTED | brief | `KT/RouteModel.kt:398-417`; `KT/NetRoutes.kt:62-92`; `KT/VpnEngine.kt:625-635,704-706` | limit 96 tras (`KT/VpnEngine.kt:693-697`) | Bypass `192.168.0.0/16` → ruch poza tunelem |
| Wykluczenie endpointu transportu z tras | **IMPLEMENTED_AND_TESTED** | — | `KT/VpnEngine.kt:330-348,626-635` | nazwa nierozwiązywalna → brak wykluczenia | **Wykonane:** probe ICMP z aplikacji przeszedł przez tunel, sesja żyje |
| Walidacja prefiksów (format, rodzina, normalizacja) | **IMPLEMENTED_NOT_TESTED** | brief | `KT/RouteModel.kt:190-239` (komunikaty w dialogu) | brak testu UI | Wpis `10.0.0.0/33` → błąd przy polu |
| Wykrywanie konfliktów/nakładania tras | **IMPLEMENTED_NOT_TESTED** | brief | `KT/RouteModel.kt:249-321` (duplikaty, pokrycie, default, podsieć VPN) | brak testu UI | Manualna trasa w bypassie → brak ostrzeżenia (celowo) |
| Podgląd stanu „zastosowane trasy” | **IMPLEMENTED_AND_TESTED** | brief | `KT/AppliedRoutes.kt:7-33`; `KT/VpnEngine.kt:824-838`; `KT/RouteModel.kt:423-460`; UI `KT/RoutingScreen.kt:265-292` | znaczniki per wiersz oglądane tylko jako licznik, nie pojedynczo | **Wykonane:** `Applied in the running VPN: 1 of 1 route(s)`, po zmianie trybu `0 of 1`; diagnostyka pokazała snapshot (DNS, prefiksy, manual/ignored) |
| Zmiana tras na żywo (bez rozłączenia) | NOT_IMPLEMENTED | brief | zmiana wymaga nowego `establish()` (`KT/VpnEngine.kt:641-649`), UI mówi o tym (`KT/RoutingScreen.kt:210-213`) | `ANDROID_LIMITATION`: Builder jest jednorazowy | — |
| Rollback tras po błędzie | NOT_IMPLEMENTED | brief | brak (nieudany `establish()` → `closeKeptTun`, `KT/VpnEngine.kt:775-782`) | cały mechanizm | — |
| Per-app routing | IMPLEMENTED_NOT_TESTED | Android `addAllowed/DisallowedApplication` | `KT/Settings.kt:272-299,455-535`; `KT/VpnEngine.kt:654-675` | aplikacja zawsze w `allow` (świadomie) | Tryb „only chosen” → app spoza listy ma publiczne IP |

## 10. Monitoring hostów

| Funkcja | Status | Źródło | Implementacja | Braki | Test |
|---|---|---|---|---|---|
| ICMP ping (ping socket, bez roota) | **IMPLEMENTED_AND_TESTED** | brief | `CPP/se_ping.c:117-247`; `KT/NativePing.kt:7-59`; `KT/MonitorProber.kt:50-64` | zależne od uprawnienia ping-group | **Wykonane:** host `Up`, `103 ms`, `loss 0 %`; probe natywny `160 ms` |
| TCP ping (connect do portu) | **IMPLEMENTED_AND_TESTED** | brief | `KT/MonitorProber.kt:66-104` | — | **Wykonane:** TCP:53 → `Down`, „connect failed” |
| Harmonogram monitoringu (interwał, wyzwalacze) | IMPLEMENTED_NOT_TESTED | brief | `KT/MonitorEngine.kt:101-139,497-525` (tick 250 ms) | brak testu wielointerwałowego | Interwał 30 s → kolejne pomiary |
| Statusy hostów (up/down/unknown, RTT) | **IMPLEMENTED_AND_TESTED** | brief | `KT/MonitorEngine.kt:577-666`; `KT/MonitoringScreen.kt:480-611` | bucket „Unknown” obejmuje też `NO_VPN` (patrz `TODO.md` poz. 13) | **Wykonane:** `All 2 / Up 1 / Down 1 / Unknown 0` |
| Cykl życia monitoringu (auto-start/auto-stop, `NO_VPN`) | **IMPLEMENTED_AND_TESTED** | brief | `KT/MonitorEngine.kt:170-212,437-492`; `KT/VpnEngine.kt:381,844` | — | **Wykonane:** „Auto-started when the VPN connected” → `stop: vpn_lost`, hosty „No VPN”, „probe result dropped (tunnel is down)”, statystyki zachowane |
| Histereza (progi fail/recover) | IMPLEMENTED_NOT_TESTED | brief | `KT/MonitorEngine.kt:651-666,685-686` | testy tylko jednostkowe | 2 porażki → DOWN, 1 sukces → UP |
| Statystyki (min/avg/max, utrata) | IMPLEMENTED_NOT_TESTED | brief | `KT/MonitorEngine.kt:577-621` (okno 16, licznik 1000) | brak weryfikacji na dłuższym przebiegu | Po 100 próbach statystyki zgodne |
| Historia pomiarów | IMPLEMENTED_NOT_TESTED | brief | `KT/MonitorStore.kt:114-149`; wykres `KT/HostDetailScreen.kt:228-262`, `KT/MonitorSparkline.kt:31-110` | brak testu UI | Restart apki → historia zachowana |
| Powiadomienia o zmianie statusu hosta | IMPLEMENTED_NOT_TESTED | brief | `KT/MonitorNotifications.kt:16-93` | **nie wywołane na urządzeniu** | Host padnie → powiadomienie |
| Wykrywanie podsieci | IMPLEMENTED_NOT_TESTED | brief | `KT/MonitorEngine.kt:36-51,249-301` | **brak UI** (żaden ekran nie woła `scanSubnet`) | Skan /24 → lista żywych adresów |

## 11. Praca w tle

| Funkcja | Status | Źródło | Implementacja | Braki | Test |
|---|---|---|---|---|---|
| Usługa pierwszoplanowa + notyfikacja | IMPLEMENTED_NOT_TESTED | `AndroidManifest.xml:10-12,35-46` | `KT/VpnEngine.kt:207-211`; `KT/VpnNotifier.kt:19-56` | typ `specialUse` wymaga uzasadnienia w Play | VPN działa przy zgaszonym ekranie |
| WakeLock | IMPLEMENTED_NOT_TESTED | — | `KT/VpnEngine.kt:352-356,363-368` | brak timeoutu | `dumpsys power` pokazuje blokadę |
| Wyłączenie optymalizacji baterii | IMPLEMENTED_NOT_TESTED | `AndroidManifest.xml:9` | `KT/Settings.kt:428-452` | brak wykrywania OEM | Ekran pokazuje stan po zgodzie |
| Sterowanie z kafelka QS | IMPLEMENTED_NOT_TESTED | — | `KT/SeTileService.kt:75-94` | tylko profil bieżący | Tap → połączenie/rozłączenie |
| Sterowanie z widgetu | IMPLEMENTED_NOT_TESTED | — | `KT/VpnWidgetProvider.kt:130-145` | token nie był testowany atakiem | Tap → łączy wskazany profil |
| Auto-start po restarcie urządzenia | IMPLEMENTED_NOT_TESTED | — | `KT/BootReceiver.kt:19-60` | system może odmówić FGS z tła | Restart → tun0 wstaje |

## 12. Logi i diagnostyka

| Funkcja | Status | Źródło | Implementacja | Braki | Test |
|---|---|---|---|---|---|
| Ekran diagnostyczny (silnik, interfejs, gniazda, DNS) | **IMPLEMENTED_AND_TESTED** | brief | `KT/DiagnosticsScreen.kt:181-747` | brak historii sesji | **Wykonane:** core `5.02.5192`, `CONFIG_OK`, `Connected.`, `192.168.30.10/24`, applied DNS, prefiksy, ICMP `available` |
| Log w pamięci (`LogRing`) | IMPLEMENTED_NOT_TESTED | brief | `KT/LogRing.kt:12-47` (600 wpisów); wpisy z silnika `KT/VpnEngine.kt:218,839-841` | podgląd logów na ekranie diagnostyki nie był osobno oglądany; sam wpis silnika (`interface rebuilt: …`) pochodzi z `LogRing` | Log zawiera wpisy z sesji, bez sekretów |
| Eksport/kopiowanie logów | IMPLEMENTED_NOT_TESTED | brief | `KT/DiagnosticsScreen.kt:669-747`; SAF `KT/MainActivity.kt:116-135` | brak testu zapisu pliku | Eksport → plik z sesją i błędami |
| Log natywny (`Debug`) | PARTIALLY_IMPLEMENTED | `src/Mayaqua/Str.c:2734-2751` | tylko build Debug (`SoftEtherVPN-Android/CMakeLists.txt:93-95`, `CPP/se_jni.c:487-491`) | brak pliku w release | Log zawiera `connect: …` |
| Historia połączeń (sesje, czasy, błędy) | NOT_IMPLEMENTED | brief | — | cały mechanizm | Lista 10 ostatnich sesji |

## 13. Bezpieczeństwo

| Funkcja | Status | Źródło | Implementacja | Braki | Test |
|---|---|---|---|---|---|
| Keystore / szyfrowanie profili | **IMPLEMENTED_NOT_TESTED** | brief | `KT/SecureStore.kt:28-239` (AES-256-GCM, `AndroidKeyStore`, migracja), `KT/Profiles.kt:47-60` | brak weryfikacji `run-as`/backup na urządzeniu | `run-as` → brak czytelnych sekretów |
| Ochrona profili przed backupem | **IMPLEMENTED_NOT_TESTED** | `AndroidManifest.xml:16-18` | `res/xml/data_extraction_rules.xml` (wszystkie `sharedpref` wyłączone) | brak testu `adb backup` | Backup nie zawiera CFG |
| Brak sekretów w logach | PARTIALLY_IMPLEMENTED | brief | `KT/LogRing.kt:8-11,20-32`; `KT/SeConfig.kt:379-397` (tylko typ auth); `CPP/se_jni.c:691-697` loguje usera | username i adresy w logu, brak polityki redakcji | Przejrzenie logu → brak haseł/kluczy |
| Aplikacja w tunelu, transport poza (brak pętli) | **IMPLEMENTED_AND_TESTED** | Android docs | `KT/VpnEngine.kt:654-675` (self w `allow`), `:330-348,626-635` (wykluczenie per-adres) | nazwa nierozwiązywalna = brak wykluczenia | **Wykonane:** ruch aplikacji przez tunel (ping, ICMP probe, DNS) |
| Autoryzacja eksportowanych komponentów | **IMPLEMENTED_NOT_TESTED** | `AndroidManifest.xml:79-90` | token per widget `KT/VpnWidgetProvider.kt:42-59,109-126` | brak testu obcym broadcastem | Obca apka wysyła `WIDGET_TOGGLE` → brak efektu |
| Walidacja długości wejścia CFG | IMPLEMENTED_NOT_TESTED | — | `CPP/se_jni.c:592-608` (1 MiB), `:532-536` (CA ≤64 KiB) | brak limitu po stronie Kotliny | CFG 5 MB → odrzucony bez ANR |
| Import PKCS#12 (rozmiar, hasło) | IMPLEMENTED_NOT_TESTED | — | `KT/ClientCertStore.kt:39-71,116-126` (limit 1 MiB, hasło tylko do odczytu pliku) | brak testu UI | Złe hasło → brak zapisu |

## 14. APK / ABI / jakość

| Funkcja | Status | Źródło | Implementacja | Braki | Test |
|---|---|---|---|---|---|
| APK x86_64 (debug) | **IMPLEMENTED_AND_TESTED** | `.github/workflows/android.yml:21-22` | `SoftEtherVPN-Android/app/build.gradle.kts:66-74`; `dist/…-x86_64-debug.apk` (57 208 925 B) | — | **Wykonane:** instalacja + połączenie na emulatorze x86_64 |
| APK x86_64 (release) | **IMPLEMENTED_AND_TESTED** | `android.yml:98` | `dist/softether-vpnclient-1.0-x86_64-release.apk` (45 260 777 B) | — | **Wykonane:** instalacja, start, połączenie (`tun0 192.168.30.10/24`), ping przez tunel, auto-start monitoringu |
| APK arm64-v8a | IMPLEMENTED_NOT_TESTED | `android.yml:19-20` | `dist/softether-vpnclient-1.0-arm64-v8a-release.apk` (44 670 965 B) | **zbudowany, nie uruchomiony** — brak urządzenia arm64 | Instalacja i połączenie na telefonie arm64 |
| APK armeabi-v7a | IMPLEMENTED_NOT_TESTED | `android.yml:23-24` | `…/app/build.gradle.kts:71` | brak buildu | Instalacja i połączenie na 32-bit |
| Inspekcja zawartości APK (jedno ABI, biblioteki, hamcore) | **IMPLEMENTED_AND_TESTED** | — | ZIP: każde `dist/*.apk` ma dokładnie jedno `lib/<abi>/` z `libcedar/libmayaqua/libsoftether.so` + `assets/hamcore.se2` (12 163 255 B) | brak weryfikacji podpisu release | — |
| Zasób `hamcore.se2` w APK | **IMPLEMENTED_AND_TESTED** | — | `scripts/gen-hamcore.ps1:70-76` → `app/src/main/assets/hamcore.se2`; ekstrakcja `KT/VpnEngine.kt:895-904` | generowany poza Gradle (ręczny krok) | **Wykonane:** APK zawiera 12 163 255 B, aplikacja startuje |
| Testy jednostkowe (Kotlin: routing, auth, monitoring, DNS, CFG, logi) | **IMPLEMENTED_AND_TESTED** | — | 14 klas w `TEST/`: `RouteRulesTest` 20, `SeConfigAuthTest` 16, `DnsProbeTest` 13, `MonitorEngineTest` 11, `MonitorCoreBehaviourTest` 10, `RouteConflictTest` 10, `SeConfigRoundTripTest` 10, `NetRoutesTest` 10, `RouteCidrTest` 9, `RouteModeCfgTest` 9, `PemCodecTest` 9, `UiStatusTest` 9, `LogRingTest` 4, `ProfileStoreTest` 3 | brak testów natywnych/JNI; brak testów wymagających `Context` (`MonitorStore`, `StartupStore`, `SecureStore`) | **Wykonane 2026-11-28:** `gradlew testDebugUnitTest --rerun-tasks` → `BUILD SUCCESSFUL`, 14 suites / **143 testy / 0 porażek / 0 błędów** (suma z `app/build/test-results/testDebugUnitTest/TEST-*.xml`) |
| Testy instrumentacyjne / E2E | NOT_IMPLEMENTED | — | brak `app/src/androidTest` | cała warstwa | Scenariusze connect/profile/import |
| Bramka statyczna (lint/detekt) w CI | NOT_IMPLEMENTED | `.github/workflows/android.yml:98` | CI buduje tylko APK | brak lint/test w CI | CI czerwone przy regresji |
