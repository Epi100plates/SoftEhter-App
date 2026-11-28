# ROUTING — tryby, mapowanie na CFG i zastosowanie w `VpnService`

Kod: `KT/RouteModel.kt` (model + logika czysta), `KT/NetRoutes.kt` (matematyka
prefiksów), `KT/RoutingScreen.kt` (UI), `KT/VpnEngine.kt:623-769` (zastosowanie),
`KT/AppliedRoutes.kt` (dowód zastosowania).

---

## 1. Pięć trybów i co każdy ustawia w CFG

Tryb jest **wyprowadzany** z pól profilu, nie przechowywany
(`RouteRules.modeOf`, `KT/RouteModel.kt:336-357`); wybór trybu w UI przepisuje
pola (`RouteRules.applyMode`, `:359-393`). Są tylko dwa pola na rodzinę:
`ManualRoutes4/6` (routowane) i `IgnoreRoutes4/6` (bypass), plus
`RoutesMode4/6` (auto/manual).

| Tryb | `routesAuto4` | `routesAuto6` | `manualRoutes4` | `manualRoutes6` | `ignoreRoutes4/6` | Kiedy `modeOf` to zwróci |
|---|---|---|---|---|---|---|
| **Automatic** | `true` | `true` | `""` | `""` | `""` | brak wpisów manual/ignore przy obu auto |
| **Full tunnel** | `false` | bez zmian (domyślnie `false`) | `0.0.0.0/0` | `::/0` + dotychczasowe, jeśli `useIpv6 && !routesAuto6` | `""` | manual zawiera prefiks `/0` przy wyłączonym auto |
| **Split tunnel** | `false` | `false` | zachowane | zachowane | `""` | auto wyłączone i manual niepusty (bez `/0`) |
| **Manual** | `false` | `false` | zachowane (puste) | zachowane (puste) | `""` | auto wyłączone, manual pusty |
| **Mixed** | `true` | `true` | zachowane | zachowane | zachowane | oba auto włączone, ale manual/ignore niepuste |

Wiersze źródłowe: `AUTO` `:360-367`, `FULL_TUNNEL` `:371-385`, `SPLIT`/`MANUAL`
`:386-391`, `MIXED` `:392`.

Uwagi wynikające z kodu:

- **Split i Manual to ten sam zestaw pól** — różni je tylko to, czy lista
  manualna jest pusta; przełączenie z Manual na Split nic nie zapisuje, trzeba
  dodać wpis.
- **Full tunnel** wymaga wyłączonego auto **i** jawnego `0.0.0.0/0` w liście
  manualnej — taki wpis silnik zamienia na default route (`KT/VpnEngine.kt:707-712`).
- **Bypass (wiersz wyłączony) jest trwały**: w CFG istnieje tylko jako
  `IgnoreRoutes*` (`RouteRules.withRows`, `:408-417`); wiersz „wyłączony” =
  prefiks w `IgnoreRoutes*`, nie flaga w UI.
- Przy trybie innym niż AUTO/MIXED ekran pokazuje, że bypass nadal kształtuje
  ręczny default (`KT/RoutingScreen.kt:144-151`).

## 2. Jak `VpnEngine` to stosuje

Kolejność w `establishSession` (`KT/VpnEngine.kt:621-769`):

1. **Wejścia** — `parseNetList` na czterech polach (`:625-628`,
   `KT/NetRoutes.kt:21-48`): separator `, ; spacja \n \r \t`, goły adres = trasa
   hosta (`/32` lub `/128`), zła rodzina lub zły prefiks → wpis pomijany z
   `Log.w`.
2. **Wykluczenie endpointu transportu** — `resolveServerPrefixes(cfgHost)`
   (`:330-348`, użycie `:633`) rozwiązuje `ClientOption/Hostname` i robi z każdemu
   adresowi `/32` (v4) lub `/128` (v6). Te prefiksy **dodają się do bypassów**:
   `bypass4 = ignore4 + server4`, `bypass6 = ignore6 + server6` (`:634-635`).
   Powód w komentarzu `:629-632`: aplikacja ma być **w** tunelu (monitoring, DNS,
   diagnostyka), a poza tunelem ma zostać tylko gniazdo transportowe.
   Jeśli nazwa się nie rozwiąże — ostrzeżenie w `LogRing` i brak podziału
   (`:342-346`).
3. **Filtr per-app** (`:654-675`): `allow` → `addAllowedApplication(packageName)`
   plus wybrane; `block` → `addDisallowedApplication` dla wybranych; `off` → brak.
4. **IPv4** (`:713-740`):
   - `addAddress(info[0], prefixFromMask(info[1]))`;
   - jeśli `auto4`: `addDefaultSplit(netV4Default, bypass4)` — default route
     **dzielony wokół bypassów** przez `netSubtract(n, ignores, 96)`
     (`:704-706`, `KT/NetRoutes.kt:62-92`, cap 96 prefiksów);
   - trasy DHCP option 121: `info[5]` w formacie `dest/plen@gw;…`
     (`CPP/se_jni.c:1084-1110`), dodawane tylko te, które nie są pokryte
     bypassem (`:719-725`);
   - manualne: `addManualRoutes(manual4, bypass4)` (`:707-712`) — prefiks `/0`
     idzie przez ten sam podział, pozostałe są pomijane, jeśli zawierają się
     w bypassie.
5. **IPv6** (`:741-768`): adres `v6[0]/v6[1]`; przy `auto6` default + prefiks
   routowany `v6[3]` jako jawna trasa (żeby trafił do każdej tabeli routingu,
   komentarz `:746-749`); manualne jak dla v4.
6. **Limit i deduplikacja** — `routeAdded: HashSet<String>`; ten sam prefiks nie
   jest dodawany dwa razy, a po przekroczeniu **96** tras kolejne są pomijane
   z `Log.w` (`:689-701`).
7. **DNS** — ręczne `Dns1`/`Dns2` (i `StaticDns6`) **wygrywają** z odpowiedzią
   huba; fallback to `info[3]`, `info[4]`, `v6[4]` (`:730-739`, `:758-767`).
   Tylko faktycznie dodane serwery trafiają do snapshotu.

**Czego API nie umie:** `VpnService.Builder.addRoute` przyjmuje tylko
`(dest, prefixLen)` — nie ma wariantu z bramą (komentarz `:676-679`). Dlatego
brama z DHCP option 121 jest **informacyjna**: prefiks ląduje w tunelu, ale ruch
do niego nie jest kierowany na konkretny next-hop. To ograniczenie platformy, nie
implementacji (`ANDROID_LIMITATIONS.md` §2).

## 3. Walidacja i konflikty (to, co widzi użytkownik)

`RouteRules.validateCidr` (`KT/RouteModel.kt:190-217`) — komunikaty pod polem
dialogu:

| Wejście | Komunikat |
|---|---|
| puste | „IPv4/IPv6 network is required.” |
| dwa `/` | „Only one '/' is allowed.” |
| zły adres | „Not a valid IPv4/IPv6 address.” |
| adres drugiej rodziny | „That is an IPv4/IPv6 address; this row is ….” |
| brak/niepoprawny prefiks | „Prefix length must be between 0 and 32/128.” |

Dodatkowo parser odrzuca wiodące zera w oktedach (`:113`) i normalizuje wpis do
postaci sieciowej (`normalizeCidr`, `:225`) — `10.1.2.3/8` staje się `10.0.0.0/8`.

`RouteRules.conflicts` (`:249-321`) zwraca listę problemów widoczną w sekcji
„Route checks” (`KT/RoutingScreen.kt:184-195`):

| Sprawdzenie | Waga | Komunikat |
|---|---|---|
| dwa wpisy normalizujące się do tego samego prefiksu | **ERROR** | „Duplicate route (listed N times).” |
| prefiks zawiera się w szerszym routowanym | WARNING | „Already covered by X.” |
| wpis `/0` na liście routowanej | WARNING | „Default route: all traffic goes through the tunnel (full tunnel).” |
| wpis równy podsieci VPN | WARNING | „Same as the VPN's own subnet (…)” |
| wpis obejmujący podsieć VPN | WARNING | „Covers the VPN's own subnet (…); hub-side hosts may become unreachable.” |

Bypassowane wiersze **nie** biorą udziału w tych sprawdzeniach — wykluczenie
prefiksu, który jest w bypassie, jest zamierzone (`:247-248`). Deduplikacja
„jeden problem na (cidr, treść)”, błędy przed ostrzeżeniami (`:316-321`).

Podsieć VPN do porównań bierze się z **zastosowanego** adresu, a gdy tunelu nie ma
— z adresu statycznego w profilu (`KT/RoutingScreen.kt:68-77`); adres hosta
(`/32`) jest traktowany jak podsieć huba (`/24` dla v4, `/64` dla v6,
`KT/RouteModel.kt:323-334`).

## 4. Co znaczy „zastosowane”

Trzy różne stany, celowo rozdzielone:

| Stan | Gdzie | Znaczenie |
|---|---|---|
| zapisane w profilu | tekst CFG (`AndroidOptions`) | tylko intencja |
| zastosowane na interfejsie | `AppliedRoutes.Snapshot` (`KT/VpnEngine.kt:824-838`) | prefiks przeszły `addRoute`, DNS przeszły `addDnsServer`, adresy przeszły `addAddress` |
| „ta trasa jest zastosowana” | `RouteApplied.status` (`KT/RouteModel.kt:423-446`) | snapshot istnieje, **zgadza się z profilem** (`matches`, `:450-456`) i prefiks jest w odpowiedniej liście |

Reguły, które z tego wynikają:

- Zmiana profilu przy działającym tunelu **unieważnia** oznaczenia: `matches`
  porównuje wszystkie pola tras, więc każda różnica daje „niezastosowane”
  (i ekran to mówi, `KT/RoutingScreen.kt:265-292`).
- Snapshot jest kasowany przy stopie, `onDestroy` i wyjściu workera
  (`KT/VpnEngine.kt:133,187,380`) — po restarcie procesu nic nie jest
  „zastosowane”, dopóki nie wstanie nowy interfejs.
- `reused` w snapshocie mówi, czy interfejs przeżył reconnect; ekran
  diagnostyczny pokazuje to wprost (`KT/DiagnosticsScreen.kt:302-305`).

**Dowód end-to-end z urządzenia (2026-11-27, emulator API 34 x86_64, serwer
5.02.5192, SecureNAT):**

| Scenariusz | Wynik |
|---|---|
| eksport CFG z aplikacji, kopia z `RoutesMode4 manual` + `ManualRoutes4 192.168.30.0/24`, import przez aplikację | w jądrze **tylko** `192.168.30.0/24 dev tun0` (bez trasy domyślnej), `ping 192.168.30.1` przez tunel OK — split tunnel naprawdę zastosowany |
| ekran tras po powyższym | `Applied in the running VPN: 1 of 1 route(s)`; po zmianie trybu bez reconnectu `0 of 1` |
| „Full tunnel” w UI → `Save routes` → reconnect | **65** wpisów tras na `tun0` (default route dzielony wokół bypassów), ruch przez tunel |
| import | utworzył profil `p2` (`p1`/`p2` w `profiles.xml`) — ścieżka CFG→profil→połączenie działa |

Czego ten dowód nie obejmuje: trybów Manual i Mixed (nieprzełączane na żywym
tunelu), walidacji CIDR i sekcji „Route checks” w UI (nieklikane) — patrz
`PROJECT_STATUS.md` §2.

## 5. Wykluczenie transportu — dlaczego nie `protect()`

- `VpnService.protect()` **nie jest wołane nigdzie** w kodzie aplikacji (brak
  trafień); własny pakiet jest **w** tunelu, bo tak wymagają probe'y monitoringu
  i DNS.
- Pętla routingu jest wyłamana inaczej: adresy serwera (`Hostname` profilu) są
  odejmowane od tras (`KT/VpnEngine.kt:626-635`), więc gniazdo TLS wychodzi
  siecią bazową, a reszta ruchu aplikacji idzie przez tunel.
- Konsekwencje do zapamiętania przy zmianach:
  - jeśli serwer ma wiele adresów (CDN, round-robin), wykluczane są **wszystkie**
    zwrócone przez resolver w chwili budowy interfejsu; zmiana DNS/odpowiedzi
    wymaga przebudowy;
  - jeśli `Hostname` jest nazwą, której w chwili `establish()` nie da się
    rozwiązać, transport **nie** jest wykluczony — sesja zwykle padnie i wróci
    przez backoff;
  - dodanie nowego gniazda po stronie aplikacji (np. UDP acceleration, własny
    resolver) wymaga dopisania jego endpointu do bypassów.

## 6. Pułapka reconnectu (to, co najczęściej myli)

Trasy i DNS są instalowane **tylko** przy `Builder.establish()`. Zmiana na żywo
nie jest możliwa — API `VpnService` tworzy niezmienny interfejs.

- Ekran tras mówi to wprost: „Routes are installed when the VPN interface is
  built: while connected, disconnect and connect again for a change to take
  effect.” (`KT/RoutingScreen.kt:210-213`).
- Dopiero po naprawie przewijania korzenia ekranu (`fillMaxSize()` +
  `verticalScroll`, `KT/RoutingScreen.kt:85-86`) przycisk „Save routes” i sekcja
  „Route checks” są w ogóle osiągalne — wcześniej były poza widokiem.
- Jeśli przy reconnect **nic się nie zmieniło** (ten sam odcisk wejść Buildera,
  `ifaceFingerprint`, `KT/VpnEngine.kt:487-498`), interfejs jest **zachowany**
  wraz z trasami — i to jest szybka ścieżka reconnectu.
- Jeśli zmieniło się cokolwiek z tras, DNS, filtra aplikacji, adresów lub MTU —
  odcisk się różni, powstaje nowy interfejs (`:645-649`), a Android traktuje to
  jak zmianę sieci (gniazda innych aplikacji mogą zostać zerwane).
- Po zmianie profilu w trakcie połączenia snapshot nie pasuje do profilu, więc
  ekran nie twierdzi, że trasy są zastosowane — to celowe (`ROUTING.md` §4).
