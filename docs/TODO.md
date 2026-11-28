# TODO — pozostała praca

Lista konkretnych zadań z uzasadnieniem i proponowanym podejściem. Kolejność =
kolejność sugerowanej pracy. Każda pozycja wskazuje miejsce w kodzie, którego
dotyczy. Statusy: brak wpisu = nie rozpoczęte.

---

## 1. Uprawnienia i always-on / lock-down

**Problem.** Aplikacja nie wie, czy działa pod always-on/lock-down; nie ma
`isLockdownEnabled()` ani reakcji na `onRevoke` innej niż rozłączenie. Lista
uprawnień w manifeście jest minimalna (INTERNET, network state, WAKE_LOCK,
FGS ×2, POST_NOTIFICATIONS, RECEIVE_BOOT_COMPLETED, QUERY_ALL_PACKAGES,
REQUEST_IGNORE_BATTERY_OPTIMIZATIONS — `AndroidManifest.xml:5-13`), a zachowanie
pod lock-down (brak sieci poza tunelem) nie jest sprawdzone.

**Dlaczego to ważne.** Lock-down oznacza, że każdy błąd `establish()` odcina
urządzenie od sieci; brak informacji w UI = użytkownik nie wie, dlaczego „nie ma
internetu”.

**Podejście.** Odczyt `ConnectivityManager.isLockdownEnabled()` (API 29+) i pasek
ostrzeżenia na ekranie głównym; test na urządzeniu z włączonym always-on +
restart; przy lock-down nigdy nie kończ usługi po błędzie dialu, tylko ponawiaj
(polityka z `KT/VpnEngine.kt:435-451` bez `stopSelf`).

## 2. IPv6 w monitoringu

**Problem.** `MonitorHost.address6` i `NativePing.ping6` istnieją
(`KT/MonitorModels.kt:25`, `KT/NativePing.kt:38-40`, `CPP/se_ping.c:160-200`), ale
żaden przebieg nie został sprawdzony — serwer testowy nie miał IPv6, więc
`routes v4=32 v6=0`. Brak też monitorowania, gdy interfejs ma tylko link-local.

**Podejście.** Serwer testowy z IPv6 (hub + SecureNAT IPv6 lub LAN z RA), host
monitorowany po `address6`, weryfikacja `se_ping.c` na `AF_INET6`; test
jednostkowy `MonitorCore` z `ProbeResult(v6=true)` już jest możliwy bez zmian.

## 3. `arm64-v8a` na sprzęcie i `armeabi-v7a`

**Problem.** `x86_64` jest zbudowany i przetestowany (debug + release).
`arm64-v8a` **jest już zbudowany** (`dist/softether-vpnclient-1.0-arm64-v8a-release.apk`,
44 670 965 B, inspekcja ZIP OK), ale **nie uruchomiony** — w tej sesji nie było
urządzenia/emulatora arm64. `armeabi-v7a` (`arm-neon-android`) nie był budowany —
a to 32-bitowa gałąź rdzenia, gdzie `BLAKE2/sse` i ścieżki NEON wymagają
sprawdzenia.

**Podejście.** Instalacja istniejącego artefaktu na telefonie arm64 i powtórzenie
scenariusza z `TESTING.md` §5 (połączenie, tunel, routing, monitoring); osobny
przebieg `-Triplet arm-neon-android` i sprawdzenie, że vcpkg buduje porty pod
armeabi-v7a (`-DANDROID_STL=none`).

## 4. Certyfikaty klienta przeciw serwerowi

**Problem.** `ClientCertStore` + `PemCodec` + `CertificateSection` składają
`ClientAuth/AuthType 3` z `ClientCert`/`ClientKey`
(`KT/ClientCertStore.kt:39-71`, `KT/SeConfig.kt:212-231`), ale **żaden test nie
potwierdził**, że hub akceptuje taki certyfikat. Format klucza (PKCS#1/SEC1 po
zdjęciu wrappera PKCS#8, `KT/PemCodec.kt:76-86`) jest zgodny z odczytem w
`Mayaqua/Encrypt.c`, ale to analiza, nie dowód.

**Podejście.** Hub z `UserCert`/auth certyfikatowym, import `.p12` w UI, próba
połączenia; sprawdzić logi huba i `nativeGetConnInfo` (CN certu **klienta** nie
jest raportowany — do rozważenia dodanie).

## 5. Powiadomienia monitoringu

**Problem.** `MonitorNotifications` (`KT/MonitorNotifications.kt:16-93`) tworzy
kanał `monitor`, powiadomienie per host (`HOST_ID_BASE + hash`) i „tunnel lost”,
ale nie zostało wywołane na urządzeniu. Tłumienie `SecurityException` przy braku
`POST_NOTIFICATIONS` (`:63-72`) jest zaprojektowane, nie sprawdzone.

**Podejście.** Host z nieosiągalnym adresem + `notifyOnChange=true` + interwał
30 s; sprawdzić powiadomienie, jego aktualizację i zachowanie po odmowie zgody.

## 6. Boot auto-connect

**Problem.** `BootReceiver` (`KT/BootReceiver.kt:19-60`) dzwoni po
`BOOT_COMPLETED`/`MY_PACKAGE_REPLACED`, ale Android 12+ może odmówić startu FGS
z tła (kod to łapie i loguje, `:51-58`). Nie sprawdzono też, czy
`VpnService.prepare()` po restarcie zwraca zgodę (wtedy startuje), czy Intent
(wtedy pomija).

**Podejście.** Test: przełącznik w Ustawieniach → wybór profilu domyślnego →
restart urządzenia → `adb shell ip addr show tun0` bez otwierania aplikacji;
powtórzyć na Androidzie 14 i 15 (restrykcje FGS).

## 7. Ponowne zastosowanie tras na żywo

**Problem.** Zmiana tras/DNS wymaga nowego `establish()`, czyli de facto
rozłączenia; ekran tras mówi o tym użytkownikowi (`KT/RoutingScreen.kt:210-213`),
a `AppliedRoutes` pokazuje, co jest zastosowane. Nie ma próby „przełącz bez
zrywania sesji”.

**Podejście.** Ograniczenie platformy: `Builder` jest jednorazowy. Realna opcja to
selektywne `addRoute` po `establish()` przez `VpnService` API — **nie istnieje**;
alternatywa to zmiana trasy po stronie huba. Do decyzji: albo kolejka „zastosuj
po rozłączeniu” z jawnym przyciskiem, albo pozostawienie obecnego komunikatu.

## 8. UDP acceleration

**Problem.** Wymaga `ClientOption.PortUDP != 0` (`CEDAR/Protocol.c:4458`);
aplikacja nigdy nie ustawia `PortUDP` (`KT/SeConfig.kt` go nie zna), więc
akceleracja jest nieaktywna. NAT-T działa niezależnie (`CEDAR/Protocol.c:6268-6291`).

**Podejście.** Pole w profilu (`ClientOption/PortUDP`, `UseUDPAcceleration` jeśli
wymagane) + pomiar przepustowości na LTE przed/po; ryzyko: dodatkowe gniazdo UDP
poza tunelem = kolejny endpoint do wykluczenia z tras (`ROUTING.md` §5).

## 9. Split-DNS

**Problem.** DNS jest globalny: `addDnsServer` na interfejsie
(`KT/VpnEngine.kt:730-739`, `:758-767`). Nie ma „dla tej domeny pytaj resolvera
huba”. Android nie ma publicznego API split-DNS dla `VpnService`.

**Podejście.** Albo własny resolver w aplikacji (proxy DNS przez tunel — duży
koszt, bo trzeba przechwytywać ruch), albo świadome pozostawienie globalnego DNS
i udokumentowanie. Rekomendacja: najpierw sprawdzić, czy `addDnsServer` + trasa do
resolvera huba wystarcza w praktyce (np. domena wewnętrzna + publiczna).

## 10. Limity baterii producentów (OEM killers)

**Problem.** Jest tylko systemowy intent „wyłącz optymalizację”
(`KT/Settings.kt:428-452`), a kafelek ma obejście dla ColorOS (poll 500 ms,
`KT/SeTileService.kt:17-18`). Agresywne zabijanie procesu (MIUI, ColorOS, EMUI)
nie jest wykrywane.

**Podejście.** Wykrywanie producenta i podpowiedź prowadząca do właściwego ekranu
ustawień; ewentualnie `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` + komunikat, gdy
VPN padnie w tle. Test na realnym urządzeniu — bez niego zmiana jest zgadywaniem.

## 11. Testy instrumentacyjne / CI

**Problem.** Brak `app/src/androidTest`; CI uruchamia tylko
`assembleRelease assembleDebug` (`.github/workflows/android.yml:98`). `lint` nie
jest wołany nigdzie.

**Podejście.** Dodać `androidTest` dla `VpnService` (start/stop, `AppliedRoutes`
po `establish()`), włączyć `lintDebug` do workflow i uruchamiać
`testDebugUnitTest` — tanie, bo testy już istnieją.

## 12. Drobne, potwierdzone luki

| Luka | Miejsce | Uwaga |
|---|---|---|
| Skan podsieci bez UI | `KT/MonitorEngine.kt:249-301` | funkcja gotowa, nieosiągalna; albo podłączyć przycisk w ekranie monitoringu, albo usunąć |
| `autoReconnect` zapisany, nieużywany przez silnik | `KT/StartupStore.kt:33-37` | `workerLoop` zawsze ponawia; przełącznik jest martwy — usunąć albo podłączyć |
| `nativeRelease` nigdy nie wołane | `KT/SeNative.kt:97` | brak teardownu Mayaqua; wywołanie wymaga pewności, że żaden wątek natywny nie żyje |
| Brak trwałej historii sesji | `KT/LogRing.kt` (ring 600 w pamięci) | eksport logu jest, zapisu historii połączeń nie ma |
| `QUERY_ALL_PACKAGES` | `AndroidManifest.xml:7` | wymagane przez wybór aplikacji do per-app routingu; polityka Play wymaga uzasadnienia |
| `isMinifyEnabled = false` | `app/build.gradle.kts:147` | brak R8 i reguł keep dla JNI |
| Ekran „o programie” | `KT/MainActivity.kt:162` | tylko wersja rdzenia w nagłówku |

## 13. Filtry monitoringu: `NO_VPN` w koszyku „Unknown”

**Problem.** Chipy filtrów to `All / Up / Down / Unknown`
(`KT/MonitoringScreen.kt:67-72`), a bucket „Unknown” łapie **wszystko**, co nie
jest `UP`/`DOWN` (`:74-82`): `UNKNOWN`, `CHECKING`, `NO_VPN`, `ERROR`,
`ICMP_BLOCKED`. Po zerwaniu tunelu wszystkie hosty trafiają więc do „Unknown”,
choć wiersze pokazują „No VPN” (`statusLabel`, `:816-827`). Użytkownik widzi
„Unknown 5”, mimo że stan jest znany i wynika z braku tunelu.

**Dlaczego to ważne.** To jedyne miejsce, gdzie UI łączy stany o różnym
znaczeniu — myli „nie wiem” z „tunel padł”. Reszta ekranu rozróżnia je poprawnie.

**Podejście (małe).** Dodać `StatusFilter.NoVpn` z `st == HostStatus.NO_VPN`
i zawęzić „Unknown” do `UNKNOWN`/`CHECKING`/`ERROR`/`ICMP_BLOCKED`; licznik
chipów liczyć z tych samych predykatów, które są w `matchesFilter`
(`KT/MonitoringScreen.kt:74-82`), żeby liczba i lista nie mogły się rozjechać.
Test: zerwij tunel → hosty widoczne pod „No VPN”, „Unknown” = 0.

## 14. Brak wyboru formy hasła — RADIUS i NT domain niedostępne z UI

**Problem.** `applyAuth` (`KT/SeConfig.kt:212-262`) zawsze pisze `AuthType 1`
(hash), chyba że profil przyniósł `AuthType 2` z importowanego CFG. Hub RADIUS
potrzebuje hasła jawnego (PAP), więc logowanie RADIUS kończy się `(9)` **bez
wysłania jakiegokolwiek pakietu do serwera RADIUS**. Potwierdzone na
urządzeniu (`docs/TEST_REPORT.md` §3.3); zadziałało dopiero po imporcie profilu
z `AuthType 2`.

**Podejście.** Radio w ekranie konfiguracji: „hash (domyślnie)” / „hasło jawne
(RADIUS, NT domain)” → ustawia `authType = AUTH_PLAIN` w modelu profilu;
`applyAuth` już obsługuje zapis. Test: hub RADIUS + `AuthType 2` → Access-Accept.

## 15. Brak statystyk ruchu i czasu sesji

**Problem.** Brak liczników bajtów/pakietów w JNI i UI (`grep rxBytes|txBytes` =
0), brak czasu od zestawienia. Plan §41 i §46 ich wymagają.

**Podejście.** `VpnService` nie udostępnia liczników; najprościej czytać
`/proc/net/dev` dla `tun0` w pętli 1 s (albo `TrafficStats` per UID) i pokazać
wysłane/odebrane + uptime na ekranie głównym i w diagnostyce.

## 16. Formularz połączenia zwija się po nieudanej próbie (defekt UI)

**Problem.** Po błędzie połączenia ekran główny renderuje 2 z 5 pól i nie da
się przewinąć; pomaga dopiero restart aktywności. Odtworzone 3×
(`docs/TEST_REPORT.md` §5.1).

**Podejście.** Sprawdzić wysokość `Column` z formularzem: pole `Status` rośnie
do 3 linii (komunikat + retry + odliczanie) i wypycha zawartość poza
`verticalScroll`. Ograniczyć `Status` do `maxLines = 2` z `ellipsis` albo
przenieść licznik ponowień do osobnego wiersza.

## 17. Dialogi pod klawiaturą (defekt UI)

**Problem.** W „Add host” przyciski `Save`/`Cancel` leżą pod klawiaturą
(`uiautomator` zwraca ich współrzędne, dotknięcie trafia w klawisz), a sekcje
`Method`/`Interval`/`Timeout`/`Attempts` są osiągalne tylko po jej zamknięciu
(`docs/TEST_REPORT.md` §5.2).

**Podejście.** `Modifier.imePadding()` na kolumnie dialogu + `BringIntoView`
dla aktywnego pola; ewentualnie skrócić dialog (przenieść `Method` wyżej,
nad `Description`).
