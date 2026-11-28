# ANDROID LIMITATIONS — ograniczenia platformy i granice aplikacji

Podział: **(A)** ograniczenia Androida/`VpnService`, **(B)** ograniczenia rdzenia
SoftEther użytego jako klient, **(C)** rzeczy możliwe tylko z rootem (opcjonalne,
niezaimplementowane). Wszystko z odwołaniem do miejsca w kodzie.

---

## 1. TUN jest L3 — brak mostu L2, broadcastu i VLAN-ów

`VpnService` daje interfejs **warstwy 3** (punkt–punkt IP), a hub SoftEther jest
**warstwą 2** (Ethernet). Konwersję robi `src/Cedar/VLanAndroid.c`: to
`PACKET_ADAPTER` mostkujący sesję Cedar z TUN-em przez parę tube'ów i gniazdo
in-process (`VLanAndroid.c:1024-1039,1074-1079`), a ARP/DHCPv4/ND/RA obsługuje
maszyna IPC.c w przestrzeni użytkownika.

Skutki, widoczne dla użytkownika:

| Zjawisko | Przyczyna |
|---|---|
| brak ARP w sieci huba z poziomu aplikacji innych niż IP | TUN nie przenosi ramek nie-IP; takie pakiety są odrzucane (`VLanAndroid.c:928-939`) |
| brak broadcastu/multicastu Ethernetu (np. discovery niektórych gier/urządzeń) | TUN L3 + brak TAP-a |
| brak VLAN-ów, tagowania 802.1Q na poziomie klienta | j.w. |
| brak mostu z fizycznym LAN-em telefonu (Local Bridge) | to funkcja serwera, wymaga TAP na hoście serwera |

Nie da się tego naprawić w aplikacji: Android nie udostępnia TAP-a bez roota
i własnego sterownika.

## 2. `addRoute` nie ma next-hop

`VpnService.Builder.addRoute(InetAddress, int)` przyjmuje tylko cel i długość
prefiksu — nie ma wariantu z bramą (potwierdzone w kodzie: komentarz
`KT/VpnEngine.kt:676-679`). Dlatego:

- trasy DHCP option 121 są instalowane jako prefiksy **w tunelu**, a brama z
  opcji jest informacyjna (`KT/VpnEngine.kt:719-725`);
- nie da się zrobić „polityki routingu” (np. „ten prefiks przez ten hub, inny
  przez tamten”) po stronie klienta;
- trasę można tylko *wykluczyć* (bypass), nie *przekierować* gdzie indziej.

Obejście po stronie huba: polityki/trasy SecureNAT lub wiele sesji — nie jest
obsługiwane przez tę aplikację (jedna sesja, jeden interfejs).

## 3. ICMP zależy od uprawnienia ping-socket

Aplikacja używa **ping socketu** (`SOCK_DGRAM` + `IPPROTO_ICMP/ICMPV6`), który
nie wymaga roota **tylko wtedy**, gdy system ma otwarty zakres grup
(`net.ipv4.ping_group_range = 0 2147483647` — komentarz `CPP/se_ping.c:4-10`).

- Gdy `socket()` zwróci `EACCES`/`EPERM`, kod zwraca `-3` → `ICMP_BLOCKED`
  (`CPP/se_ping.c:129-133`, `KT/NativePing.kt:10`), a UI **nie** raportuje
  „host down” (`MONITORING.md` §4).
- To nie jest to samo co „ICMP filtrowany w sieci”: filtr sieci daje timeout
  (`-1`) i status `DOWN`/`CHECKING`, brak uprawnienia daje `ICMP_BLOCKED`.
- Na testowanym emulatorze (API 34) gniazdo **działało** — diagnostyka pokazała
  „ICMP socket: available”, a próba wróciła z RTT (`MONITORING.md` §10). Na
  urządzeniach z zaostrzoną polityką (niektóre ROM-y) może być inaczej — nie
  sprawdzono.

Alternatywa zawsze dostępna: metoda `TCP` (connect do portu) — `KT/MonitorProber.kt:66-78`.

## 4. Tło: usługa foreground, wakelock, OEM killers

| Mechanizm | Stan | Ograniczenie |
|---|---|---|
| usługa foreground `specialUse` | `AndroidManifest.xml:35-46`, `KT/VpnEngine.kt:207-211` | wymaga deklaracji podtypu (`PROPERTY_SPECIAL_USE_FGS_SUBTYPE`, `:40-42`); Play weryfikuje uzasadnienie |
| `WAKE_LOCK` PARTIAL | trzymany przez cały wątek roboczy (`KT/VpnEngine.kt:352-356`, zwalniany `:363-368`) | brak timeoutu — przy zawieszonym wątku blokada żyje do końca procesu |
| `START_STICKY` | `KT/VpnEngine.kt:163` | restart procesu wznawia ostatni profil (`:150-160`), ale nie ma gwarancji, kiedy system to zrobi |
| boot auto-connect | `KT/BootReceiver.kt:19-60` | Android 12+ może odmówić startu FGS z tła — kod to łapie i loguje (`:51-58`); nie testowano |
| brak `WorkManager`/`AlarmManager` | — | monitoring nie działa bez procesu usługi VPN; po zabiciu procesu nie ma probe'ów |
| Doze / App Standby | — | może opóźnić powrót po `START_STICKY`; brak pomiarów |
| OEM killers (MIUI/ColorOS/EMUI) | jedyne obejście: poll kafelka 500 ms (`KT/SeTileService.kt:17-18`) i intent „wyłącz optymalizację” (`KT/Settings.kt:428-452`) | brak wykrywania producenta i prowadzenia do właściwych ustawień (`TODO.md` poz. 10) |

## 5. Always-on VPN i lock-down to funkcje systemu

- Always-on/lock-down włącza się **w Ustawieniach systemu** (VPN → ikona
  ustawień → „Always-on VPN”), nie z aplikacji. Aplikacja dostarcza tylko
  usługę z `BIND_VPN_SERVICE` (`AndroidManifest.xml:38`) i `VpnService.prepare`.
- Kod **nie** sprawdza `isLockdownEnabled()`, więc aplikacja nie wie, że działa
  w trybie, w którym każdy błąd `establish()` odcina urządzenie od sieci.
- Zachowanie pod always-on (start po restarcie, brak wycieku przy zerwaniu) jest
  **nieznane** — nie testowano (`TODO.md` poz. 1).
- `ACTION_REVOKE` jest zdefiniowane (`KT/VpnEngine.kt:33,140-149`), ale nie ma go
  w manifeście; realną ścieżką jest callback `onRevoke()` (`:166-177`).

## 6. Semantyka `addAllowedApplication` / `addDisallowedApplication`

Kod (`KT/VpnEngine.kt:654-675`):

| Tryb (`AndroidOptions.AppMode`) | Co robi aplikacja | Skutek systemowy |
|---|---|---|
| `off` | nic | wszystkie aplikacje w tunelu |
| `allow` | `addAllowedApplication(packageName)` **plus** wybrane pakiety (`:665-672`) | **tylko** wymienione aplikacje idą przez VPN; reszta ruchem bazowym |
| `block` | `addDisallowedApplication` dla wybranych (`:673`) | wymienione aplikacje omijają VPN; reszta w tunelu |

Konsekwencje, które trzeba znać:

1. **Własny pakiet jest w liście `allow`** — świadomie: monitoring, DNS i
   diagnostyka muszą iść przez tunel (`:663-671`). Wykluczenie transportu robi
   się per-adres serwera, nie przez wyłączenie pakietu (`ROUTING.md` §5).
2. W trybie `allow` aplikacje spoza listy **nie są chronione** przez VPN i mogą
   wyciekać — to ich własne połączenia, nie da się tego obejść z naszego kodu.
3. Lista jest wbudowana w interfejs: zmiana wymaga **nowego `establish()`**
   (odcisk obejmuje `AppMode`/`AppList`, `KT/VpnEngine.kt:496-497`).
4. Pakiety trzeba znać z góry → `QUERY_ALL_PACKAGES` (`AndroidManifest.xml:7`)
   i `PackageManager` (`KT/Settings.kt:61-81`); na Androidzie 11+ bez tego
   uprawnienia widać tylko część aplikacji.
5. Zniknięcie aplikacji z urządzenia po zapisaniu listy nie jest walidowane —
   `addAllowedApplication` rzuci wyjątek, który jest łapany i logowany
   (`:658-660`), więc filtr po cichu zawęzi się o ten pakiet.

## 7. Inne ograniczenia platformy/rdzenia, które widać w zachowaniu

| Ograniczenie | Skutek | Źródło |
|---|---|---|
| brak DHCPv6 w kliencie | hub bez autonomicznego prefiksu w RA → interfejs tylko z link-local | `KT/VpnEngine.kt:608-619`, `VLanAndroid.h:196-199` |
| RA huba nie niesie RDNSS | DNS przez IPv6 z RA jest pusty | `VLanAndroid.c:1640-1643` |
| brak `setUnderlyingNetworks` | zmiana sieci (Wi-Fi→LTE) nie przepina interfejsu; kod reaguje heurystyką „quick drops” i przebudową | `KT/VpnEngine.kt:866-883` |
| MTU zaszyte 1500 | brak konfiguracji; wartość wchodzi do odcisku interfejsu | `KT/VpnEngine.kt:653` (`setMtu(1500)`), `:489` |
| brak `VpnService.protect()` | własne gniazda są w tunelu; transport wykluczony per-adres | `ROUTING.md` §5 |
| jedno konto/hub na raz | jedna usługa, jeden `handle`, jeden TUN | `KT/VpnEngine.kt:15,84` |
| brak split-DNS API | DNS jest globalny dla tunelu | `TODO.md` poz. 9 |
| DNS6 w trybie RA nie trafia do natywki (ale nadpisuje DNS huba w `Builder`) | dwa różne efekty jednego pola: brak statycznej adresacji IPv6 w `VLanAndroid`, ale resolver ustawiony przez `addDnsServer` | `CPP/se_jni.c:735-740`, `KT/VpnEngine.kt:758-767` |
| `nativeRelease` nie wołane | brak teardownu Mayaqua/Cedar do końca procesu | `KT/SeNative.kt:97` |
| auth `AuthType 4/5` bez dostawcy | secure device / OpenSSL engine nieużywalne na Androidzie | `CEDAR/Cedar.c:9273-9291` |

## 8. Możliwe tylko z rootem (opcjonalne, **nie** zaimplementowane)

Poniższe pozycje są wykonalne wyłącznie na urządzeniu z rootem / własnym ROM-em.
Aplikacja **nie** wymaga roota i nie próbuje go używać — żadna z tych rzeczy nie
jest w kodzie.

| Możliwość | Co by dała | Dlaczego nie w tej aplikacji |
|---|---|---|
| TAP / mostek L2 | ARP, broadcast, VLAN, pełny LAN przez hub | wymaga sterownika TAP i roota; poza `VpnService` |
| surowe gniazda ICMP (`SOCK_RAW`) | niezależność od ping-group-range, własne TTL/flags | `CAP_NET_RAW` = root; obecny ping socket wystarcza tam, gdzie działa |
| `iptables`/policy routing | trasowanie per-proces, NAT, przekierowania | root + łamie kontrakt `VpnService` (Android nadpisuje politykę) |
| programowe always-on/lock-down | wymuszenie VPN bez UI systemowego | to stan systemu, nie aplikacji; root mógłby grzebać w `settings` |
| zmiana MAC urządzenia | inne MAC zewnętrzne | root; aplikacja zmienia tylko **wewnętrzny** NIC (`AndroidOptions/MacAddress`, `MacAddress` per profil) |
| pomiar/ingerencja w inne aplikacje | np. wymuszony per-app routing bez listy | root + polityki; w `VpnService` trzeba znać pakiety |

Zasada: wszystko, co powyżej, jest **opcjonalne i nieistniejące** w tym kodzie;
dokumentacja nie może sugerować, że aplikacja to potrafi.
