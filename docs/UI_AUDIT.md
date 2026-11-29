# Audyt UI/UX — klient SoftEther VPN na Androida

Data audytu: **2026-11-29**. Środowisko: emulator Pixel 9 Pro (Android 16/API 37,
x86_64, 1280×2856, gęstość 480 dpi), APK `:app:assembleDebug` z tego drzewa
(`versionCode 59`). Aplikacja została zainstalowana i uruchomiona; wszystkie
poniższe obserwacje pochodzą z rzeczywistego ekranu, nie z kodu ani z podglądu.

Zrzuty stanu zastanego: `docs/screenshots/before/`
(`01-home`, `02-monitoring`, `03-routing`, `04-diagnostics`,
`05-configuration`, `07-profile-menu`, `08-add-host`).

---

## 0. Podsumowanie

Obecny interfejs jest techniczną wydmuszką funkcji, nie produktem. Jeden ekran
główny łączy trzy różne zadania (sterowanie połączeniem, formularz konfiguracji
połączenia, nawigację do funkcji), a pozostałe ekrany są długimi dokumentami
przewijanymi w pionie. Nie ma systemu wizualnego: brak palety, skali typografii,
spójnych komponentów, motywu ciemnego i hierarchii. Aplikacja nie ma nawigacji
głównej — do monitoringu, routingu i diagnostyki prowadzą cztery przyciski
w środku ekranu połączenia.

Najważniejsze problemy w jednym zdaniu: **użytkownik nie widzi stanu VPN na
pierwszy rzut oka, nie ma jednej głównej akcji, a funkcje techniczne są
przedstawione jako ściany etykiet i przełączników.**

---

## 1. Ekran główny (`MainActivity.kt:225-405`)

| # | Problem | Skutek |
|---|---|---|
| H1 | Górny pasek powtarza nazwę aplikacji i w każdym stanie dopisuje `ver … · Android vc…` | Techniczny szum w najważniejszym miejscu; nazwa aplikacji jest znana |
| H2 | Stan połączenia to jedna linia `Status: Idle` (`:287`) o rozmiarze body | Nie da się ocenić stanu VPN z odległości; brak koloru, ikony, wyróżnienia |
| H3 | Obok siebie „Connect” i „Disconnect” (`:297-321`) | Dwie akcje dla jednego stanu, obie widoczne, brak jasnej akcji głównej |
| H4 | Cztery przyciski nawigacyjne (`Monitoring`, `Routing`, `Diagnostics`, `Configuration…`) w środku ekranu (`:325-350`) | Nawigacja konkuruje z akcją połączenia; brak dolnej nawigacji i przewidywalnych ścieżek |
| H5 | Formularz serwera/portu/huba/użytkownika/hasła zajmuje większość ekranu (`:352-397`) | Codzienne zadanie (sprawdź/połącz) utopione w konfiguracji; na ekranie brak miejsca na parametry tunelu i transfer |
| H6 | Brak informacji o aktywnym profilu poza nazwą i menu „Profiles” | Użytkownik nie wie, który profil jest bieżący, a który jest połączony |
| H7 | Brak adresu IP, DNS, czasu połączenia i statystyk transmisji na głównym ekranie | Trzeba wejść w diagnostykę, aby sprawdzić podstawowe fakty o tunelu |
| H8 | Komunikat błędu pojawia się tylko jako tekst statusu, często identyczny z „Idle” po restarcie | Błąd importu/eksportu (`SeNative.lastError`) bywa niewidoczny |
| H9 | Pola tekstowe bez typu klawiatury dla adresu serwera; port liczbowy, reszta domyślna | Więcej pracy przy wpisywaniu, gorsza walidacja |
| H10 | Brak stanu pustego „brak profili”, brak wyróżnienia profilu aktywnego | Nowy użytkownik nie wie, co zrobić najpierw |

Pomiar: przycisk Material 3 ma domyślnie 40 dp wysokości; pole tekstowe 56 dp.
Na ekranie 1280×2856 mieści się 6 pól i 6 przycisków, a żaden element nie ma
hierarchii ważniejszej niż pozostałe.

---

## 2. Monitoring hostów (`MonitoringScreen.kt`)

| # | Problem | Skutek |
|---|---|---|
| M1 | Podwójny nagłówek: pasek „Host monitoring” i w treści „Monitoring · 1: Default” (`:214-229`) | Dwa tytuły, dwa poziomy, strata 96 dp pionu |
| M2 | „Back” i „Settings” jako przyciski tekstowe w treści zamiast akcji paska | Niezgodne z Androidem, trudniejsze trafienie, wygląda jak formularz |
| M3 | Baner VPN bez paddingu poziomego i ze sztywnym kolorem (`VpnBanner`, `:459-476`) — na zrzucie tekst ucieka za prawą krawędź | Nieczytelny komunikat, brak zawijania w ramce |
| M4 | Rząd czterech przycisków (`Start`, `Stop`, `Check all now`, `Add host`) wystaje poza ekran (`:252-296`) | Część akcji niedostępna lub ucięta przy większej czcionce |
| M5 | Brak podsumowania dostępnych/niedostępnych hostów na górze; liczby pojawiają się dopiero w filtrach | Użytkownik musi skanować listę, aby poznać stan sieci |
| M6 | Stan pusty to dwa akapity tekstu bez akcji (`:327-338`) | Nie prowadzi do następnego kroku (dodania hosta) |
| M7 | Wiersz hosta: status + nazwa + dwie linie metadanych + menu „⋮” jako tekst | Lista gęsta, nie da się szybko skanować; brak wyrównania liczb |
| M8 | Kolory statusów zaszyte na sztywno w jasnych wartościach (`statusColors`, `:828-833`) | W trybie ciemnym nieczytelne; brak wariantu ciemnego |
| M9 | Filtr statusów jako chipy pojawia się tylko, gdy są hosty; brak stanu „wszystkie dostępne” jako komunikatu | Puste i częściowe stany nie są zaprojektowane |
| M10 | Edytor hosta to dialog z 12 polami i wewnętrznym scrollem (`HostEditorDialog.kt`) | Dodanie hosta wymaga przewijania; „Save” bywa poza kadrem; brak podziału podstawowe/zaawansowane |
| M11 | Ustawienia monitoringu to arkusz z 9 polami bez grupowania (`MonitorSettingsSheet`) | Trudne do zeskanowania, brak hierarchii |

---

## 3. Routing (`RoutingScreen.kt`)

| # | Problem | Skutek |
|---|---|---|
| R1 | Pięć trybów jako przyciski tekstowe zawijane w dwóch rzędach (`:104-119`) | Nie widać, że to wybór jednej z pięciu opcji; „Mixed” spada do nowej linii |
| R2 | Opis trybu to akapit 3–4 linii pod przyciskami | Ściana tekstu w miejscu, gdzie potrzebna jest decyzja |
| R3 | Automatyczne trasy opisane dwoma akapitami technicznymi (`AutoRoutesLine`) | Ekran czyta się jak dokumentacja, nie jak narzędzie |
| R4 | Status „zastosowano” to jedna linia tekstu w środku (`RunningStateLine`) | Krytyczne rozróżnienie zapisane ≠ zastosowane jest ukryte |
| R5 | Wiersz trasy ma switch, „Edit” i „Delete” w tym samym wierszu, bez wyrównania (`:367-421`) | Przypadkowe kliknięcia, brak hierarchii akcji |
| R6 | Brak stanu „brak tras” z akcją; komunikat tylko szarym tekstem | Użytkownik nie wie, jak dodać pierwszą trasę poza małym linkiem |
| R7 | „Save routes” i „Cancel” na dole długiego scrolla, bez sticky bara (`:199-209`) | Po edycji wielu tras trzeba przewinąć cały ekran |
| R8 | „Cancel” porzuca zmiany bez ostrzeżenia; BackHandler w `MainActivity` wraca do Home | Utrata pracy bez pytania |
| R9 | Dialog trasy: dwa osobne pola adres/prefiks + dwa opcjonalne, bez grupowania | Więcej pól niż potrzeba; brak czytelnego podglądu CIDR (jest, ale małą czcionką) |
| R10 | Konflikty tras jako lista akapitów z prefiksem „Error:/Warning:” | Trudne do powiązania z konkretnym wierszem |

---

## 4. Diagnostyka (`DiagnosticsScreen.kt`)

| # | Problem | Skutek |
|---|---|---|
| D1 | Siedem sekcji, każde pole jako etykieta bodySmall + wartość bodyMedium (`KV`) | Brak siatki i wyrównania; ekran ma kilkanaście ekranów wysokości |
| D2 | Wszystkie wartości jednakową czcionką (poza nielicznymi mono) | Adresy, CIDR-y i liczby nie są czytelne |
| D3 | Logi w ramce 220 dp z czcionką 11 sp (`LogsSection`) | Nieczytelne na telefonie; brak filtra poziomu i wyszukiwania |
| D4 | „Copy/Export/Clear” jako trzy przyciski tekstowe pod logami | Brak hierarchii, brak potwierdzenia destrukcyjnego „Clear” |
| D5 | Błąd formatowania: puste pole serwera daje `not set:5555` (`ConnectionSection`) | Pokazuje nieprawdziwy adres |
| D6 | Narzędzia DNS i ping w środku długiej strony, bez wydzielenia | Trudne do znalezienia, gdy są potrzebne |
| D7 | Podwójny nagłówek (`Diagnostics` w pasku i w treści) | Jak w monitoringu |
| D8 | Sekcja monitoringu duplikuje dane z ekranu monitoringu | Rozproszenie odpowiedzialności |

---

## 5. Konfiguracja (`Settings.kt:86-370`)

| # | Problem | Skutek |
|---|---|---|
| C1 | „Advanced configuration (raw)” — przełącznik na samej górze, bez wyjaśnienia skutków | Ryzykowna opcja pierwsza na ekranie |
| C2 | Wszystkie ustawienia profilu rozwinięte naraz: szyfrowanie, proxy, certyfikat, IPv4, IPv6, trasy, MAC, per-app | Ekran ma wiele ekranów wysokości, brak grup i progressive disclosure |
| C3 | Brak rozróżnienia ustawień profilu i ustawień aplikacji | Użytkownik nie wie, co zmienia się globalnie, a co tylko w profilu |
| C4 | Brak przycisku zapisu i informacji o autosave | Zmiany zapisują się po cichu; nie wiadomo, czy zostały utrwalone |
| C5 | Suwaki (switch) bez opisów stanu; „Re-check” przy bezpieczeństwie bez kontekstu | Trudne do zrozumienia |
| C6 | Lista profili do wyboru domyślnego jako rząd przycisków tekstowych | Nie skaluje się; brak wskazania aktywnego |
| C7 | Sekcja baterii na samym dole bez grupy „Tło” | Ważna dla działania VPN opcja ukryta |

Uwaga: `StartupStore.autoReconnect` istnieje w kodzie, ale **żaden ekran go nie
ustawia i silnik go nie czyta** — funkcja „automatyczne ponowne łączenie” jest
niedokończona. Redesign musi ją podłączyć albo jej nie obiecywać.

---

## 6. Dialogi i menu (`Dialogs.kt`, `HostEditorDialog.kt`)

| # | Problem | Skutek |
|---|---|---|
| X1 | Menu profili ma 10 pozycji w jednym `DropdownMenu`, mieszając przełączanie, tworzenie, import, eksport, zmianę nazwy, kolejność i usuwanie (`Dialogs.kt:32-74`) | Łatwo usunąć profil przez pomyłkę; brak potwierdzenia usunięcia |
| X2 | Zaznaczenie profilu przez znaki `◉`/`○` | Nie jest to ikona ani standard Androida; brak semantyki |
| X3 | Dialog nazwy profilu: etykieta pola to nazwa automatyczna, tekst pomocniczy ogólny | Niejasne, co zostanie zapisane |
| X4 | Dialog hosta: walidacja pokazuje błąd dopiero po dotknięciu pola, ale „Save” jest nieaktywny bez wyjaśnienia, którego pola brakuje | Użytkownik nie wie, dlaczego nie może zapisać |
| X5 | Brak `imePadding`/przewijania do aktywnego pola w dialogach | Klawiatura zasłania pole i przyciski |
| X6 | Brak `contentDescription` dla menu „⋮” (jest opis, ale sam glyph jest tekstem) | TalkBack czyta „⋮” lub „Actions”, brak spójności |

---

## 7. Systemowe braki (wspólne)

| # | Problem | Skutek |
|---|---|---|
| S1 | `MaterialTheme { }` bez własnej palety i bez `darkColorScheme` (`MainActivity.kt:150`) | Domyślny fiolet Material, brak trybu ciemnego |
| S2 | Pasek statusu systemu: jasne tło + jasne ikony (zrzut `01-home`) | Ikony sieci/baterii są praktycznie niewidoczne |
| S3 | Brak wspólnych komponentów: każdy ekran ma własne `Section`, `KV`, `SwitchRow`, `SettingsField` | Niespójność i duplikacja |
| S4 | Odstępy 8 dp bez siatki i bez rytmu sekcji; separatory `HorizontalDivider` w losowych miejscach | Ekrany wyglądają jak lista pól, nie jak produkt |
| S5 | Brak wspólnego zestawu ikon; jedyne „ikony” to znaki tekstowe `⋮`, `◉`, `○` | Brak rozpoznawalności funkcji |
| S6 | Brak obsługi większych ekranów; wszystko rozciągnięte na pełną szerokość | Na tablecie interfejs wygląda jak powiększony telefon |
| S7 | Brak zachowania stanu między ekranami (lokalny `remember` w ekranach) | Powrót z innego ekranu resetuje filtry i formularze |
| S8 | Back zawsze wraca do Home i porzuca zmiany bez ostrzeżenia (`MainActivity.kt:151`) | Utrata pracy, nieprzewidywalność |
| S9 | Wszystkie teksty tylko po angielsku, bez zasobów `strings.xml` | Brak możliwości tłumaczenia; niespójne z resztą aplikacji (hardkod) |
| S10 | Brak stanów: ładowanie/brak danych/błąd są tekstowe lub nie istnieją; brak skeletonów | UI „skacze”, błędy są niewidoczne |

---

## 8. Co działa i musi zostać zachowane

- Silnik SoftEther, JNI, `VpnService`, reconnect i profilowanie (`VpnEngine`, `SeNative`).
- Profile w `ProfileStore`/`SecureStore` (AES-GCM + Keystore), migracje, import/eksport CFG.
- Uwierzytelnianie hasłem (hash/plain) i certyfikatem (`ClientAuth`), magazyn certyfikatów.
- Routing: tryby, CIDR, konflikty, snapshot `AppliedRoutes`, ręczne trasy i bypass.
- Monitoring: `MonitorStore`, `MonitorEngine`, proby ICMP/TCP, histereza, eventy, powiadomienia.
- Diagnostyka: odczyt silnika, `AppliedRoutes`, DNS, ping, TCP, logi `LogRing`.
- Ustawienia startowe: boot, profil domyślny, (niedokończony) auto-reconnect.
- Per-app routing, MAC, proxy, szyfrowanie/kompresja, weryfikacja certyfikatu serwera.
- Widget i kafel QS (poza zakresem wizualnym tego zadania).

---

## 9. Wnioski dla redesignu

1. **Nawigacja**: cztery sekcje główne (Połączenie, Monitoring, Routing, Profile)
   w dolnej nawigacji; ustawienia i diagnostyka jako akcje paska / pozycje drugiego
   poziomu.
2. **Ekran połączenia**: stan, jedna akcja, aktywny profil, parametry tunelu,
   transfer, wejście w diagnostykę — w tej kolejności, bez formularza konfiguracji.
3. **Konfiguracja** przenosi się do edytora profilu (podstawowe → uwierzytelnianie →
   certyfikaty → sieć → routing → zaawansowane), z zapisem jawnym i ostrzeżeniem
   o niezapisanych zmianach.
4. **Monitoring**: pasek stanu + podsumowanie + lista; edytor hosta jako osobny
   ekran z rozwijanymi opcjami zaawansowanymi; ustawienia monitoringu grupowane.
5. **Routing**: wybór trybu jako lista opcji z opisem wybranego, sekcje
   „Automatyczne” / „Ręczne” / „Sprawdzenia”, sticky pasek zapisu, ochrona przed
   utratą zmian.
6. **Diagnostyka**: sekcje, dwukolumnowe wiersze z mono dla wartości, logi z
   filtrem i wyszukiwaniem, narzędzia DNS/ping w wydzielonych sekcjach.
7. **System**: jeden plik motywu z tokenami jasnymi i ciemnymi, wspólne komponenty,
   własny zestaw ikon konturowych, siatka 4 dp, minimalne 48 dp pól dotyku.
