# ARCHITECTURE — klient SoftEther VPN dla Androida

Opis warstw, przepływów i reguł obowiązujących w kodzie drzewa
`D:\Deepseekapp\softetherapp\SoftEtherVPN` (HEAD `790cad9` + niezacommitowane
rozszerzenie aplikacji). Każda teza ma odwołanie `plik:linia`; ścieżki skrócone:

- `KT/` = `SoftEtherVPN-Android/app/src/main/java/org/softether/android/`
- `CPP/` = `SoftEtherVPN-Android/app/src/main/cpp/`
- `CEDAR/` = `src/Cedar/`

Stan dowodowy (co sprawdzono na urządzeniu, a co tylko skompilowano) jest w
`PROJECT_STATUS.md`; ten dokument opisuje **mechanikę**, nie status testów.

---

## 1. Warstwy

```
┌────────────────────────────────────────────────────────────────────────────┐
│ UI (Compose, proces aplikacji)                                             │
│  MainActivity.kt        Home + nawigacja (Screen: Home/Config/Routing/      │
│                         Monitoring/Diagnostics, KT/MainActivity.kt:59)     │
│  Settings.kt            ekran konfiguracji profilu                         │
│  RoutingScreen.kt       trasy (5 trybów)                                   │
│  MonitoringScreen.kt    hosty, edytor, ustawienia, detal                   │
│  DiagnosticsScreen.kt   stan silnika, interfejsu, DNS, logów               │
│  Dialogs.kt / CertificateSection.kt / MonitorSparkline.kt                  │
└───────────────▲───────────────────────────────────────────┬────────────────┘
                │ mutableStateOf / StateFlow / poll 500 ms   │ akcje użytkownika
┌───────────────┴───────────────────────────────────────────▼────────────────┐
│ Stan i logika aplikacji                                                    │
│  AppViewModel.kt    profile, formularz CFG, per-app, poll statusu          │
│  RouteModel.kt      tryby tras, walidacja CIDR, konflikty, „zastosowano"    │
│  MonitorEngine.kt   MonitorCore (scheduler + histereza), MonitorStore      │
│  AppliedRoutes.kt   snapshot tego, co realnie weszło do interfejsu         │
│  LogRing.kt         pierścień logów w pamięci (600 wpisów)                 │
└───────────────▲───────────────────────────────────────────┬────────────────┘
                │ pola @Volatile (SeNative)                  │ Intent / startForegroundService
┌───────────────┴───────────────────────────────────────────▼────────────────┐
│ VpnService (jeden, `VpnEngine`, ten sam proces)                            │
│  KT/VpnEngine.kt:15   workerLoop → establishSession → Builder → nativeSetTunFd │
│  KT/VpnNotifier.kt    kanał `vpn` + broadcastState                          │
│  KT/SeTileService.kt  kafelek QS (poll 500 ms)                              │
│  KT/VpnWidgetProvider.kt widget 1×1 (token per widget)                      │
└───────────────▲───────────────────────────────────────────┬────────────────┘
                │ JNI (libsoftether.so)                      │ fd TUN
┌───────────────┴───────────────────────────────────────────▼────────────────┐
│ JNI shim  CPP/se_jni.c (1488 l.), CPP/se_cfg.c (495 l.), CPP/se_ping.c (247 l.)│
└───────────────▲───────────────────────────────────────────┬────────────────┘
                │ API Cedar/Mayaqua                          │ VLanAndroid
┌───────────────┴───────────────────────────────────────────▼────────────────┐
│ Rdzeń SoftEther (upstream, bez zmian w tym zadaniu)                        │
│  CEDAR/Client.c, Session.c, Protocol.c, IPC.c                              │
│  CEDAR/VLanAndroid.c — PACKET_ADAPTER L2↔L3 na TUN                        │
│  src/Mayaqua — pamięć, wątki, CFG, krypto (OpenSSL/libsodium)              │
└───────────────▲───────────────────────────────────────────┬────────────────┘
                │                                            │ read()/write() + poll()
┌───────────────┴────────────────────────────────────────────▼───────────────┐
│ tun0 (L3, MTU 1500) — cały I/O wykonuje wyłącznie wątek natywny            │
└────────────────────────────────────────────────────────────────────────────┘
```

Zasada: **Kotlin nie dotyka deskryptora TUN** i nie robi I/O na fd; jedyne
przejście to `nativeSetTunFd(h, tun.fd)` (`KT/VpnEngine.kt:811`). Drugi kierunek —
statusy, adresy, trasy — idzie wyłącznie przez gettery JNI serializowane mutexem
`g_lock` (`CPP/se_jni.c:47`).

---

## 2. Przepływ połączenia (Connect)

1. **UI** — `Connect` (`KT/MainActivity.kt:301-312`) woła `vm.savePrefs()`, potem
   `VpnService.prepare()`; brak zgody → systemowy dialog, po `RESULT_OK`
   `startVpn(...)` (`KT/MainActivity.kt:137-143`). Intent: `ACTION_CONNECT` +
   `EXTRA_CFG` (tekst CFG) + `EXTRA_PROFILE` (`KT/MainActivity.kt:69-75`).
2. **Usługa** — `onStartCommand` (`KT/VpnEngine.kt:104-164`): `startForeground`
   z kanałem `vpn` (`:108`, `KT/VpnNotifier.kt:19-26`), zapis `pendingCfg` i
   `SeNative.activeProfileId`, start wątku roboczego `workerMain` (`:120`).
3. **Wątek roboczy** — `WakeLock` PARTIAL (`:352-356`), pętla `workerLoop`
   (`:403-462`), budżet prób z profilu (`parseRetryParams`, `:239-324`).
4. **Sesja natywna** — `establishSession` (`:500`): `prepareAssets` (ekstrakcja
   `hamcore.se2` z APK do `filesDir`, `:895-904`), `nativeSetPaths`, `initOnce`
   (`KT/SeNative.kt:48-55` — `nativeInit` + seed CA z Androidowego trust store),
   `nativeConnect(cfg, reuseIface)` (`:529` → `CPP/se_jni.c:568-834`).
   `reuseIface` jest wyliczane **przed** dialem z cache'owanych odpowiedzi huba
   (`:525-527`), bo to ta sama decyzja, co późniejsze „zostaw stary interfejs”.
5. **Polling fazy** — pętla `nativeGetStatus` / `nativeGetStatusText` co 200 ms
   (`:539-567`); tekst faz pochodzi z `GetStatusText` (`CPP/se_jni.c:376-463`:
   „Negotiating…” / „Authenticating…” / „Applying IPv4 configuration…” /
   „Applying IPv4/IPv6 configuration (DHCP and router advertisement)…” /
   „Connected.”). Timeout 90 s, resetowany przy każdej zmianie tekstu fazy
   (`:559`, `CONNECT_TIMEOUT_MS` `:25`).
6. **Adresacja z huba** — `nativeGetIPv4Info` (`CPP/se_jni.c:1033-1149`) zwraca
   `[ip, maska, brama, dns1, dns2, trasy option-121 „dest/plen@gw;…”]`;
   `nativeGetIPv6Config` (`:1156-1237`) zwraca `[adres, prefixlen, router,
   prefiks routowany, dns]`. Kompletne odpowiedzi są cache'owane w Kotlinie
   (`lastInfo4`/`lastV6`, `:578-579`) — jeśli DHCP/RA nie odpowie w tej sesji,
   poprzednia odpowiedź huba jest użyta ponownie (`:582-607`).
7. **Interfejs** — `VpnService.Builder()` (`:650-769`): `setSession`,
   `setBlocking(true)`, `setMtu(1500)`, filtr per-app, adresy, trasy (default
   dzielony wokół bypassów, option 121, manualne), serwery DNS, `establish()`.
8. **Przekazanie fd** — `nativeSetTunFd(h, tun.fd)` (`:811`); natywka ustawia
   `O_NONBLOCK` i drenuje zastane pakiety (`CEDAR/VLanAndroid.c:1146-1193`).
9. **Publikacja stanu** — `SeNative.negotiatedIp` (`:810`), snapshot
   `AppliedRoutes.current` (`:824-838`), wpis w `LogRing` (`:839-841`),
   `MonitorEngine.onVpnConnected(this)` (`:844`), notyfikacja „Connected”
   (`:846`).
10. **Czas życia sesji** — pętla `nativeGetStatus == STATUS_DISCONNECTED`
    co 500 ms (`:850-853`); przy zejściu: `nativeDisconnect`, decyzja
    o zachowaniu/porzuceniu interfejsu (`:855-892`), powrót do `workerLoop`.
11. **Reconnect** — `Outcome.Down` → backoff 5 s → 30 s, reset po sesji dłuższej
    niż 10 s (`:424-434`, stałe `:23-32`); `Outcome.Failed` → budżet
    `NumRetry`/`RetryInterval` z profilu (`:435-451`), a bez sieci — backoff
    bez zużywania prób (`:436-439`).
12. **Zamknięcie** — jedno wyjście w `finally` (`:362-383`): disconnect,
    `closeKeptTun`, wyzerowanie pól `SeNative`, `AppliedRoutes.clear()`,
    `MonitorEngine.onVpnLost(this)`.

Reguła: **żaden inny komponent nie wywołuje `nativeConnect`** — dlatego polityka
ponowień jest w jednym miejscu (`workerLoop`), a `CPP/se_jni.c:689` zeruje
`NumRetry` w sesji C (dokładnie jedna próba na sesję).

---

## 3. Snapshot zastosowanych tras — `AppliedRoutes`

`KT/AppliedRoutes.kt:7-33`: `object` z `@Volatile var current: Snapshot?`.

| Pole snapshotu | Źródło |
|---|---|
| `profileId` | `SeNative.activeProfileId` (`KT/VpnEngine.kt:825`) |
| `addresses` | adresy podane do `Builder.addAddress` (`:817-823`) |
| `dns` | serwery faktycznie dodane `addDnsServer` (`:730-739`, `:758-767`) |
| `routedV4/V6` | prefiksy, dla których `addRoute` się powiódł (`:698-700`) |
| `manualV4/V6`, `ignoredV4/V6` | listy z profilu po normalizacji (`:830-833`) |
| `autoV4/autoV6` | tryb automatyczny użyty przy budowie (`:834-835`) |
| `atElapsedMs` | `SystemClock.elapsedRealtime()` (`:836`) |
| `reused` | czy interfejs został zachowany z poprzedniej sesji (`:837`) |

Reguły:

- Snapshot jest **dowodem**, nie życzeniem: powstaje wyłącznie po udanym
  `establish()`; `AppliedRoutes.clear()` wołają `ACTION_STOP` (`:133`),
  `onDestroy` (`:187`) i wyjście workera (`:380`).
- „Zastosowana” trasa to taka, dla której `addRoute` nie rzucił wyjątku
  (`addRouteAddr` `:680-688`) — nie taka, która jest w profilu.
- `RouteApplied.status(...)` (`KT/RouteModel.kt:423-460`) porównuje snapshot
  z bieżącym profilem po **wszystkich** polach tras (`matches`, `:450-456`);
  niezgodność → wszystkie wiersze „niezastosowane”. To ta sama logika, którą
  widzi ekran tras (`KT/RoutingScreen.kt:68-77`, komunikat
  „Applied in the running VPN: N of M route(s)” `:278`).
- Snapshot jest w pamięci procesu, nie w prefs: po restarcie procesu trzeba
  nowego `establish()`, żeby cokolwiek nazwać zastosowanym.

---

## 4. Cykl życia monitoringu (`MonitorEngine`)

Monitorowanie **nie jest osobną usługą foreground** — żyje w procesie, który
utrzymuje usługa VPN (`KT/MonitorEngine.kt:53-55`), i jest związane z tunelem:

| Zdarzenie | Wejście | Skutek |
|---|---|---|
| tunel wstał | `MonitorEngine.onVpnConnected` (`:170-192`), wołane z `KT/VpnEngine.kt:844` | auto-start, jeśli `autoStartOnVpn` (powód `auto_vpn`, `:183`); inaczej tylko `lastReason` |
| tunel padł | `MonitorEngine.onVpnLost` (`:194-212`), wołane z `KT/VpnEngine.kt:381` | wszystkie hosty → `NO_VPN`, event `vpn_lost`, auto-stop jeśli `autoStopOnVpnLoss` — **niezależnie od tego, czy spadek zauważył scheduler** (`:199-210`) |
| start ręczny | `start()` (`:101-139`) | `CoroutineScope(SupervisorJob + IO)`, pętla `tick` co 250 ms (`TICK_MS :61`) |
| stop ręczny | `stop()` (`:141-157`) | anulowanie scope, event `stop` |
| edycja hostów | `refresh()` (`:160-166`) | ponowne wczytanie z `MonitorStore` |
| „Check now” | `checkNow()` (`:219-246`) | w kolejce schedulera; przy zatrzymanym silniku jeden natychmiastowy probe (nadal bramkowany tunelem) |
| skan podsieci | `scanSubnet()` (`:249-301`) | osobny `scanJob`, **brak wywołań z UI** (patrz `TODO.md`) |

Bramkowanie tunelem jest podwójne: pętla czyta `VpnState.connectedNow()`
(`:123`), a `MonitorCore.tick` sam woła `onVpnUp/onVpnDown` (`:497-525`).
Wynik proby, która była „w powietrzu” w chwili zerwania tunelu, jest odrzucany
(`:570-573`), żeby nie zaraportować `UP` nad `NO_VPN`.

`MonitorCore` (`:350-713`) nie zna Androida: zegar i efekty uboczne wchodzą przez
`Sink` (`:354-363`), dzięki czemu 11 testów jednostkowych (`MonitorEngineTest.kt`)
steruje nim fałszywym `Prober` i fałszywym zegarem.

Trwałość: `MonitorStore` (`KT/MonitorStore.kt:12-257`) — jeden plik
SharedPreferences `monitor` (JSON), historia eventów do 200 wpisów (`:19`),
runtime'y przeżywają restart procesu (`:124-136`).

---

## 5. Profile i magazyn CFG

```
AppViewModel.cfg (SeConfig)  ──toCfg()──►  tekst CFG ("declare root")
        ▲                                        │
        │ fromCfg()/nativeCfgParse               │ ProfileStore.putCfg
        │                                        ▼
   triady (path,type,value)              SecureStore: AES-256-GCM
        ▲                                  klucz w AndroidKeyStore
        └──── nativeCfgCompose ◄── edycja triad (RoutingScreen, Settings)
```

| Element | Plik:linia | Rola |
|---|---|---|
| `SeConfig` (model + `composeTriples`) | `KT/SeConfig.kt:66-207` | jedno źródło prawdy formularza; zapis nadpisuje tylko znane klucze |
| `applyAuth` | `KT/SeConfig.kt:212-262` | wybór `ClientAuth/AuthType` 0/1/2/3, czyszczenie nieaktualnych sekretów |
| `applyProxy` | `KT/SeConfig.kt:267-276` | zachowanie `ProxyType` profilu (0/1/3) |
| `ProfileStore` | `KT/Profiles.kt:14-128` | lista `id\tname\tc`, `cur`, `cfgText` → `SecureStore`; **nie dotyka `SeNative`** (czytane przed inicjalizacją natywki) |
| `SecureStore` | `KT/SecureStore.kt:28-239` | `v1:` + Base64(iv‖ciphertext) w prefs `profiles_secure`; migracja ze starych prefs `profiles`/`profile` (`:205-238`) |
| `ClientCertStore` | `KT/ClientCertStore.kt:21-136` | PKCS#12 → PEM w `SecureStore` (namespace `ccert`), id = SHA-256 certu |
| `PemCodec` | `KT/PemCodec.kt:13-104` | PEM↔DER, zdjęcie wrappera PKCS#8 dla `ClientAuth/ClientKey` |
| `StartupStore` | `KT/StartupStore.kt:11-58` | `autoConnectOnBoot`, `defaultProfileId`, `autoReconnect` (nieużywany przez silnik) |

Degradacja jest **głośna**: brak Keystore → zapis plaintext do starych prefs,
wpis `LogRing.e` i `ProfileStore.encryptionState() == "fallback"`
(`KT/SecureStore.kt:171-196`, `KT/Profiles.kt:57-60`, ekran w
`KT/Settings.kt:301-329`).

Backup: `android:allowBackup="false"` + `dataExtractionRules`
(`AndroidManifest.xml:16-18`, `res/xml/data_extraction_rules.xml`) — wyłączone
wszystkie `sharedpref` (cloud i device-transfer).

---

## 6. Diagnostyka

| Źródło | Plik | Co daje | Gdzie widoczne |
|---|---|---|---|
| `LogRing` | `KT/LogRing.kt:12-47`, CAP 600 (`:15`) | wpisy `(czas, poziom, tag, tekst)`, `export()` do tekstu | sekcja „Logs” + eksport przez SAF (`KT/DiagnosticsScreen.kt:670-747`, `KT/MainActivity.kt:116-128`) |
| `DnsProbe` | `KT/DnsProbe.kt:32-184` | własny klient UDP/53 (A i AAAA), resolver systemowy, resolvery aktywnej sieci | sekcja „DNS” (`:358-495`) |
| `DnsWire` | `KT/DnsProbe.kt:189-424` | kodek RFC 1035 bez socketów (13 testów) | — |
| `NativePing` / `se_ping.c` | `KT/NativePing.kt:7-59`, `CPP/se_ping.c:117-247` | ICMP echo przez ping socket (bez roota) | sekcja „Reachability” (`:554-647`) |
| `AppliedRoutes` | `KT/AppliedRoutes.kt` | trasy/DNS/adresy realnie zastosowane | sekcja „VPN interface” (`:273-306`) |
| `SeNative` pola | `KT/SeNative.kt:16-46` | handle, status, `lastError`, `negotiating`, `retryDeadlineMs`, `coreVersion` | sekcja „Engine” (`:252-270`) |

Ekran diagnostyczny odpytuje stan co 1 s na `Dispatchers.IO`
(`KT/DiagnosticsScreen.kt:133-145`); pierwsza klatka jest „tania” — tylko pola
`@Volatile` i prefs, bez wywołań natywnych (`:149-175`). Żadna wartość nie jest
stałą: ping i TCP probe wykonują realne gniazdo, DNS — realne zapytanie.

`LogRing` nie może dostać sekretów: hasła/klucze nie są logowane nigdzie
(`KT/SeConfig.kt:379-397` loguje tylko typ auth; `LogRing.kt:8-11` — kontrakt).

---

## 7. Zasady wątkowe

| Wątek | Co robi | Ograniczenie |
|---|---|---|
| Główny (UI) | Compose, `AppViewModel.poll` co 500 ms (`KT/AppViewModel.kt:98-103`) | nie może wołać `nativeConnect`/I/O; ciężkie odczyty idą przez `withContext(Dispatchers.IO)` (np. `KT/MonitoringScreen.kt:105-117`) |
| Wątek roboczy usługi | `workerMain` → `establishSession` → pętla statusu (`KT/VpnEngine.kt:350-905`) | jedyny właściciel deskryptora TUN po stronie Javy i jedyny wołający `nativeConnect` |
| Wątek natywny VLanAndroid | całe I/O na fd, `IPCProcessL3EventsEx`, DHCP keep, RS/RA (`CEDAR/VLanAndroid.c:899-1012`) | drugi wątek (`VLanIPv6GateThread`) tylko wysyła RS |
| `Dispatchers.IO` (monitoring) | scheduler `tick` co 250 ms + probe coroutines (`KT/MonitorEngine.kt:113-137`, `:275-299`) | limit współbieżności z ustawień (`concurrency`, `:509`) |
| `Dispatchers.IO` (UI) | DNS, ping, TCP, odczyt `MonitorStore`, `SeConfig.fromCfg` | każdy wynik wraca do stanu Compose, nie odwrotnie |
| Odbiorniki (widget/kafelek) | tylko odczyt pól `@Volatile` (`KT/VpnState.kt:11-18`) | zero wywołań Mayaqua w procesie odbiornika |
| JNI gettery | `g_lock` (`CPP/se_jni.c:47`) | każda nowa funkcja dotykająca `VLAN_ANDROID` musi go wziąć (wzór `nativeGetStatus`) |

`generation` (`KT/VpnEngine.kt:42`) unieważnia starą pętlę przy restarcie
połączenia bez kończenia wątku; `stopRequested` + `generation` sprawdzane
w `sleepWithWake` (`:225-237`) dają reakcję na Stop w ≤200 ms.

---

## 8. Polityka błędów i ponowień

| Sytuacja | Zachowanie | Miejsce |
|---|---|---|
| brak zgody VPN | `prepare()` zwraca Intent; bez zgody usługa nie startuje | `KT/MainActivity.kt:305-311` |
| CFG nie jest kontem SoftEther | `nativeConnect` = 0 → „Connection failed (check address, port and hub).” | `CPP/se_jni.c:630-637`, `KT/VpnEngine.kt:530-532` |
| hub nie odpowiada | teksty faz z C, timeout 90 s bez postępu → „Connection timed out.” | `KT/VpnEngine.kt:556-565` |
| brak DHCP/RA w tej sesji | użycie cache'owanej odpowiedzi huba; brak cache → błąd | `KT/VpnEngine.kt:582-607` |
| RA bez autonomous flag | IPv6 zostaje link-local, sesja żyje | `KT/VpnEngine.kt:608-619` |
| `establish()` rzucił | „Could not create the VPN interface.”, stary interfejs porzucony | `KT/VpnEngine.kt:770-782` |
| zerwanie sesji | `Outcome.Down` → backoff 5→30 s; 2 szybkie zrzuty reuse → nowy interfejs | `KT/VpnEngine.kt:424-434`, `:866-883` |
| błąd dialu | `Outcome.Failed` → `NumRetry` × `RetryInterval`, potem błąd trwały | `KT/VpnEngine.kt:435-451` |
| brak sieci | backoff bez zużywania budżetu prób | `KT/VpnEngine.kt:436-439` |
| cofnięcie zgody | `onRevoke`/`ACTION_REVOKE` → disconnect, `lastError` | `KT/VpnEngine.kt:140-149`, `:166-177` |
| restart procesu | `START_STICKY` + `intent == null` → ostatni profil | `KT/VpnEngine.kt:150-163` |

Błędy są pokazywane w trzech miejscach: pasek „Status: …” (formularz
`KT/AppViewModel.kt:124-137`), notyfikacja (`KT/VpnNotifier.kt:51-56`),
`LogRing` (`KT/VpnEngine.kt:218`). Nie ma cichego `catch` maskującego stan:
każdy `runCatching` albo raportuje do `LogRing`, albo ustawia `lastError`.

---

## 9. Gdzie co mieszka

| Obszar | Pliki |
|---|---|
| połączenie, retry, interfejs | `VpnEngine.kt`, `VpnNotifier.kt`, `SeNative.kt` |
| profile i sekrety | `Profiles.kt`, `SecureStore.kt`, `SeConfig.kt`, `StartupStore.kt` |
| routing | `RouteModel.kt`, `NetRoutes.kt`, `RoutingScreen.kt`, `AppliedRoutes.kt` |
| monitoring | `MonitorModels.kt`, `MonitorStore.kt`, `MonitorProber.kt`, `MonitorEngine.kt`, `MonitorNotifications.kt`, `MonitoringScreen.kt`, `HostEditorDialog.kt`, `HostDetailScreen.kt`, `MonitorSparkline.kt` |
| diagnostyka | `DiagnosticsScreen.kt`, `DnsProbe.kt`, `LogRing.kt`, `NativePing.kt` |
| certyfikaty | `ClientCertStore.kt`, `PemCodec.kt`, `CertificateSection.kt` |
| auto-start | `BootReceiver.kt`, `StartupStore.kt` |
| powierzchnie systemowe | `SeTileService.kt`, `VpnWidgetProvider.kt`, `VpnNotifier.kt` |
| JNI | `CPP/se_jni.c`, `CPP/se_cfg.c`, `CPP/se_ping.c` |
| rdzeń (upstream) | `src/Cedar/*`, `src/Mayaqua/*`, `src/libhamcore/*` |

---

## 10. Czego ta architektura nie ma

- **Drugiej usługi foreground** — monitoring działa w procesie usługi VPN;
  po jej śmierci nie ma scheduler-a (świadoma decyzja, patrz `ROADMAP.md`).
- **WorkManager/AlarmManager** — brak harmonogramu poza życiem procesu.
- **Własnego stosu TLS** — certyfikaty serwera weryfikuje OpenSSL w Cedar;
  Kotlin tylko podaje kotwice CA (`KT/SeNative.kt:60-71`).
- **`VpnService.protect()`** — celowo: aplikacja jest w tunelu, a transport
  wyklucza się z tras per-adres serwera (`KT/VpnEngine.kt:626-635`,
  `ROUTING.md` §5).
- **Zapisu historii sesji** — `LogRing` jest w pamięci, nie ma trwałego logu
  połączeń (patrz `TODO.md`).
