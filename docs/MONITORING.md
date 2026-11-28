# MONITORING — hosty, próby ICMP/TCP, histereza, powiadomienia

Kod: `KT/MonitorModels.kt`, `KT/MonitorStore.kt`, `KT/MonitorProber.kt`,
`KT/MonitorEngine.kt`, `KT/MonitorNotifications.kt`, `KT/MonitoringScreen.kt`,
`KT/HostEditorDialog.kt`, `KT/HostDetailScreen.kt`, `KT/MonitorSparkline.kt`,
`KT/NativePing.kt`, `CPP/se_ping.c`.

---

## 1. Wpis hosta

`MonitorHost` (`KT/MonitorModels.kt:20-36`):

| Pole | Typ / domyślna | Znaczenie | Walidacja w edytorze |
|---|---|---|---|
| `id` | `h1`, `h2`, … | nadawane przez `MonitorStore.newHostId` (najniższy wolny numer, `KT/MonitorStore.kt:63-70`) | — |
| `profileId` | `""` = każdy profil | zawężenie do profilu; host uniwersalny nie jest zawężany przy edycji (`KT/MonitoringScreen.kt:150-157`) | — |
| `name` | wymagane | etykieta w liście, powiadomieniach i logach | „Name is required” (`KT/HostEditorDialog.kt:131`) |
| `address4` | `""` | adres IPv4 (literał) | `ipv4LiteralError` |
| `address6` | `""` | adres IPv6 (literał) | `ipv6LiteralError` |
| `dnsName` | `""` | nazwa rozwiązywana w chwili sprawdzania | `dnsNameError` |
| `description` | `""` | dowolny tekst | — |
| `group` | `""` | grupowanie listy (podpowiedź z istniejących grup) | — |
| `method` | `ICMP` | `ICMP`, `TCP`, `BOTH` | — |
| `tcpPort` | `0` (edytor proponuje 443) | port dla TCP/BOTH | 1–65535, wymagany gdy metoda ≠ ICMP (`:136-138`) |
| `intervalSec` | `30` (0 = domyślna z ustawień) | interwał sprawdzania | ≥ 5 s (`:140`) |
| `timeoutMs` | `2000` | timeout jednej próby | 200–30000 ms (`:142-143`) |
| `attempts` | `3` | liczba prób w cyklu, do pierwszego sukcesu | 1–10 (`:144-145`) |
| `enabled` | `true` | wyłączony host nie jest probowany | — |
| `notifyOnChange` | `false` (edytor: `true`) | czy zmiana statusu ma dać powiadomienie | — |

Wymagany jest **co najmniej jeden** adres/nazwa (`KT/HostEditorDialog.kt:135,147-149`).

## 2. Próba ICMP — ping socket bez roota

`CPP/se_ping.c`:

1. `socket(AF_INET, SOCK_DGRAM, IPPROTO_ICMP)` (v4, `:129`) lub
   `AF_INET6/IPPROTO_ICMPV6` (v6, `:171`). To **ping socket** Linuksa: nie
   wymaga `CAP_NET_RAW`, bo zakres grup jest otwarty
   (`net.ipv4.ping_group_range = 0 2147483647` — komentarz `:4-10`), a jądro
   samo nadaje identyfikator ICMP i liczy sumę kontrolną (`:146`, `:188`).
2. `connect()` do celu (`:135`, `:177`) → `send()` → `poll()` z deadline
   (`exchange`, `:55-109`).
3. Odpowiedź jest akceptowana tylko gdy typ się zgadza **i** 8-bajtowy token
   w payloadzie jest ten sam, co wysłany (`:100-105`) — czyli obca odpowiedź
   (np. innego procesu) jest ignorowana, nie liczona jako RTT.
4. RTT liczone `CLOCK_MONOTONIC` (`now_ms`, `:47-52`), zwracane w ms.

Kody zwrotne (`KT/NativePing.kt:8-12`, `CPP/se_ping.c:12-19`):

| Kod | Znaczenie | Wpływ na status |
|---|---|---|
| `>= 0` | RTT w ms | sukces |
| `-1` | timeout | porażka |
| `-2` | zły adres / zła rodzina | porażka (błąd konfiguracji) |
| `-3` | `socket()` odmówił (`EACCES`/`EPERM`) — brak uprawnienia ping-socket | **`ICMP_BLOCKED`**, nie „down” |
| `-4` | `connect()`/`send()` nie powiodło się | porażka |
| `-5` | `recv()`/`poll()` nie powiodło się | porażka |

Szczegół błędu (`strerror`) jest dostępny przez `nativeLastError()`
(`CPP/se_ping.c:230-235`) i dopisywany do komunikatu proby
(`KT/MonitorProber.kt:57-58`). `NativePing.supported()` (`:44`) otwiera i zamyka
gniazdo testowe — to ono odpowiada za wiersz „ICMP socket: available” na ekranie
diagnostyki (`KT/DiagnosticsScreen.kt:554-565`).

## 3. Próba TCP i tryb `BOTH`

- `TCP`: `Socket.connect(InetSocketAddress(addr, port), timeout)`, RTT z
  `System.nanoTime()` (`KT/MonitorProber.kt:95-104`).
- `BOTH`: najpierw ICMP na wszystkich celach; jeśli żaden nie odpowie, próba TCP
  na tym samym zestawie (`:50-79`).
- Brak portu przy `TCP`/`BOTH` → błąd „no TCP port configured”, nie wyjątek
  (`:69-71`).
- Jeśli ICMP zwrócił `NO_PERMISSION`, wynik jest oznaczany markerem
  `ProbeErrors.icmpBlocked` (`:14-19`) i **przetrwa** połączenie komunikatów
  ICMP+TCP (`:82-92`), żeby silnik mógł ustawić `ICMP_BLOCKED` zamiast kłamać
  „down”.

Kolejność celów (`targets`, `:111-144`): `address4` → `dnsName` (wszystkie
odpowiedzi, każda logowana do `LogRing`) → `address6`. Literał jest użyty tak,
jak wpisany; literówka jest raportowana jako zły adres, nie „rozwiązywana” gdzie
indziej.

**Żadne gniazdo proby nie jest `protect()`-owane** (`:21-25`) — próba ma iść
trasą urządzenia, więc host za tunelem jest osiągalny tylko przez tunel. To jest
sens wyniku monitoringu.

## 4. Histereza i statusy

Statusy: `UNKNOWN`, `CHECKING`, `UP`, `DOWN`, `NO_VPN`, `ERROR`, `ICMP_BLOCKED`
(`KT/MonitorModels.kt:18`). Przejścia (`nextStatus`, `KT/MonitorEngine.kt:651-666`):

| Wejście | Warunek | Wynik |
|---|---|---|
| sukces | `consecutiveOks + 1 >= recoverThreshold` (domyślnie 1) | `UP` |
| sukces | próg nieosiągnięty, poprzednio `UNKNOWN`/`NO_VPN` | `CHECKING` |
| sukces | próg nieosiągnięty, inny stan | stan bez zmian |
| porażka | `consecutiveFails + 1 >= failThreshold` (domyślnie 2) | `DOWN` |
| porażka | próg nieosiągnięty, poprzednio `UNKNOWN`/`NO_VPN` | `CHECKING` |
| porażka | próg nieosiągnięty, inny stan | stan bez zmian |
| dowolna porażka z `NO_PERMISSION` | natychmiast | `ICMP_BLOCKED` |

`ERROR` jest zarezerwowany na błędy konfiguracji (brak adresu/portu) i nie jest
ustawiany przez `nextStatus` — prober zwraca wtedy porażkę z opisem, więc host
dojdzie do `DOWN` z czytelnym `lastError`. To warto wiedzieć, czytając UI.

## 5. Statystyki

`applyCycle` (`KT/MonitorEngine.kt:577-649`):

| Metryka | Reguła |
|---|---|
| `lastRttMs` | RTT ostatniego **sukcesu**; porażka go nie zeruje (`:592`) |
| `minRttMs`/`maxRttMs`/`avgRttMs` | okno **16** ostatnich udanych pomiarów (`RTT_WINDOW`, `:368`), `avg` = średnia z okna (`:583-591`) |
| `successCount`/`failCount` | liczniki narastające; po przekroczeniu 1000 oba są połowione (zachowanie proporcji, `:594-599`, `COUNTER_CAP` `:370`) |
| `lossPct` | `failCount * 100 / (successCount + failCount)`, całkowite (`:600-601`) |
| `lastCheckAt`, `lastChangeAt` | czas ostatniego cyklu / ostatniej zmiany statusu |
| `lastError` | pusty przy sukcesie, inaczej opis proby (`:617`) |
| `consecutiveFails`/`consecutiveOks` | sterują histerezą |

Historia na wykresie (`KT/HostDetailScreen.kt:49-63`, `KT/MonitorSparkline.kt`)
jest odtwarzana z **eventów** zawierających zmierzony RTT („… is up — 12 ms
(ICMP)”). Event bez liczby (porażka, zmiana stanu bez pomiaru) daje **przerwę**
w linii, nie zmyśloną wartość (`MonitorSparkline.kt:19-22`).

## 6. Zdarzenia, powiadomienia, trwałość

Rodzaje eventów (`KT/MonitorEngine.kt:21-27`): `up`, `down`, `icmp_blocked`,
`vpn_lost`, `vpn_resumed`, `start`, `stop`.

- Eventy trafiają do `StateFlow` (`:327-334`) i do `MonitorStore.appendEvent`
  (`KT/MonitorStore.kt:140-149`); limit **200** wpisów w pamięci
  (`EVENT_CAP`, `KT/MonitorEngine.kt:371`) i **200** w prefs (`HISTORY_CAP`,
  `KT/MonitorStore.kt:19`).
- Runtime'y (`HostRuntime`) są zapisywane przy każdej zmianie
  (`publishRuntimes`, `:321-325`) i odtwarzane po restarcie procesu
  (`hydrate`, `:391-393`), żeby UI nie zaczynał od „nigdy nie sprawdzany”.

Powiadomienia (`KT/MonitorNotifications.kt`):

| Warunek | Efekt |
|---|---|
| `MonitorSettings.notify` **i** `host.notifyOnChange` | powiadomienie o zmianie statusu hosta (`:32-50`), id = `1000 + hash(id) & 0xFF` — jeden wiersz na host |
| zmiana statusu na `DOWN`/`UP`/`ICMP_BLOCKED` | tytuł = etykieta hosta, treść = stan + RTT/strata/błąd |
| event `vpn_lost` przy `notify` | jedno powiadomienie „Host monitoring paused” (id 3, `:52-60`) |
| brak `POST_NOTIFICATIONS` | `SecurityException` połknięty; stan i tak jest w `StateFlow` (`:62-73`) |

Kanał: `monitor`, ważność `IMPORTANCE_DEFAULT` (`:21-30`). Powiadomienia **nie
były wywołane na urządzeniu** (`PROJECT_STATUS.md` §3).

## 7. Związek z tunelem

| Zdarzenie | Kod | Skutek |
|---|---|---|
| tunel wstał (`establishSession` po `AppliedRoutes`) | `KT/VpnEngine.kt:842-845` → `MonitorEngine.onVpnConnected` (`KT/MonitorEngine.kt:170-192`) | auto-start przy `autoStartOnVpn` (powód `auto_vpn`, `:183`); inaczej `lastReason="vpn_connected"` (`:186`) |
| tunel padł (wyjście workera) | `KT/VpnEngine.kt:381` → `onVpnLost` (`:194-212`) | hosty → `NO_VPN` (statystyki zachowane), event `vpn_lost`, **auto-stop niezależny od tego, kto zauważył zerwanie** (`:199-210`) |
| brak tunelu w trakcie pracy | `tick` czyta `VpnState.connectedNow()` (`:123`, `KT/VpnState.kt:11-12`) | `onVpnDown`, zero prob |
| probe w powietrzu w chwili zerwania | `runCycle` (`:570-573`) | wynik odrzucony („probe result dropped (tunnel is down)”), żeby nie zaraportować `UP` nad `NO_VPN` |
| „Check now” przy zatrzymanym silniku | `checkNow` (`:219-246`) | jeden natychmiastowy probe, ale tylko gdy tunel w górze |

Monitoring **nie ma własnej usługi foreground** — działa w procesie usługi VPN
(`:53-55`). Po zabiciu procesu nie ma probe'ów, dopóki VPN nie wstanie ponownie.

**Naprawiony defekt (znaleziony na urządzeniu):** wcześniej `onVpnLost`
kończyło się wcześnie, gdy scheduler sam zauważył spadek — wtedy `autoStopOnVpnLoss`
nigdy nie zadziałał. Teraz decyzja o stopie jest podejmowana zawsze
(`KT/MonitorEngine.kt:199-210`), a log rozróżnia oba przypadki:
`vpn lost: probing paused, statuses set to NO_VPN` vs
`vpn lost: probing already paused by the scheduler`.

## 8. Scheduler i limity

- Pętla: `delay(250)` ms (`TICK_MS`, `:61`), każdy przebieg `MonitorCore.tick`
  (`:497-525`) uruchamia probe dla hostów, którym minął interwał.
- Współbieżność: `MonitorSettings.concurrency` (domyślnie 4, walidacja 1–16 w UI,
  `KT/MonitoringScreen.kt:640`); nadmiar czeka.
- Hosty filtrowane po `enabled` i po profilu: `profileId` pusty = wszędzie,
  ustawiony = tylko gdy `SeNative.activeProfileId` się zgadza (`:672-673`).
- Proby idą w `CoroutineScope(SupervisorJob + Dispatchers.IO)` (`:113`), a błąd
  przebiegu jest logowany, nie wywala pętli (`:129-133`).

**Skan podsieci** (`scanSubnet`, `:249-301`) — zaimplementowany, ale **nie podłączony
do żadnego UI** (brak wywołań poza tym plikiem):

| Parametr | Wartość |
|---|---|
| dopuszczalny CIDR | IPv4 `/8`…`/30` (`parseCidrTargets`, `:36-51`) |
| adresy sieci/broadcast | pomijane (`usable = 2^(32-bits) - 2`) |
| limit celów | `maxHosts` (domyślnie 256) |
| metoda | ICMP/TCP/BOTH; dla TCP/BOTH port **443** (`SCAN_TCP_PORT`, `:64`), bo sygnatura skanu nie ma portu |
| równoległość | `settings.concurrency` |
| bramka | tunel musi być w górze (`:266-269`) |
| anulowanie | `cancelScan()` (`:303-306`) |

## 9. Ustawienia monitoringu

`MonitorSettings` (`KT/MonitorModels.kt:38-48`), edytowane w arkuszu
(`KT/MonitoringScreen.kt:613-738`), walidacja: interwał ≥5 s, timeout
200–30000 ms, próby 1–10, współbieżność 1–16, progi 1–20 (`:637-645`).

| Klucz | Domyślnie | Rola |
|---|---|---|
| `defaultIntervalSec` | 30 | dla hostów z `intervalSec = 0` |
| `defaultTimeoutMs` | 2000 | dla hostów z `timeoutMs = 0` |
| `defaultAttempts` | 3 | dla hostów z `attempts = 0` |
| `concurrency` | 4 | limit równoległych prob |
| `failThreshold` | 2 | ile porażek do `DOWN` |
| `recoverThreshold` | 1 | ile sukcesów do `UP` |
| `autoStartOnVpn` | true | start przy wstaniu tunelu |
| `autoStopOnVpnLoss` | true | stop przy zerwaniu tunelu |
| `notify` | true | globalny wyłącznik powiadomień |

## 10. Filtry listy i znany brak

Filtry (`KT/MonitoringScreen.kt:67-82`): `All`, `Up`, `Down`, `Unknown`.
Bucket „Unknown” to **wszystko, co nie jest `UP`/`DOWN`** (`:80`), czyli
`UNKNOWN`, `CHECKING`, `NO_VPN`, `ERROR`, `ICMP_BLOCKED`. Wiersze listy pokazują
jednak status dokładny (`statusLabel`, `:816-827`; `StatusChip` `:836-852`).

Znany brak: po zerwaniu tunelu hosty lądują w koszyku „Unknown”, mimo że są
w stanie `NO_VPN` — brak dedykowanego chipa „No VPN”. Propozycja w `TODO.md`
(poz. 13).

## 11. Dowód z urządzenia (2026-11-27, emulator API 34 x86_64)

Tunel do serwera 5.02.5192 (SecureNAT, TLS):

- **ICMP działa bez roota na testowanym emulatorze** — diagnostyka pokazała
  „ICMP socket: available”, a natywny probe do `192.168.30.1` (brama SecureNAT,
  osiągalna tylko przez tunel) zwrócił `answered in 160 ms`, **z procesu
  aplikacji**, czyli aplikacja jest wewnątrz interfejsu VPN;
- host monitorowany po ICMP: `Up`, `last 103 ms`, `loss 0 %`;
- host TCP:53: `Down` z powodem `connect failed` (realny wynik negatywny — port
  zamknięty na bramie);
- filtry listy: `All 2 / Up 1 / Down 1 / Unknown 0`;
- **cykl życia**: po połączeniu ekran pokazuje „Auto-started when the VPN
  connected” (powód `auto_vpn`); po rozłączeniu silnik loguje
  `vpn lost: probing already paused by the scheduler` i `stop: vpn_lost`, hosty
  przechodzą w „No VPN”, wyniki prob w locie są odrzucane
  (`probe result dropped (tunnel is down)`), a statystyki zostają.

Nie sprawdzono: powiadomień, edytora hosta, wykresu, skanu podsieci, IPv6
(serwer bez IPv6) — patrz `PROJECT_STATUS.md` §3.
