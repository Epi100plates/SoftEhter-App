# System projektowy — SoftEther VPN Android

Data: 2026-11-29. Dokument jest kontraktem dla kodu w
`app/src/main/java/org/softether/android/ui/`. Wartości poniżej są zaimplementowane
w `ui/theme/Theme.kt`; zmiana tokenu wymaga zmiany w tym pliku, nie w ekranie.

Kierunek: **Clean Technical Utility / Refined Minimalism** — narzędzie
inżynierskie, nie dashboard marketingowy. Powierzchnie neutralne, jeden kolor
akcentu, kolor wyłącznie jako nośnik znaczenia, hierarchia przez typografię,
odstęp i linie, nie przez karty, cienie i gradienty.

---

## 1. Paleta

### 1.1 Role semantyczne

| Token | Jasny | Ciemny | Zastosowanie |
|---|---|---|---|
| `background` | `#F4F6F8` | `#0D1013` | tło ekranu |
| `surface` | `#FFFFFF` | `#14181C` | paski, arkusze, wiersze list |
| `surfaceAlt` | `#EDF0F3` | `#1B2026` | pola, segmenty, kod |
| `surfaceSunken` | `#E7EBEF` | `#090C0E` | tło konsoli logów |
| `ink` | `#101418` | `#E8ECEF` | tekst główny |
| `inkSecondary` | `#4E5862` | `#A7B0B9` | tekst pomocniczy |
| `inkMuted` | `#7A858F` | `#7E8892` | etykiety, podpisy |
| `border` | `#D8DEE4` | `#293037` | linie 1 dp, obrysy pól |
| `borderStrong` | `#BFC8D1` | `#3A434C` | obrys aktywny, wykres |
| `accent` | `#125B84` | `#7CC0E4` | akcje, aktywne elementy, linki |
| `accentFill` | `#125B84` | `#2A7BA1` | wypełnienie przycisku głównego |
| `onAccent` | `#FFFFFF` | `#FFFFFF` | tekst na wypełnieniu |
| `accentSubtle` | `#E3EEF5` | `#14242E` | tło zaznaczenia, aktywna karta |
| `success` | `#1B7A4B` | `#5BC98F` | połączono, host up, zastosowano |
| `successSubtle` | `#E3F2E9` | `#12281C` | tło statusu sukcesu |
| `warning` | `#8A5A00` | `#E3B04B` | ostrzeżenie, ICMP blocked, oczekiwanie |
| `warningSubtle` | `#FBF0DA` | `#2A2313` | tło ostrzeżenia |
| `danger` | `#B02A20` | `#F08A7E` | błąd, utrata połączenia, destrukcyjne |
| `dangerSubtle` | `#FBE7E4` | `#2C1715` | tło błędu |
| `focus` | `#2E7DB2` | `#8CC7E6` | obrys fokusu (2 dp) |

Kontrast tekstu: `ink`/`background` ≥ 14:1, `inkSecondary`/`background` ≥ 6,5:1,
`inkMuted`/`surface` ≥ 4,6:1, `accent`/`surface` ≥ 7:1, `onAccent`/`accentFill`
≥ 6:1. Kolor nigdy nie jest jedynym nośnikiem stanu — zawsze towarzyszy mu
etykieta lub ikona.

### 1.2 Zasady użycia

- Jeden kolor akcentu (`accent`) na widok; `accentFill` tylko dla jednej akcji
  głównej.
- Kolory statusów wyłącznie zgodnie z tabelą; brak dekoracyjnych plam koloru.
- Brak gradientów, glassmorphism, cieni pod komponentami, świecących obrysów.
- Tryb ciemny jest wariantem tych samych ról, nie osobnym projektem.

---

## 2. Typografia

Rodziny: **Roboto** (system) dla UI i **monospace** (system) dla danych
technicznych. Bez pobieranych fontów — spójność z platformą i brak kosztu
binarnego.

| Rola | Rozmiar / line-height | Waga | Zastosowanie |
|---|---|---|---|
| `headline` | 28 / 34 sp, tracking −0,2 | 500 | stan połączenia, nagłówek stanu |
| `titleLarge` | 20 / 26 sp | 500 | tytuł paska aplikacji |
| `title` | 17 / 24 sp | 500 | nagłówek sekcji, nazwa profilu |
| `body` | 15 / 22 sp | 400 | treść, opisy |
| `bodySmall` | 13 / 19 sp | 400 | metadane, podpisy |
| `label` | 13 / 18 sp, tracking 0,1 | 500 | etykiety pól, przyciski |
| `overline` | 11 / 14 sp, tracking 0,9, uppercase | 500 | nagłówki sekcji |
| `mono` | 14 / 20 sp, monospace | 400 | IP, CIDR, porty, czasy |
| `monoSmall` | 12 / 17 sp, monospace | 400 | logi, metadane techniczne |
| `numeric` | 20 / 26 sp, monospace, tabular | 500 | wartości statystyk |

- Długość wiersza tekstu ciągłego: 60–75 znaków; na telefonie pełna szerokość
  minus 32–40 dp.
- Liczby w tabelach i wierszach wyrównane do prawej, `tabular-nums`
  (`FontFeatureSettings = "tnum"`).
- Nagłówki sekcji małe i wyciszone; nie konkurują z treścią.
- Maksymalnie dwie rodziny; brak kursyw i ozdobnych wag.

---

## 3. Siatka i odstępy

Siatka 4 dp; realne wartości:

| Token | Wartość | Zastosowanie |
|---|---|---|
| `space1` | 4 dp | wewnątrz etykiety, ikona–tekst |
| `space2` | 8 dp | elementy tej samej grupy |
| `space3` | 12 dp | wiersze w grupie |
| `space4` | 16 dp | padding ekranu w poziomie, separacja grup |
| `space5` | 20 dp | sekcja od sekcji |
| `space6` | 24 dp | górna separacja sekcji, dolny padding |
| `space8` | 32 dp | duże bloki (nagłówek stanu) |

- Padding ekranu: 16 dp w poziomie (tablet: 24–32 dp, treść max 720 dp).
- Grupy rozdzielane przestrzenią ≥ 2× odstęp wewnątrz; linia 1 dp tylko gdy
  przestrzeń nie wystarcza.
- Wysokości: pasek aplikacji 56 dp (+ inset statusu), przycisk główny 52 dp,
  wiersz ustawień min. 56 dp, wiersz listy min. 64 dp, pole tekstowe 56 dp,
  przycisk ikonowy 48×48 dp.

---

## 4. Kształty i obrysy

| Token | Wartość | Zastosowanie |
|---|---|---|
| `radiusSmall` | 6 dp | pola, segmenty, małe przyciski |
| `radiusMedium` | 8 dp | przyciski, pola tekstowe, menu |
| `radiusLarge` | 12 dp | dialogi, arkusze |
| `borderWidth` | 1 dp | linie i obrysy |

Brak cieni poza systemowym cieniem dialogów/arkuszy. Brak zaokrągleń typu
„pill” poza filtrami i małymi znacznikami (radius 4–6 dp).

---

## 5. Ikony

Zestaw własny, konturowy, 24×24 dp, grubość 1,8 dp, zaokrąglone końce,
jednolity styl:

`connection` (tarcza z ptaszkiem), `monitoring` (linia pulsu),
`routing` (rozgałęzienie), `profiles` (karta identyfikacyjna),
`settings` (suwaki), `diagnostics` (terminal), `back`, `more` (trzy kropki),
`add`, `chevron`, `close`, `refresh`, `play`, `stop`, `copy`, `delete`, `edit`,
`search`, `warning`, `check`, `arrowUp`, `arrowDown`, `export`, `import`.

Ikony wspierają rozpoznanie funkcji; nigdy nie zastępują etykiety, gdy znaczenie
nie jest oczywiste. Każda ikona w akcji ma `contentDescription`.

---

## 6. Komponenty

| Komponent | Opis |
|---|---|
| `AppTopBar` | 56 dp, tytuł 20 sp, opcjonalny podtytuł 12 sp, wstecz 48 dp, akcje 48 dp; tło `surface`, dolna linia `border` |
| `ScreenScaffold` | insety statusu/nawigacji, padding 16 dp, kolumna przewijana; sticky pasek akcji nad nawigacją |
| `SectionHeader` | overline, opcjonalna akcja tekstowa po prawej |
| `Hairline` | linia 1 dp `border`, pełna szerokość z wcięciem 16 dp |
| `StatusDot` | kropka 8 dp w kolorze statusu; zawsze z etykietą |
| `StatusHeadline` | overline + kropka + 28 sp nazwa stanu + linia kontekstu |
| `InfoRow` | etykieta 13 sp `inkSecondary`, wartość 15/14 mono, prawa strona, separacja 12 dp |
| `Metric` | overline + wartość 20 sp mono + jednostka 12 sp |
| `AppButton` | główny 52 dp, radius 8, `accentFill`; wariant `outlined` i `text`; disabled 38% alfa |
| `AppTextField` | 56 dp, radius 8, obrys `border`; fokus `focus` 2 dp; błąd `danger`; wsparcie 12 sp; mono dla IP/CIDR |
| `ChoiceRow` | wiersz wyboru z radio 20 dp i opisem; min. 56 dp |
| `SegmentedFilter` | poziomy segment 40 dp z licznikami, zaznaczenie `accentSubtle` + `accent` |
| `SettingSwitchRow` | tytuł + opis 12 sp + switch; cały wiersz klikalny, min. 56 dp |
| `EmptyState` | tytuł 17 sp, opis 14 sp, jedna akcja główna |
| `NoticeBanner` | tło `*Subtle`, ikona + tytuł + treść + akcja; bez cienia |
| `Console` | tło `surfaceSunken`, mono 12 sp, wysokość 240 dp, przewijanie |
| `AppDialog` | `AlertDialog` radius 12, tytuł 20 sp, treść 15 sp, akcje tekstowe, przycisk destrukcyjny `danger` |
| `AppMenu` | `DropdownMenu` radius 8, pozycje 48 dp, separator przed destrukcyjną |
| `ProfilePickerSheet` | `ModalBottomSheet` z listą profili + „Manage profiles” |

Stany komponentów: default, pressed (8% overlay), focused (obrys 2 dp),
disabled (38% alfa, brak reakcji), error (obrys + komunikat), loading
(`CircularProgressIndicator` 18 dp + etykieta).

---

## 7. Ruch

- Mikrointerakcje 120–160 ms, wejście arkusza 250 ms, przejście ekranu 200 ms,
  ease-out; wyjście krótsze niż wejście.
- Animowany tylko `alpha` i `transform`; brak animowanych teł i pulsowania.
- Odliczanie ponownego połączenia aktualizuje tekst co sekundę (bez animacji).
- `prefers-reduced-motion` respektowane przez skrócenie animacji do 0.

---

## 8. Dostępność

- Pola dotyku ≥ 48×48 dp; odstęp między celami ≥ 8 dp.
- Kontrast tekstu ≥ 4,5:1, elementów UI ≥ 3:1.
- Każda ikona-akcja ma `contentDescription`; wiersze listy mają `onClickLabel`.
- Pola mają etykiety, typ klawiatury (`Number` dla portów/prefiksów, `Uri` dla
  adresów), `imeAction`, wsparcie błędem przy polu.
- Tekst skaluje się do 200%: wiersze zawijają, przełączniki nie ściskają
  etykiet, przyciski nie są ucinane.
- Status ma tekst + kolor; TalkBack czyta stan jako pełne zdanie.
