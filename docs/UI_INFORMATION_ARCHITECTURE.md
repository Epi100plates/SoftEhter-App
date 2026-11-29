# Architektura informacji — SoftEther VPN Android (redesign)

Data: 2026-11-29. Dokument opisuje docelową strukturę ekranów, przejścia i
właścicieli stanu. Obowiązuje implementację w `app/src/main/java/org/softether/android/ui/`.

---

## 1. Zasady

- **Cztery obszary główne** — Połączenie, Monitoring, Routing, Profile — w dolnej
  nawigacji. Bez piątej pozycji „Więcej”.
- **Jeden ekran = jedno zadanie.** Ekran połączenia nie jest formularzem
  konfiguracji; profil edytuje się w edytorze profilu.
- **Diagnostyka i ustawienia** to akcje paska aplikacji (ikona) na ekranie
  połączenia oraz logiczne wejścia z monitoringu (ustawienia monitoringu) i
  profilu (routing).
- **Drugi poziom** to pełnoekranowe ekrany z paskiem wstecz; nie ma zagnieżdżonych
  „kart w kartach”. Wyjątki: arkusze (bottom sheet) tylko dla krótkich potwierdzeń
  i menu kontekstowych.
- **Stan**: źródłem prawdy są istniejące magazyny (`ProfileStore`, `SecureStore`,
  `MonitorStore`, `StartupStore`, `SeNative`, `AppliedRoutes`, `LogRing`). UI nie
  duplikuje danych trwałych; trzyma tylko stan ekranu i szkic formularza.
- **Back**: drugi poziom → poprzedni ekran; karta główna → ekran Połączenia
  (jeśli nie jest bieżący), inaczej system. Niezapisany formularz pyta o
  potwierdzenie przed wyjściem.
- **Zachowanie stanu**: przełączanie kart zachowuje stan przez
  `SaveableStateHolder` (scroll, filtry, rozwinięcia). Ekrany drugiego poziomu
  są odtwarzane od stanu startowego (dane z magazynu).

---

## 2. Mapa nawigacji

```
[Bottom navigation]
├── Connection  (root)
│   ├── Diagnostics            (top bar action)
│   ├── Settings               (top bar action)
│   │   ├── Monitoring settings (z sekcji Monitoring)
│   │   ├── Diagnostics
│   │   └── About
│   └── Profile editor         (tap na nazwę profilu → bottom sheet → „Edit profile”)
├── Monitoring  (root)
│   ├── Monitoring settings    (top bar action)
│   ├── Host detail            (tap wiersza)
│   │   └── Host editor        (action „Edit”)
│   └── Host editor (new)      (top bar action „+”)
├── Routing     (root)
│   ├── Add route (dialog)
│   ├── Edit route (dialog)
│   └── Diagnostics            (link „Open diagnostics”)
└── Profiles    (root)
    ├── Profile editor (new / edit)
    │   └── Routing            (z edytora: „Open routing” dla bieżącego profilu)
    └── Import CFG (system picker)
```

Głębokość: maksymalnie 3 poziomy (karta → ekran → dialog). Żadna codzienna
czynność nie wymaga więcej niż dwóch przejść.

---

## 3. Ekrany

### 3.1 Connection (karta)

Cel: w 2 sekundy odpowiedzieć „czy jestem połączony, z czym i co się dzieje”.

Kolejność treści:
1. Pasek: tytuł „Connection”, akcje: Diagnostyka, Ustawienia.
2. Nagłówek profilu: nazwa bieżącego profilu + `chevron` → arkusz wyboru profilu
   (lista + „Manage profiles” → karta Profile).
3. Blok stanu: overline `STATUS`, wskaźnik + nazwa stanu (Disconnected /
   Connecting / Reconnecting / Connected / Error), jedna linia kontekstu
   (serwer · hub lub komunikat błędu).
4. Jedna akcja główna: Connect / Cancel / Disconnect.
5. Sekcja `TUNNEL`: IPv4, IPv6, DNS, Interfejs, Czas połączenia.
6. Sekcja `TRAFFIC`: wysłane, odebrane, prędkość ↑/↓, z podpisem źródła.
7. Sekcja `DIAGNOSTICS`: wiersz „Open diagnostics”, ostatni błąd (jeśli jest).

Stany: brak profilu (teoretycznie niemożliwy — magazyn zawsze ma profil
domyślny), rozłączony, łączenie, ponowne łączenie z odliczaniem, połączony,
błąd, brak sieci bazowej.

### 3.2 Monitoring (karta)

1. Pasek: „Host monitoring”, akcje: ustawienia monitoringu, „+”.
2. Pasek statusu: dostępność VPN i monitoring (dwie pary kropka + etykieta),
   podsumowanie `n up · n down · n unknown`, przyciski Start/Stop i
   „Check all”.
3. Filtry: segmented `All / Up / Down / Unknown` z licznikami.
4. Lista pogrupowana (grupa → wiersze), wiersz: kropka statusu, nazwa, adres
   (mono), RTT (mono, prawa strona), „checked …”; separator linią.
5. Stany: brak hostów → pusty stan z akcją „Add host”; monitoring zatrzymany →
   banner z akcją; VPN wyłączony → banner informacyjny; błąd magazynu →
   komunikat + „Retry”; filtr pusty → krótki komunikat.

### 3.3 Host detail (drugi poziom)

Pasek: wstecz, nazwa hosta, akcje: edytuj, menu (sprawdź teraz, duplikuj,
usuń). Treść: status + „Check now”; metryki (ostatnie/średnie/min/max/loss/
liczniki) w siatce; wykres historii opóźnień (istniejący `LatencySparkline` z
nowymi kolorami); konfiguracja jako wiersze; ostatnie zdarzenia z czasem.

### 3.4 Host editor (drugi poziom)

Pola podstawowe: nazwa, adres IPv4, IPv6, nazwa DNS (co najmniej jedno).
Metoda: ICMP / TCP / obie. Sekcja „Advanced” (rozwijana): port TCP, interwał,
timeout, próby, grupa, opis, powiadomienia, włączony. Sticky pasek „Save”.
Walidacja przy polu, błąd blokuje zapis; przy próbie zapisu pokazuje podsumowanie.

### 3.5 Routing (karta)

1. Pasek: „Routing”, podtytuł: profil; akcja: diagnostyka.
2. `MODE`: lista pięciu trybów jako wiersze wyboru (radio), pod listą opis
   wybranego trybu (jeden akapit, nie pod każdym).
3. `STATUS`: stan zastosowania (applied n z m / oczekuje na ponowne połączenie /
   brak VPN), kolor + tekst.
4. `ROUTES`: przełącznik rodzin, lista tras: CIDR (mono), etykieta/opis,
   status (Applied / Not applied / Bypassed), switch, menu (edytuj/usuń).
5. `AUTOMATIC ROUTES`: podsumowanie auto IPv4/IPv6, liczba prefiksów, bypass.
6. `CHECKS`: konflikty i ostrzeżenia z ikoną ważności.
7. Sticky pasek: „Save routes” + „Discard”, widoczny tylko przy zmianach;
   wyjście z niezapisanymi zmianami wymaga potwierdzenia.

### 3.6 Profiles (karta)

Pasek: „Profiles”, akcje: import, „+”. Lista profili: nazwa, `server:port`,
hub, znacznik „Default”, znacznik aktywnego połączenia. Menu wiersza: edytuj,
duplikuj, eksportuj CFG, ustaw domyślny, przesuń, usuń. Pusty stan: „Add
profile”. Usuwanie z potwierdzeniem; ostatni profil nie może zniknąć
(zastępowany domyślnym).

### 3.7 Profile editor (drugi poziom)

Pasek: wstecz (z potwierdzeniem przy zmianach), tytuł, „Save”. Sekcje:
`CONNECTION` (nazwa, serwer, port, hub, użytkownik, hasło), `AUTHENTICATION`
(hasło / certyfikat — istniejący `CertificateSection`), `NETWORK` (IPv4, IPv6,
DNS), `ROUTING` (tryb + „Open routing”, informacja, że trasy stosuje się przy
połączeniu), `ADVANCED` (proxy, szyfrowanie, kompresja, weryfikacja certyfikatu,
MAC, per-app routing), `RAW CFG` (rozwijane pole tekstowe, ładowanie domyślnego).
Zapis jawny; po zapisie bieżący profil odświeżony w `AppViewModel`.

### 3.8 Settings (drugi poziom)

Sekcje: `CONNECTION` (auto-reconnect, połącz przy starcie, profil domyślny),
`BACKGROUND` (optymalizacja baterii), `MONITORING` (przejście do ustawień
monitoringu), `SECURITY` (stan szyfrowania, ponowne sprawdzenie), `DIAGNOSTICS`
(przejście, eksport logu), `ABOUT` (wersja aplikacji, wersja rdzenia, wersja
Androida, informacja o licencji). Wszystko jako wiersze z opisami, przełączniki
48 dp.

### 3.9 Diagnostics (drugi poziom)

Sekcje: `CONNECTION` (stan, profil, serwer), `ENGINE` (rdzeń, uchwyt, status,
ostatni błąd), `INTERFACE` (adresy, DNS, trasy zastosowane), `DNS LOOKUP`
(narzędzie), `REACHABILITY` (ICMP, TCP), `LOGS` (filtr poziomu, wyszukiwanie,
kopiuj/eksportuj/wyczyść z potwierdzeniem). Wartości techniczne mono,
dwukolumnowe wiersze z zawijaniem.

---

## 4. Przepływy kluczowe

| Zadanie | Ścieżka | Liczba akcji |
|---|---|---|
| Sprawdź stan i połącz | Otwórz aplikację na Connection → „Connect” | 1 |
| Rozłącz | Connection → „Disconnect” | 1 |
| Zmień profil | Connection → nazwa profilu → wybór | 2 |
| Dodaj hosta | Monitoring → „+” → wypełnij → Save | 4 |
| Sprawdź hosta teraz | Monitoring → wiersz → „Check now” | 2 |
| Dodaj trasę | Routing → „Add IPv4 route” → wypełnij → Save → „Save routes” | 5 |
| Zmień tryb routingu | Routing → tryb → „Save routes” | 2 |
| Edytuj profil | Profiles → profil → zmień → Save | 3 |
| Importuj CFG | Profiles → import → wybierz plik → Save | 3 |
| Zobacz logi | Connection → Diagnostyka → Logs | 2 |

---

## 5. Właściciele stanu

| Wartość | Źródło prawdy | Konsument |
|---|---|---|
| Lista profili, bieżący profil | `ProfileStore` (`profiles` prefs) | `AppViewModel`, Profiles, Connection |
| Konfiguracja profilu | `SecureStore` (CFG) | edytor, silnik przy połączeniu |
| Stan sesji, IP, błąd | `SeNative` (proces UI) | `AppViewModel` → Connection/Diagnostics |
| Czas połączenia | `SeNative.connectedAtMs` (nowe pole, ustawiane przez `VpnEngine`) | Connection |
| Transfer | `TrafficMeter` (TrafficStats, próbkowanie 1 s) | Connection |
| Zastosowane trasy | `AppliedRoutes` | Routing/Diagnostics |
| Hosty, runtime, eventy | `MonitorStore` + `MonitorEngine` flows | Monitoring |
| Ustawienia startowe | `StartupStore` | Settings, `VpnEngine`, `BootReceiver` |
| Logi | `LogRing` | Diagnostics |
| Stan UI (karta, drugi poziom, filtry) | composable `rememberSaveable` / `SaveableStateHolder` | nawigacja |

Konfiguracja profilu jest edytowana na kopii (`SeConfig`), zapisywana jawnie do
`ProfileStore`; `AppViewModel` przeładowuje bieżący profil po zapisie.
