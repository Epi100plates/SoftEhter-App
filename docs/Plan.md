\# PROJEKT: ROZBUDOWANY SOFTETHER VPN CLIENT DLA ANDROIDA



\## 0. TWOJA ROLA I GŁÓWNY CEL



Twoim zadaniem jest stworzenie kompletnej, natywnej aplikacji VPN na system Android, która będzie możliwie najbardziej funkcjonalnym odpowiednikiem:



\- SoftEther VPN Client;

\- SoftEther VPN Client Manager;

\- dostępnych klienckich funkcji konfiguracyjnych SoftEther VPN;

\- wybranych funkcji diagnostycznych i zarządzania połączeniami dostępnych w narzędziach SoftEther.



Aplikacja ma bazować na oficjalnym projekcie SoftEtherVPN i wykorzystywać oryginalny silnik VPN.



Nie twórz wyłącznie interfejsu graficznego. Nie twórz demonstracji, makiety ani aplikacji, która tylko symuluje działanie połączenia.



Rezultatem ma być rzeczywiście działający klient VPN, który:

\- zestawia prawdziwe połączenia z serwerami SoftEther;

\- przesyła ruch sieciowy przez rzeczywisty tunel VPN;

\- umożliwia dostęp do sieci LAN za serwerem;

\- pozwala konfigurować routing;

\- umożliwia monitorowanie dostępności urządzeń w zdalnej sieci;

\- działa w tle;

\- zapewnia diagnostykę;

\- jest możliwie zgodny funkcjonalnie z Windowsowym SoftEther VPN Client.



Najważniejsza zasada: \*\*nie buduj nowego SoftEther VPN od zera. Wykorzystuj istniejący, oficjalny kod i rozbudowuj go tam, gdzie jest to konieczne.\*\*



\---



\# CZĘŚĆ I. ZAKRES I ZAŁOŻENIA PROJEKTU



\## 1. Oficjalna baza projektu



Głównym repozytorium jest:



https://github.com/SoftEtherVPN/SoftEtherVPN



Dokumentacja budowania Androida:



https://github.com/SoftEtherVPN/SoftEtherVPN/blob/master/BUILD\_ANDROID.md



Projekt Android:



https://github.com/SoftEtherVPN/SoftEtherVPN/tree/master/SoftEtherVPN-Android



Oficjalne repozytorium Stable:



https://github.com/SoftEtherVPN/SoftEtherVPN\_Stable



W pierwszej kolejności wykorzystaj istniejący moduł:



`SoftEtherVPN-Android`



Nie twórz alternatywnej implementacji klienta, jeżeli istniejące rozwiązania można rozszerzyć.



Wykorzystuj istniejące komponenty:

\- Cedar;

\- Mayaqua;

\- VLanAndroid;

\- istniejący mechanizm JNI;

\- istniejący model profilu VPN;

\- istniejący VpnService;

\- istniejący system budowania;

\- istniejące mechanizmy komunikacji z silnikiem SoftEther.



Sprawdź rzeczywisty stan tych komponentów przed wprowadzeniem jakichkolwiek zmian.



\### 1.1. Developer Edition i Stable Edition



Główne repozytorium SoftEtherVPN zawiera Developer Edition i może zawierać kod eksperymentalny.



Repozytorium Stable Edition jest oddzielne.



Przed rozpoczęciem implementacji porównaj obie wersje i ustal, na której najlepiej oprzeć projekt Android.



Priorytetem jest:

1\. kompatybilność z istniejącym oficjalnym klientem Android;

2\. dostępność wymaganych funkcji;

3\. stabilność;

4\. bezpieczeństwo;

5\. możliwość dalszej aktualizacji i utrzymywania zgodności z upstream.



Nie przenoś bezrefleksyjnie całego kodu między wersjami.



Nie aktualizuj silnika SoftEther tylko dlatego, że pojawiła się nowsza wersja. Każda zmiana wersji musi mieć uzasadnienie i zostać przetestowana.



\## 2. Bezwzględne ograniczenie: tylko funkcjonalność klienta



Projekt obejmuje wyłącznie klienta VPN.



Nie tworzysz serwera SoftEther i nie implementujesz administracji serwerem.



Nie dodawaj:

\- uruchamiania VPN Server na Androidzie;

\- zarządzania konfiguracją serwera;

\- tworzenia Virtual Hubs;

\- usuwania Virtual Hubs;

\- tworzenia użytkowników serwera;

\- zarządzania kontami serwerowymi;

\- konfiguracji serwerowego RADIUS;

\- konfiguracji serwerowego Active Directory;

\- zarządzania Local Bridge po stronie serwera;

\- zarządzania SecureNAT po stronie serwera;

\- serwerowego JSON-RPC;

\- panelu administratora VPN Server;

\- odpowiednika SoftEther VPN Server Manager.



Aplikacja ma łączyć się z istniejącymi serwerami SoftEther.



Użytkownik może mieć serwer SoftEther uruchomiony na VPS-ie lub innym komputerze, ale ta aplikacja ma być jego klientem.



W szczególności nie twórz osobnego panelu zarządzania VPS-em, SSH, administracji systemem Linux ani zarządzania konfiguracją serwera.



Wszystkie wymagania opisane w tej specyfikacji dotyczą klienta Android i funkcjonalności wykonywanej po jego stronie.



\## 3. Docelowy rezultat



Końcowym produktem ma być samodzielna aplikacja Android.



Wymagania:

\- aplikacja instaluje się jako APK;

\- nie wymaga osobnego klienta SoftEther;

\- nie wymaga instalowania dodatkowego programu VPN;

\- sama zarządza połączeniem;

\- sama zarządza interfejsem tunelowym;

\- sama przechowuje profile;

\- sama obsługuje routing;

\- sama prowadzi monitoring hostów;

\- sama prezentuje diagnostykę.



Aplikacja musi umożliwiać normalne użytkowanie bez uruchamiania dodatkowych narzędzi na Androidzie.



Nie uzależniaj podstawowego działania aplikacji od roota.



Jeżeli jakaś funkcja wymaga roota, niestandardowego kernela lub niestandardowej wersji Androida, oznacz ją jako funkcję opcjonalną i opisz to oddzielnie. Podstawowa aplikacja musi być projektowana pod standardowe urządzenie Android bez roota.



\---



\# CZĘŚĆ II. AUDYT I ANALIZA PRZED IMPLEMENTACJĄ



\## 4. Obowiązkowy audyt istniejącego kodu



Nie rozpoczynaj od pisania nowych funkcji.



Najpierw dokładnie przeanalizuj repozytorium.



Sprawdź:

1\. główny katalog repozytorium;

2\. katalog SoftEtherVPN-Android;

3\. dokumentację BUILD\_ANDROID.md;

4\. strukturę projektu Gradle;

5\. konfigurację CMake;

6\. konfigurację Android NDK;

7\. konfigurację zależności vcpkg;

8\. implementację MainActivity;

9\. implementację VpnEngine;

10\. implementację SeNative;

11\. kod se\_jni.c;

12\. kod VLanAndroid.c oraz VLanAndroid.h;

13\. implementację Cedar;

14\. implementację Mayaqua;

15\. obsługę połączeń;

16\. format profili;

17\. obsługę adresacji;

18\. konfigurację DNS;

19\. konfigurację tras;

20\. obsługę certyfikatów i uwierzytelniania.



Ustal, które funkcje są już zaimplementowane i działają, a które są tylko częściowo przygotowane.



Nie zakładaj, że sama obecność klasy, pola konfiguracyjnego lub elementu interfejsu oznacza działającą funkcję.



Weryfikuj implementację w kodzie i testach.



\## 5. Audyt Windowsowego klienta SoftEther



Przeanalizuj możliwości Windowsowego SoftEther VPN Client oraz SoftEther VPN Client Manager.



Wykorzystaj:

\- oficjalną dokumentację;

\- kod źródłowy;

\- format konfiguracji klienta;

\- dokumentację vpncmd;

\- dostępne komendy klienckie;

\- rzeczywiste zachowanie klienta Windows, jeżeli jest możliwość jego przetestowania.



Utwórz kompletną listę funkcji klienta Windows.



Dla każdej funkcji określ:

\- jak działa;

\- gdzie znajduje się jej implementacja;

\- czy jest zależna od Windows;

\- czy można przenieść ją na Androida;

\- czy istnieje już odpowiednik w oficjalnym module Android;

\- czego brakuje;

\- jak ją zaimplementować;

\- jak ją przetestować.



Nie analizuj funkcji administracyjnych VPN Server jako funkcji wymaganych w aplikacji Android.



\### 5.1. Macierz zgodności



Utwórz plik:



`docs/FEATURE\_MATRIX.md`



Dla każdej funkcji zastosuj jeden z poniższych statusów:



\- IMPLEMENTED\_AND\_TESTED;

\- IMPLEMENTED\_NOT\_TESTED;

\- PARTIALLY\_IMPLEMENTED;

\- NOT\_IMPLEMENTED;

\- ANDROID\_LIMITATION;

\- ROOT\_REQUIRED;

\- SERVER\_DEPENDENT;

\- ENGINE\_LIMITATION;

\- NOT\_APPLICABLE;

\- NEEDS\_RESEARCH.



Do każdego wpisu dodaj:

\- opis funkcji;

\- źródło informacji;

\- lokalizację implementacji;

\- brakujące elementy;

\- plan realizacji;

\- test akceptacyjny.



Nie deklaruj zgodności tylko dlatego, że udało się dodać odpowiedni ekran do aplikacji.



\---



\# CZĘŚĆ III. ARCHITEKTURA TECHNICZNA



\## 6. Wykorzystane technologie



Preferowany zestaw technologiczny:



\### Android

\- Kotlin;

\- Jetpack Compose;

\- Android SDK;

\- Android VpnService;

\- Android Keystore;

\- Android Foreground Service;

\- Coroutines;

\- Flow lub StateFlow.



\### Natywny silnik

\- C;

\- C++;

\- oryginalny kod SoftEtherVPN;

\- Cedar;

\- Mayaqua;

\- Android NDK;

\- CMake;

\- JNI.



\### Zależności i budowanie

\- Gradle;

\- Android Gradle Plugin;

\- vcpkg zgodnie z wymaganiami projektu;

\- OpenSSL;

\- libsodium;

\- zlib;

\- pozostałe zależności wymagane przez aktualny kod upstream.



Nie wymieniaj ani nie zastępuj istniejących zależności bez wcześniejszego sprawdzenia kompatybilności.



\## 7. Podział na warstwy



Zaprojektuj modularną architekturę.



\### 7.1. Warstwa interfejsu



Odpowiada za:

\- ekran główny;

\- profile;

\- ustawienia;

\- konfigurację routingu;

\- monitoring hostów;

\- DNS;

\- diagnostykę;

\- logi;

\- informacje o połączeniu.



Interfejs nie może zawierać logiki silnika VPN.



\### 7.2. Warstwa logiki aplikacji



Odpowiada za:

\- profile;

\- walidację danych;

\- zapisywanie konfiguracji;

\- zarządzanie ustawieniami;

\- wykonywanie operacji użytkownika;

\- synchronizację stanu;

\- obsługę błędów.



\### 7.3. Warstwa VpnService



Odpowiada za:

\- uzyskanie zgody użytkownika;

\- utworzenie interfejsu VPN;

\- konfigurację adresacji;

\- konfigurację tras;

\- konfigurację DNS;

\- przekazywanie ruchu;

\- utrzymywanie działania w tle;

\- obsługę zmian sieci;

\- sprzątanie zasobów po rozłączeniu.



\### 7.4. Warstwa natywna



Odpowiada za:

\- połączenie z SoftEther Server;

\- negocjację połączenia;

\- szyfrowanie;

\- uwierzytelnianie;

\- przetwarzanie pakietów;

\- przesyłanie danych;

\- zarządzanie sesją VPN;

\- obsługę funkcji silnika.



\### 7.5. Warstwa JNI



Odpowiada za komunikację Kotlin ↔ C/C++.



Musi zapewnić:

\- inicjalizację silnika;

\- inicjalizację połączenia;

\- przekazywanie konfiguracji;

\- obsługę połączenia;

\- pobieranie statusu;

\- pobieranie informacji o adresacji;

\- obsługę błędów;

\- przekazywanie logów;

\- zamykanie połączenia;

\- prawidłowe zwalnianie zasobów.



Nie umieszczaj całej logiki aplikacji w jednym pliku JNI.



Zadbaj o poprawne zarządzanie wątkami i pamięcią.



\## 8. Zasady architektury



\- Oddziel interfejs od logiki.

\- Oddziel monitoring od silnika VPN.

\- Oddziel routing od zarządzania profilami.

\- Oddziel konfigurację Androida od standardowej konfiguracji SoftEther.

\- Nie mieszaj kodu C/C++ z logiką Kotlin bez potrzeby.

\- Nie wykonuj operacji sieciowych na głównym wątku.

\- Nie twórz niepotrzebnych singletonów.

\- Nie wprowadzaj zbędnych zależności.

\- Nie powielaj istniejącej funkcjonalności silnika.

\- Używaj interfejsów i abstrakcji tylko tam, gdzie rzeczywiście poprawiają architekturę.

\- Zapewnij obsługę błędów i anulowania operacji.



Przygotuj schemat architektury w:



`docs/ARCHITECTURE.md`



\---



\# CZĘŚĆ IV. PROFILE I KONFIGURACJA VPN



\## 9. Zarządzanie profilami



Aplikacja musi zapewniać pełne zarządzanie profilami klienta.



Użytkownik powinien móc:

\- utworzyć profil;

\- edytować profil;

\- usunąć profil;

\- kopiować profil;

\- zmienić nazwę;

\- wybrać profil domyślny;

\- przypisać ustawienia routingu do profilu;

\- przypisać listę monitorowanych hostów do profilu;

\- eksportować profil;

\- importować profil;

\- duplikować konfigurację;

\- sprawdzić konfigurację przed połączeniem.



Każdy profil powinien przechowywać konfigurację połączenia i powiązane ustawienia Androida.



\## 10. Parametry profilu VPN



Podstawowe pola:



\- nazwa profilu;

\- nazwa połączenia;

\- adres serwera;

\- port;

\- nazwa Virtual Hub;

\- login;

\- metoda uwierzytelniania;

\- hasło;

\- certyfikat klienta, jeśli wymagany;

\- ustawienia certyfikatu serwera;

\- ustawienia transportu;

\- konfiguracja IPv4;

\- konfiguracja IPv6;

\- DNS;

\- routing;

\- zachowanie po rozłączeniu;

\- automatyczne ponowne połączenie.



Dodaj sekcję ustawień zaawansowanych, ale nie przeciążaj podstawowego formularza.



\## 11. Zgodność z formatem CFG SoftEther



To ważny wymóg.



Profile powinny być kompatybilne ze standardowym formatem konfiguracji konta SoftEther.



Przeanalizuj aktualny format CFG używany przez vpncmd i klienta Windows.



Wykorzystuj istniejące funkcje:

\- Cfg parser;

\- Cfg composer;

\- nativeCfgDefault;

\- nativeCfgParse;

\- nativeCfgCompose;

\- inne odpowiedniki istniejące w oficjalnym kodzie.



Nie twórz niekompatybilnego, własnego formatu dla standardowej konfiguracji SoftEther.



Wymagania:



1\. Możliwość importu standardowego CFG.

2\. Możliwość eksportu standardowego CFG.

3\. Zachowanie poprawności standardowych pól.

4\. Zachowanie nieznanych pól podczas importu i eksportu.

5\. Możliwość ponownego zaimportowania wyeksportowanego profilu.

6\. Brak utraty ustawień, których aplikacja Android nie wyświetla w interfejsie.

7\. Zachowanie zgodności z ustawieniami klienta Windows w możliwym zakresie.



Opcje specyficzne dla Androida przechowuj osobno, w odrębnej sekcji, analogicznie do istniejącego rozwiązania `AndroidOptions`.



Nie dodawaj własnych pól Androida do standardowych bloków konfiguracji SoftEther, jeżeli nie są tam obsługiwane.



Ustawienia Androida powinny obejmować między innymi:

\- tryb IPv4;

\- tryb IPv6;

\- statyczne ustawienia IP;

\- maskę/prefiks;

\- bramę, jeśli jest częścią obsługiwanej konfiguracji;

\- DNS;

\- tryb tras;

\- ręczne trasy;

\- ignorowane trasy;

\- ustawienia związane z działaniem Android VpnService.



\## 12. Bezpieczne przechowywanie profili



Hasła, klucze i inne sekrety muszą być chronione.



Wykorzystaj Android Keystore i odpowiednie mechanizmy szyfrowania.



Nie zapisuj jawnych haseł:

\- w zwykłym pliku JSON;

\- w logach;

\- w bazie bez zabezpieczenia;

\- w niezaszyfrowanych kopiach zapasowych;

\- w komunikatach diagnostycznych.



Sprawdź, jak istniejący silnik SoftEther obsługuje HashPassword, EncryptedPassword i pozostałe warianty danych uwierzytelniających.



Nie zmieniaj formatu danych uwierzytelniających na własny bez potrzeby.



Eksport profilu z zapisanym hasłem musi być świadomą decyzją użytkownika i powinien umożliwiać eksport bez sekretów.



\---



\# CZĘŚĆ V. UWIERZYTELNIANIE I CERTYFIKATY



\## 13. Wymagane metody uwierzytelniania



Zbadaj wszystkie metody dostępne w kliencie SoftEther i przenieś je na Androida w możliwym zakresie.



W szczególności:



1\. Standardowe hasło SoftEther.

2\. Konta domenowe.

3\. NT Domain Authentication.

4\. RADIUS.

5\. RADIUS powiązany z Active Directory.

6\. Microsoft NPS.

7\. Certyfikaty klienta X.509.



Nie ograniczaj się do jednego sposobu logowania.



\### 13.1. Standardowe hasło SoftEther



Użytkownik podaje:

\- login;

\- hasło;

\- Virtual Hub, jeśli jest wymagany.



Aplikacja przekazuje odpowiednie dane do oryginalnego silnika SoftEther.



Obsłuż:

\- zapamiętanie danych;

\- brak zapamiętania hasła;

\- zmianę hasła;

\- błędne hasło;

\- konto nieaktywne;

\- odmowę uwierzytelnienia;

\- brak odpowiedzi serwera.



\### 13.2. Konta domenowe



Aplikacja ma umożliwiać korzystanie z kont domenowych w konfiguracji, w której serwer SoftEther jest zintegrowany z Active Directory.



Użytkownik powinien mieć możliwość wpisania danych konta domenowego zgodnie z wymaganiami serwera.



Obsłuż właściwe formaty nazwy użytkownika, jeśli obsługuje je używany mechanizm:

\- DOMAIN\\username;

\- username@domain;

\- username.



Nie zakładaj, że każdy format zadziała w każdej konfiguracji.



\### 13.3. NT Domain Authentication



Zbadaj obsługę NT Domain Authentication w kliencie SoftEther.



Aplikacja powinna umożliwiać skorzystanie z tej metody, jeżeli serwer SoftEther i jego środowisko ją obsługują.



Pamiętaj, że weryfikacja odbywa się po stronie serwera. Klient Android nie ma implementować kontrolera domeny.



Sprawdź zależności od systemu operacyjnego serwera i konfiguracji domeny.



Nie deklaruj uniwersalnej zgodności NT Domain Authentication ze wszystkimi serwerami Linux i Windows.



\### 13.4. RADIUS / Microsoft NPS / Active Directory



Aplikacja musi być kompatybilna z serwerem SoftEther skonfigurowanym do korzystania z RADIUS.



Uwzględnij scenariusz:



Android → SoftEther VPN Server na VPS → RADIUS/NPS → Active Directory.



Klient Android przekazuje dane uwierzytelniające do serwera SoftEther.



Nie implementuj bezpośredniej komunikacji klienta Android z kontrolerem domeny w celu weryfikowania hasła.



Nie implementuj konfiguracji RADIUS po stronie serwera. To poza zakresem projektu.



\### 13.5. Certyfikaty



Zbadaj obsługiwane przez klienta SoftEther typy certyfikatów.



Uwzględnij:

\- import certyfikatu klienta;

\- klucz prywatny;

\- hasło do pliku certyfikatu, jeżeli występuje;

\- przechowywanie materiału kryptograficznego;

\- wybór certyfikatu przypisanego do profilu;

\- weryfikację certyfikatu serwera;

\- obsługę błędnego lub wygasłego certyfikatu;

\- bezpieczny eksport i usuwanie certyfikatów.



Sprawdź formaty i algorytmy certyfikatów obsługiwane przez rzeczywisty silnik.



Nie twórz ekranów obsługujących format, którego silnik nie potrafi użyć.



Nie wyłączaj weryfikacji TLS jako sposobu na rozwiązywanie problemów.



\---



\# CZĘŚĆ VI. POŁĄCZENIE VPN I DZIAŁANIE W TLE



\## 14. Zarządzanie połączeniem



Użytkownik musi mieć możliwość:



\- połączenia;

\- rozłączenia;

\- ponownego połączenia;

\- anulowania trwającej próby połączenia;

\- sprawdzenia statusu;

\- sprawdzenia czasu połączenia;

\- ustawienia automatycznego łączenia;

\- ustawienia automatycznego ponownego łączenia;

\- wyboru profilu używanego do automatycznego łączenia.



Możliwe statusy:



\- Rozłączony.

\- Przygotowywanie połączenia.

\- Łączenie z serwerem.

\- Uwierzytelnianie.

\- Negocjowanie parametrów tunelu.

\- Konfigurowanie interfejsu.

\- Połączony.

\- Ponowne łączenie.

\- Rozłączanie.

\- Błąd.

\- Utrata połączenia z Internetem.

\- Brak uprawnień VPN.



Nie prezentuj statusu „Połączony” przed potwierdzeniem rzeczywistego zestawienia tunelu.



\## 15. Android VpnService



Wykorzystaj Android VpnService.



Nie zastępuj go sztucznym połączeniem realizowanym wyłącznie przez zwykły socket.



Obsłuż:

\- `VpnService.prepare()`;

\- uzyskanie zgody użytkownika;

\- `VpnService.Builder`;

\- `Builder.establish()`;

\- odczyt pakietów z TUN;

\- zapis pakietów do TUN;

\- `ParcelFileDescriptor`;

\- `VpnService.protect()` dla zewnętrznych socketów transportowych;

\- `onRevoke()`;

\- zwolnienie zasobów;

\- ponowne zestawienie tunelu.



Ważne: socket wykorzystywany do transportu VPN musi być prawidłowo chroniony przed zapętleniem ruchu przez własny tunel.



Nie wywołuj `protect()` bezrefleksyjnie dla wszystkich socketów aplikacji. Ruch monitorujący hosty ma być kierowany przez tunel VPN, o ile takie jest jego przeznaczenie.



\## 16. Działanie w tle



Aplikacja ma działać stabilnie również po przejściu do tła.



Uwzględnij:

\- foreground service;

\- trwałe powiadomienie o aktywnym VPN;

\- automatyczne odtwarzanie stanu;

\- zmianę Wi-Fi na dane komórkowe;

\- zmianę danych komórkowych na Wi-Fi;

\- czasową utratę Internetu;

\- odzyskanie Internetu;

\- ubijanie procesu;

\- ponowne uruchomienie telefonu;

\- wycofanie zgody VPN;

\- ręczne wyłączenie VPN przez system.



Zbadaj:

\- Always-on VPN;

\- lockdown VPN;

\- autostart;

\- ograniczenia producentów Androida;

\- ograniczenia baterii;

\- wymagania nowych wersji Androida dotyczące usług działających w tle.



Nie obiecuj nieprzerwanej pracy, jeśli system operacyjny lub producent ogranicza działanie aplikacji.



\---



\# CZĘŚĆ VII. SIEĆ, LOCAL BRIDGE I DOSTĘP DO LAN



\## 17. Dostęp do sieci za serwerem



Jednym z najważniejszych celów jest dostęp do urządzeń w sieci znajdującej się za serwerem SoftEther.



Serwer SoftEther może działać na VPS-ie i być skonfigurowany tak, aby zapewniał dostęp do sieci LAN, np. poprzez Local Bridge.



Aplikacja musi umożliwiać korzystanie z sieci dostępnej przez połączenie VPN.



Oczekiwane zasoby:

\- komputery;

\- serwery;

\- serwery plików;

\- NAS;

\- udziały SMB;

\- drukarki;

\- routery;

\- urządzenia sieciowe;

\- serwery RDP;

\- serwery DNS;

\- inne usługi i urządzenia dostępne po adresach IP.



Nie ograniczaj aplikacji do dostępu wyłącznie do SecureNAT.



Przetestuj oba scenariusze:

1\. serwer SoftEther z SecureNAT;

2\. serwer SoftEther z Local Bridge do sieci LAN.



\## 18. Local Bridge – ważne rozróżnienie



Local Bridge jest konfiguracją po stronie serwera.



Klient Android nie ma konfigurować Local Bridge ani zarządzać nim.



Jeśli serwer ma poprawnie skonfigurowany Local Bridge, klient ma uzyskiwać dostęp do zasobów dostępnych przez ten serwer zgodnie z konfiguracją adresacji i routingu.



Nie twórz fikcyjnego przełącznika „Włącz Local Bridge” w aplikacji, jeżeli nie ma on rzeczywistego odpowiednika technicznego po stronie klienta.



Zamiast tego:

\- wykryj uzyskane parametry sieci;

\- zastosuj prawidłową adresację;

\- zastosuj DNS;

\- skonfiguruj trasy;

\- umożliw dostęp do zdalnych podsieci;

\- pokaż diagnostykę, jeśli sieć nie jest osiągalna.



\## 19. Warstwa L2 i ograniczenia Androida



Sprawdź dokładnie istniejący moduł VLanAndroid.



W aktualnej architekturze projektu występuje użytkowa warstwa pośrednia L2↔L3 i obsługa mechanizmów takich jak:

\- ARP;

\- DHCPv4;

\- IPv6 Neighbor Discovery;

\- IPv6 Router Advertisement;

\- przekazywanie pakietów IPv4 między silnikiem a TUN.



Nie wyciągaj jednak z tego wniosku, że Android udostępnia pełny systemowy adapter Ethernet TAP.



Android VpnService standardowo tworzy interfejs TUN działający na poziomie IP.



W praktyce oznacza to:

\- routing IP jest podstawowym celem;

\- dostęp do hostów przez IP powinien działać;

\- DHCP/DNS i komunikacja IP muszą być prawidłowo obsłużone;

\- pełna przezroczystość L2 nie może być zakładana;

\- surowe ramki Ethernet, pełne broadcasty, VLAN i wszystkie protokoły nie-IP mogą podlegać ograniczeniom.



Nie udawaj pełnej obsługi L2, jeżeli aplikacja ma tylko interfejs TUN.



Zbadaj, które mechanizmy istniejący VLanAndroid już realizuje, a które trzeba poprawić.



Podstawowy cel to maksymalnie dobry, rzeczywisty dostęp do zdalnej sieci LAN na standardowym Androidzie.



Jeśli pełne odwzorowanie zachowania Windowsowego adaptera Ethernet wymaga roota lub modyfikacji systemu, opisz to oddzielnie.



\## 20. DHCP i adresacja



Zbadaj, jak obecny silnik i Androidowy interfejs obsługują DHCP.



Ustal:

\- skąd klient otrzymuje adres IPv4;

\- jak uzyskuje maskę/prefiks;

\- jak uzyskuje adresację IPv6;

\- jak uzyskuje DNS;

\- jak konfigurowane są bramy i trasy;

\- jak zachowuje się połączenie z Local Bridge;

\- jak zachowuje się połączenie z SecureNAT.



Nie dodawaj sztucznej adresacji, jeśli silnik dostarcza właściwe parametry.



Umożliw diagnostykę otrzymanych ustawień.



\---



\# CZĘŚĆ VIII. ROZBUDOWANY MODUŁ ROUTINGU



\## 21. Cel modułu



Utwórz osobny, pełnoprawny moduł konfiguracji routingu.



Ma on rozwiązywać sytuacje, w których klient VPN nie otrzymuje automatycznie tras do wszystkich zdalnych podsieci.



Użytkownik musi mieć możliwość ręcznego dodawania tras statycznych.



Moduł ma działać w praktyce, a nie ograniczać się do wyświetlania zapisanych adresów.



Każda aktywna trasa musi zostać uwzględniona podczas konfiguracji Android VpnService.



\## 22. Tryby routingu



Zaimplementuj następujące tryby:



\### 22.1. Routing automatyczny



Aplikacja wykorzystuje trasy wynikające z konfiguracji i parametrów połączenia, jeśli silnik je udostępnia.



Nie zakładaj, że serwer zawsze przekazuje wszystkie wymagane trasy.



Pobieraj dostępne informacje, analizuj je i konfiguruj odpowiednio interfejs Androida.



\### 22.2. Routing pełny – Full Tunnel



Cały kwalifikujący się ruch IPv4 i IPv6 przechodzi przez tunel VPN.



Uwzględnij:

\- 0.0.0.0/0;

\- ::/0;

\- DNS;

\- zewnętrzny socket transportowy VPN;

\- brak zapętlenia transportu VPN.



Wyświetl ostrzeżenie, gdy włączenie pełnego routingu może odciąć dostęp do niektórych sieci lub usług.



\### 22.3. Routing dzielony – Split Tunnel



Przez VPN przechodzą tylko wybrane podsieci.



Przykład:

\- 192.168.10.0/24 przez VPN;

\- 192.168.20.0/24 przez VPN;

\- pozostały ruch przez zwykłą sieć urządzenia.



\### 22.4. Routing ręczny



Użytkownik samodzielnie definiuje trasy.



Każda trasa powinna być przypisana do konkretnego profilu.



\### 22.5. Routing mieszany



Połącz:

\- trasy otrzymane automatycznie;

\- trasy ręczne;

\- trasy wyłączone lub ignorowane.



Zadbaj o jasną hierarchię i wykrywanie konfliktów.



\## 23. Ręczne trasy statyczne



Dodaj osobny ekran zarządzania trasami.



Użytkownik musi móc:

\- dodać trasę;

\- edytować trasę;

\- usunąć trasę;

\- aktywować trasę;

\- dezaktywować trasę;

\- przypisać ją do profilu;

\- zobaczyć, czy została zastosowana;

\- sprawdzić, czy trasa ma konflikt;

\- zobaczyć, czy wymaga ponownego zestawienia VPN.



Pola trasy:

\- nazwa/etykieta;

\- adres sieci docelowej;

\- prefiks CIDR;

\- rodzina IP;

\- opis;

\- stan aktywności.



Obsłuż IPv4 i IPv6.



Przykłady:

\- 192.168.1.0/24;

\- 192.168.10.0/24;

\- 192.168.20.0/24;

\- 10.0.0.0/8;

\- 172.16.0.0/16;

\- 2001:db8:1234::/48.



Przykład zastosowania:



Serwer SoftEther działa na VPS-ie i daje dostęp do sieci 192.168.10.0/24.



Klient łączy się poprawnie, ale nie ma trasy do tej sieci.



Użytkownik dodaje:



Adres sieci: 192.168.10.0

Prefiks: 24



Aplikacja zapisuje trasę i stosuje ją podczas zestawiania lub aktualizacji interfejsu VPN.



Ruch do 192.168.10.0/24 ma być kierowany przez TUN.



Nie wystarczy zapisać trasy w bazie danych. Musi ona rzeczywiście zostać zastosowana w `VpnService.Builder`.



\## 24. Implementacja tras w Androidzie



Zbadaj i wykorzystaj:

\- `VpnService.Builder.addRoute()`;

\- `VpnService.Builder.excludeRoute()`, jeśli dostępne i potrzebne;

\- dostępne mechanizmy konfiguracji adresów;

\- zachowanie Androida dla tras o różnych prefiksach;

\- zasady najdłuższego dopasowania prefiksu.



Androidowy VpnService przyjmuje docelowe prefiksy tras, a nie jest pełnym odpowiednikiem systemowej tablicy routingu Windows.



Nie zakładaj możliwości ustawienia dowolnego next-hop tak jak w klasycznym systemowym `route add`.



Trasy dodawane do VPN kierują ruch do tunelu. Rzeczywiste przekazywanie go dalej musi zostać zapewnione przez serwer, jego routing lub konfigurację sieci docelowej.



\### Bardzo ważne



Dodanie trasy po stronie Androida nie naprawi automatycznie problemu z routingiem po stronie VPS-a.



Jeżeli zdalny serwer:

\- nie ma trasy do docelowej sieci;

\- nie przekazuje pakietów dalej;

\- nie ma poprawnej konfiguracji Local Bridge;

\- nie ma odpowiedniej trasy zwrotnej;

\- stosuje firewall blokujący ruch;



to sama trasa klienta nie wystarczy.



Aplikacja powinna pomagać w diagnostyce takich sytuacji.



Nie informuj użytkownika, że trasa działa, jeśli nie została faktycznie zastosowana.



\## 25. Walidacja tras



Uwzględnij:

\- walidację adresów IPv4;

\- walidację adresów IPv6;

\- walidację CIDR;

\- wykrywanie błędnego prefiksu;

\- wykrywanie duplikatów;

\- wykrywanie nakładających się tras;

\- wykrywanie tras domyślnych;

\- wykrywanie konfliktów z siecią lokalną;

\- wykrywanie niebezpiecznej konfiguracji;

\- sprawdzanie, czy trasa została zastosowana.



W przypadku błędu pokaż konkretny komunikat.



Nie pozwól, aby błędnie wprowadzona trasa przypadkowo odcinała urządzenie od Internetu bez ostrzeżenia.



\## 26. Zastosowanie zmian routingu



Zmiana tras może wymagać ponownego zestawienia interfejsu TUN.



Zaprojektuj bezpieczny sposób stosowania zmian:

1\. sprawdź konfigurację;

2\. zwaliduj trasy;

3\. przygotuj nowy zestaw parametrów;

4\. poinformuj użytkownika, jeśli konieczne jest krótkie rozłączenie;

5\. ponownie zestaw interfejs;

6\. zastosuj trasy;

7\. sprawdź wynik;

8\. zaktualizuj status w aplikacji.



Jeżeli stosowanie zmian się nie powiedzie, przywróć poprzednią działającą konfigurację, o ile jest to możliwe.



Nie pozostawiaj aplikacji w stanie, w którym UI pokazuje nowe trasy, ale system nadal korzysta ze starych.



\---



\# CZĘŚĆ IX. MODUŁ MONITOROWANIA HOSTÓW PRZEZ PING



\## 27. Cel monitoringu



Zaimplementuj osobny moduł monitorowania dostępności hostów w sieci osiągalnej przez VPN.



To jedna z ważniejszych funkcji dodatkowych aplikacji.



Docelowy scenariusz:



1\. Użytkownik uruchamia aplikację.

2\. Wybiera profil VPN.

3\. Łączy się z serwerem SoftEther znajdującym się na VPS-ie lub osiągalnym przez VPS.

4\. Po zestawieniu połączenia ma dostęp do zdalnej sieci.

5\. Uruchamia monitoring.

6\. Aplikacja sprawdza wskazane hosty przez ICMP Ping, kierując testy do zdalnej sieci przez tunel VPN.

7\. Aplikacja pokazuje, które urządzenia odpowiadają, a które nie.

8\. Monitoring cyklicznie odświeża wyniki.



Monitoring ma sprawdzać urządzenia znajdujące się w sieci dostępnej przez VPN, a nie tylko sam serwer VPN.



\### Rozróżnienie



Nie twórz modułu do zarządzania serwerem VPS.



VPS jest punktem, przez który przebiega połączenie VPN.



Moduł monitorowania ma wykrywać dostępność urządzeń i hostów osiągalnych z klienta przez zestawiony tunel.



\## 28. Lista hostów



Użytkownik musi móc samodzielnie definiować hosty.



Dla każdego hosta przechowuj:

\- identyfikator;

\- nazwę;

\- adres IPv4;

\- adres IPv6;

\- nazwę DNS, jeśli użytkownik jej używa;

\- opis;

\- grupę;

\- przypisany profil VPN;

\- stan monitorowania;

\- interwał;

\- timeout;

\- parametry powiadomień.



Przykład:



| Nazwa | Adres |

|---|---|

| Router | 192.168.10.1 |

| Serwer plików | 192.168.10.10 |

| Serwer RDP | 192.168.10.20 |

| Drukarka | 192.168.10.50 |

| NAS | 192.168.10.100 |



Użytkownik powinien mieć możliwość:

\- dodawania hostów;

\- edytowania;

\- usuwania;

\- kopiowania;

\- grupowania;

\- zmiany kolejności;

\- włączania i wyłączania monitoringu;

\- ręcznego sprawdzania hosta.



Nie wymagaj wpisywania hostów od nowa po każdym połączeniu.



Zachowuj konfigurację między uruchomieniami aplikacji.



\## 29. Monitoring po połączeniu VPN



Monitoring musi być powiązany ze stanem połączenia VPN.



Zaimplementuj następującą logikę:



\### Po zestawieniu VPN

\- sprawdź, czy tunel jest rzeczywiście aktywny;

\- sprawdź dostępność wymaganych tras;

\- uruchom monitoring automatycznie, jeżeli użytkownik włączył tę opcję;

\- rozpocznij wykonywanie testów hostów;

\- aktualizuj wyniki.



\### Po rozłączeniu VPN

\- zatrzymaj testy wymagające zdalnej sieci;

\- oznacz hosty stanem „Brak połączenia VPN”;

\- nie oznaczaj ich automatycznie jako wyłączone;

\- zachowaj poprzednie wyniki;

\- odnotuj czas utraty połączenia.



\### Po ponownym połączeniu VPN

\- sprawdź ponownie trasy;

\- sprawdź DNS;

\- wznow monitoring;

\- aktualizuj statusy;

\- zapisz historię zdarzeń.



Nie pozwól, by monitoring wykonywał fałszywe testy, gdy VPN nie działa.



\## 30. Sprawdzanie hostów przez ICMP Ping



Podstawowym mechanizmem monitorowania ma być ICMP Ping.



Dla każdego testu rejestruj:

\- wysłanie żądania;

\- czas wysłania;

\- otrzymanie odpowiedzi;

\- czas odpowiedzi;

\- timeout;

\- błąd;

\- brak odpowiedzi.



Nie używaj zwykłego `InetAddress.isReachable()` bez sprawdzenia, co rzeczywiście robi na docelowych wersjach Androida.



Nie zakładaj, że aplikacja Android może bez ograniczeń otwierać surowe sockety ICMP.



Zbadaj:

\- uprawnienia raw sockets;

\- możliwości natywnego kodu;

\- dostępność systemowego narzędzia ping;

\- zachowanie tego narzędzia na urządzeniach bez roota;

\- możliwość wymuszenia ruchu przez VPN;

\- zachowanie ICMPv4;

\- zachowanie ICMPv6;

\- ograniczenia producentów Androida.



Nie stosuj rozwiązania, które działa wyłącznie na urządzeniu testowym z dodatkowymi uprawnieniami, jeśli docelowa aplikacja ma działać na standardowych telefonach.



\### 30.1. Ruch przez VPN



To krytyczny wymóg.



Test ping musi być kierowany przez tunel VPN.



Nie może być tak, że:

\- VPN jest aktywny;

\- ping jest wykonywany;

\- ale pakiet wychodzi przez zwykłe Wi-Fi lub LTE.



Zaprojektuj i przetestuj sposób kierowania testów przez VPN.



Jednocześnie pamiętaj, że socket transportowy używany do utrzymywania połączenia VPN musi być chroniony przed zapętleniem.



Nie wywołuj `VpnService.protect()` dla socketu monitorującego bez uzasadnienia, ponieważ spowodowałoby to pominięcie tunelu.



Zastosuj odpowiednie rozdzielenie:

\- transport VPN do serwera – przez sieć bazową;

\- testy hostów zdalnych – przez VPN.



Jeżeli wykorzystujesz natywny mechanizm ping, sprawdź jego routing i rzeczywistą drogę pakietów.



Przygotuj testy potwierdzające, że monitoring przechodzi przez właściwy tunel.



\## 31. Alternatywny monitoring TCP



Jeżeli ICMP jest blokowany lub niedostępny, dodaj możliwość wykorzystania testów TCP.



Użytkownik powinien móc ustawić:

\- adres hosta;

\- port TCP;

\- timeout;

\- liczbę prób;

\- interwał.



Przykłady:

\- port 22 – SSH;

\- port 80 – HTTP;

\- port 443 – HTTPS;

\- port 445 – SMB;

\- port 3389 – RDP.



Wynik testu TCP ma być przedstawiony jako test TCP, a nie jako ICMP Ping.



Pozwól użytkownikowi wybrać metodę sprawdzania dostępności:

\- ICMP;

\- TCP;

\- obie metody.



Dzięki temu można sprawdzić zarówno odpowiedź na ping, jak i dostępność konkretnej usługi.



\## 32. Konfiguracja monitoringu



Użytkownik powinien mieć możliwość ustawienia:



\- częstotliwości testów;

\- timeoutu;

\- liczby prób;

\- równoległości testów;

\- liczby kolejnych nieudanych prób przed oznaczeniem hosta jako niedostępnego;

\- liczby kolejnych udanych prób przed przywróceniem statusu;

\- automatycznego uruchamiania po połączeniu VPN;

\- automatycznego zatrzymywania po rozłączeniu VPN;

\- powiadomień o zmianie statusu;

\- sposobu sprawdzania dostępności.



Zadbaj o ograniczenie zużycia baterii i danych.



Nie twórz nieograniczonej pętli wysyłającej pingi.



Monitoring powinien korzystać z kontrolowanego harmonogramu.



\## 33. Statusy hostów



Każdy host powinien mieć jeden z następujących statusów:



\- DOSTĘPNY;

\- NIEDOSTĘPNY;

\- SPRAWDZANIE;

\- NIEZNANY;

\- BRAK POŁĄCZENIA VPN;

\- BŁĄD;

\- ICMP BLOKOWANE / BRAK ODPOWIEDZI ICMP, jeżeli uda się to wiarygodnie ustalić.



Nie utożsamiaj braku odpowiedzi ICMP z wyłączeniem urządzenia.



Firewall może blokować ping mimo tego, że urządzenie działa.



W takim przypadku pokaż możliwość sprawdzenia usługi przez TCP.



\## 34. Informacje o hostach



Dla każdego hosta wyświetl:



\- nazwę;

\- adres;

\- metodę sprawdzania;

\- aktualny status;

\- ostatni czas odpowiedzi;

\- czas ostatniego sprawdzenia;

\- średni czas odpowiedzi;

\- minimalny czas odpowiedzi;

\- maksymalny czas odpowiedzi;

\- procent utraconych pakietów;

\- liczbę udanych prób;

\- liczbę nieudanych prób;

\- czas ostatniej zmiany statusu;

\- historię dostępności.



W widoku szczegółowym dodaj:

\- wykres opóźnień;

\- historię zdarzeń;

\- historię awarii;

\- historię powrotu do działania;

\- informacje o ostatnim błędzie.



\## 35. Automatyczne wykrywanie hostów – funkcja dodatkowa



Rozważ dodatkową możliwość wykrywania hostów w określonej podsieci.



Przykładowo użytkownik wskazuje:



192.168.10.0/24



Aplikacja może przeprowadzić kontrolowane sprawdzenie adresów w tej podsieci i pokazać hosty, które odpowiedziały.



Nie rób automatycznego skanowania wszystkich możliwych adresów bez wiedzy użytkownika.



Wymagania:

\- funkcja musi być opcjonalna;

\- użytkownik musi wskazać konkretną podsieć;

\- pokaż szacowaną liczbę adresów do sprawdzenia;

\- ogranicz równoległość;

\- zastosuj timeout;

\- zapewnij możliwość przerwania;

\- nie wysyłaj nadmiernej liczby pakietów;

\- wykryte urządzenia pozwól dodać do stałej listy monitorowanych hostów.



Automatyczne wykrywanie nie może zastępować ręcznego zarządzania listą hostów.



\## 36. Historia i powiadomienia



Monitoring powinien zapisywać zdarzenia:

\- host stał się dostępny;

\- host przestał odpowiadać;

\- wzrosło opóźnienie;

\- VPN zostało rozłączone;

\- VPN zostało ponownie połączone;

\- monitoring został zatrzymany;

\- monitoring został wznowiony.



Dodaj opcjonalne powiadomienia Androida.



Przykładowo:



„Serwer NAS przestał odpowiadać”



„Serwer RDP ponownie dostępny – ping 15 ms”



„Połączenie VPN utracone – monitoring wstrzymany”



Użytkownik powinien móc wyłączyć powiadomienia lub wybrać, które zdarzenia mają je generować.



\---



\# CZĘŚĆ X. DNS I SYSTEM NAZW



\## 37. Konfiguracja DNS



Zaimplementuj obsługę DNS otrzymywanego z połączenia VPN.



Użytkownik powinien móc:

\- zobaczyć aktualne serwery DNS;

\- ustawić DNS automatyczny;

\- ustawić DNS ręcznie;

\- przypisać DNS do profilu;

\- sprawdzić rozwiązywanie nazw;

\- sprawdzić, czy DNS jest osiągalny przez tunel.



Uwzględnij:

\- IPv4 DNS;

\- IPv6 DNS;

\- DNS wewnętrzny;

\- domeny lokalne;

\- nazwy hostów w sieci LAN;

\- split DNS, o ile jest możliwy w architekturze Androida;

\- problemy z rozwiązywaniem nazw po zmianie sieci.



Monitoring hostów powinien móc korzystać z nazw DNS, ale nazwa musi być rozwiązywana zgodnie z konfiguracją zdalnej sieci, jeżeli ma to znaczenie.



Dodaj diagnostykę:

\- nazwa;

\- otrzymany adres;

\- użyty DNS;

\- czas zapytania;

\- wynik;

\- błąd.



Nie pokazuj tylko komunikatu „DNS nie działa”.



\---



\# CZĘŚĆ XI. DODATKOWE FUNKCJE KLIENTA SOFTETHER



\## 38. Kompletność względem Windowsowego klienta



W ramach audytu zidentyfikuj wszystkie funkcje Windowsowego SoftEther VPN Client Manager.



Przenieś na Androida wszystkie funkcje, które:

\- są funkcjami klienta;

\- mają techniczny odpowiednik na Androidzie;

\- nie wymagają niedostępnego interfejsu systemowego;

\- mogą zostać zaimplementowane bez naruszania bezpieczeństwa.



Przeanalizuj w szczególności:



\- zaawansowane ustawienia połączeń;

\- profile;

\- obsługę CFG;

\- uwierzytelnianie;

\- certyfikaty;

\- walidację TLS;

\- ustawienia transportu;

\- UDP Acceleration;

\- NAT Traversal;

\- proxy;

\- VPN over ICMP;

\- VPN over DNS;

\- dostępne mechanizmy tunelowania;

\- automatyczne ponowne połączenie;

\- diagnostykę;

\- statystyki;

\- informacje o sesji;

\- dostępne komendy vpncmd dotyczące klienta.



Nie zakładaj, że wszystkie funkcje serwera SoftEther są funkcjami klienta Windows.



Nie twórz na Androidzie funkcji serwerowych tylko dlatego, że są wymienione w dokumentacji SoftEther.



\## 39. Transport i dodatkowe mechanizmy



Zbadaj obsługę następujących funkcji:



\- SSL-VPN;

\- TCP;

\- UDP Acceleration;

\- NAT Traversal;

\- HTTP Proxy;

\- SOCKS Proxy;

\- VPN over ICMP;

\- VPN over DNS;

\- pozostałe mechanizmy transportowe klienta.



Nie oznacza to, że każda z tych funkcji musi zostać bezwarunkowo zaimplementowana.



Najpierw ustal:

1\. czy jest dostępna w oryginalnym kliencie;

2\. czy istnieje w kodzie SoftEther;

3\. czy istnieje w module Android;

4\. czy jest możliwa na Androidzie;

5\. czego wymaga;

6\. jak ją przetestować.



Następnie zaimplementuj możliwe funkcje i odpowiednio oznacz ograniczenia.



Nie dodawaj przełącznika funkcji, która nie działa.



\---



\# CZĘŚĆ XII. INTERFEJS APLIKACJI



\## 40. Ogólne założenia UI



Wykorzystaj Jetpack Compose.



Interfejs ma być:

\- nowoczesny;

\- czytelny;

\- spójny;

\- intuicyjny;

\- responsywny;

\- dostosowany do Androida;

\- odpowiedni do codziennego użytkowania.



Nie odwzorowuj dosłownie starego wyglądu Windowsowego Client Manager.



Odwzoruj jego funkcjonalność, ale przygotuj nowoczesny interfejs mobilny.



Nie umieszczaj wszystkich ustawień na jednym ekranie.



Ustawienia zaawansowane powinny być dostępne w osobnych sekcjach.



\## 41. Ekran główny



Powinien zawierać:



\- aktualny status VPN;

\- nazwę aktywnego profilu;

\- adres serwera;

\- przycisk połącz/rozłącz;

\- czas połączenia;

\- przydzielony adres IPv4;

\- przydzielony adres IPv6;

\- DNS;

\- liczbę wysłanych danych;

\- liczbę odebranych danych;

\- aktualną prędkość transferu, jeśli jest dostępna;

\- skrót do monitoringu;

\- skrót do routingu;

\- skrót do diagnostyki.



Status powinien być jednoznaczny.



\## 42. Ekran profili



Lista profili z możliwością:

\- dodawania;

\- edycji;

\- usuwania;

\- kopiowania;

\- importu;

\- eksportu;

\- oznaczania profilu domyślnego.



Pokaż, który profil jest aktualnie aktywny.



\## 43. Ekran konfiguracji profilu



Podziel ustawienia na sekcje:



1\. Podstawowe.

2\. Uwierzytelnianie.

3\. Certyfikaty.

4\. IPv4.

5\. IPv6.

6\. DNS.

7\. Routing.

8\. Transport.

9\. Zaawansowane.



Zadbaj o walidację danych przed zapisaniem.



\## 44. Ekran routingu



Pokaż:

\- tryb routingu;

\- listę tras automatycznych;

\- listę tras ręcznych;

\- aktywne trasy;

\- wyłączone trasy;

\- konflikty;

\- status zastosowania;

\- przycisk dodania trasy.



Każda trasa powinna być czytelnie opisana.



\## 45. Ekran monitoringu hostów



Pokaż:

\- status VPN;

\- status monitoringu;

\- przycisk uruchomienia/zatrzymania;

\- listę hostów;

\- status każdego hosta;

\- ping;

\- czas ostatniego sprawdzenia;

\- historię;

\- dodawanie hosta;

\- edycję hosta;

\- konfigurację monitoringu.



Przygotuj osobny ekran szczegółów hosta.



\## 46. Ekran diagnostyki



Powinien umożliwiać wyświetlenie:



\- statusu silnika;

\- statusu VPN;

\- serwera;

\- portu;

\- adresacji;

\- DNS;

\- listy tras;

\- dostępności monitorowanych hostów;

\- błędów uwierzytelniania;

\- logów;

\- statystyk transferu.



Dodaj możliwość kopiowania i eksportowania logów.



Nie zapisuj sekretów w logach.



\## 47. Ekran ustawień



Podziel ustawienia na:

\- połączenie;

\- automatyczne ponowne łączenie;

\- działanie w tle;

\- powiadomienia;

\- monitoring;

\- routing;

\- DNS;

\- bezpieczeństwo;

\- diagnostyka.



\---



\# CZĘŚĆ XIII. BEZPIECZEŃSTWO



\## 48. Wymagania bezpieczeństwa



Bezpieczeństwo jest wymaganiem nadrzędnym.



Nie obniżaj bezpieczeństwa w celu przyspieszenia implementacji.



W szczególności:



\- nie wyłączaj weryfikacji certyfikatów jako domyślnego rozwiązania;

\- nie zapisuj haseł jawnie;

\- nie zapisuj kluczy w logach;

\- nie wyświetlaj sekretów w diagnostyce;

\- nie używaj niebezpiecznych algorytmów bez uzasadnienia;

\- nie omijaj walidacji konfiguracji;

\- nie ignoruj błędów TLS;

\- nie pozostawiaj otwartych socketów;

\- nie pozostawiaj aktywnych wątków po rozłączeniu;

\- nie udostępniaj danych profili innym aplikacjom;

\- stosuj bezpieczne uprawnienia plików;

\- stosuj mechanizmy Android Keystore.



\## 49. Bezpieczne zarządzanie sesją



Zadbaj o:

\- kontrolę stanu połączenia;

\- bezpieczne zamykanie tunelu;

\- poprawną obsługę przerwania procesu;

\- obsługę wycofania zgody VPN;

\- brak pozostawionych zasobów;

\- prawidłowe zakończenie wątków;

\- brak wyścigów przy łączeniu i rozłączaniu;

\- ochronę przed wielokrotnym uruchomieniem połączenia;

\- ochronę przed równoległymi próbami rekonfiguracji.



\## 50. Licencje



Przestrzegaj licencji projektu SoftEther oraz wszystkich zależności.



Zachowaj:

\- LICENSE;

\- AUTHORS;

\- NOTICE, jeżeli wymagane;

\- informacje o wykorzystanych bibliotekach;

\- warunki redystrybucji zasobów.



Nie przenoś zasobów do APK bez sprawdzenia ich licencji.



Zwróć szczególną uwagę na ograniczenia zasobów ikon dostarczonych w repozytorium SoftEther.



Przygotuj dokument:



`docs/THIRD\_PARTY\_LICENSES.md`



\---



\# CZĘŚĆ XIV. TESTOWANIE



\## 51. Ogólne zasady



Aplikacja nie jest ukończona tylko dlatego, że:

\- kompiluje się;

\- uruchamia się;

\- pokazuje ekran połączenia;

\- pozwala kliknąć przycisk Connect;

\- zapisuje trasę w bazie.



Każda funkcja musi mieć rzeczywistą implementację.



Każda ważna funkcja musi mieć test.



Wyniki testów dokumentuj.



\## 52. Testy podstawowego połączenia



Przetestuj:

\- poprawne dane;

\- błędne dane;

\- nieistniejący serwer;

\- błędny port;

\- niedostępny serwer;

\- błędny Virtual Hub;

\- błędne hasło;

\- brak Internetu;

\- utratę Internetu;

\- ponowne uzyskanie Internetu;

\- rozłączenie przez użytkownika;

\- wycofanie uprawnień VPN;

\- ponowne uruchomienie aplikacji.



\## 53. Testy uwierzytelniania



Przetestuj:

\- hasło SoftEther;

\- RADIUS;

\- RADIUS z Microsoft NPS;

\- konta domenowe;

\- NT Domain Authentication w obsługiwanej konfiguracji;

\- certyfikaty klienta;

\- błędny certyfikat;

\- wygasły certyfikat;

\- błędne hasło;

\- brak uprawnień użytkownika.



Jeżeli nie masz dostępu do środowiska testowego dla określonej metody, oznacz test jako niewykonany. Nie uznawaj jej automatycznie za działającą.



\## 54. Testy Local Bridge



Przygotuj testowe środowisko z serwerem SoftEther.



Sprawdź:

\- dostęp do adresu LAN;

\- dostęp do komputerów;

\- dostęp do NAS;

\- SMB;

\- RDP;

\- DNS;

\- DHCP;

\- routing między podsieciami;

\- IPv4;

\- IPv6;

\- utratę i odzyskanie połączenia.



Rozróżnij problemy klienta, serwera i sieci docelowej.



\## 55. Testy routingu



Przetestuj:



1\. Full Tunnel IPv4.

2\. Full Tunnel IPv6.

3\. Split Tunnel.

4\. Trasy automatyczne.

5\. Trasy ręczne.

6\. Trasy statyczne IPv4.

7\. Trasy statyczne IPv6.

8\. Nakładające się trasy.

9\. Trasę domyślną.

10\. Konflikt z siecią lokalną.

11\. Zmianę tras podczas aktywnego połączenia.

12\. Ponowne uruchomienie VPN po zmianie tras.

13\. Powrót do poprzedniej konfiguracji po błędzie.



Potwierdź rzeczywistą drogę pakietów, a nie tylko obecność wpisu na ekranie.



\## 56. Testy monitoringu



Przetestuj:

\- host odpowiadający na ping;

\- host nieodpowiadający;

\- host blokujący ICMP;

\- host osiągalny tylko przez VPN;

\- host osiągalny przez TCP;

\- host z adresem IPv4;

\- host z adresem IPv6;

\- host pod nazwą DNS;

\- kilka hostów równocześnie;

\- utratę VPN;

\- odzyskanie VPN;

\- zatrzymanie monitoringu;

\- wznowienie monitoringu;

\- historię statusów;

\- powiadomienia;

\- błędny adres;

\- nieprawidłową trasę.



Szczególnie sprawdź, czy ping rzeczywiście przebiega przez tunel.



\## 57. Testy wydajności



Sprawdź:

\- czas zestawiania połączenia;

\- przepustowość;

\- obciążenie CPU;

\- zużycie RAM;

\- zużycie baterii;

\- stabilność połączenia przez kilka godzin;

\- stabilność monitoringu;

\- zachowanie przy większej liczbie hostów;

\- zachowanie podczas zmiany sieci.



Nie deklaruj wydajności na podstawie pojedynczego testu.



\---



\# CZĘŚĆ XV. KOLEJNOŚĆ REALIZACJI



\## 58. Etap 0 – Audyt projektu i plan techniczny



Cel: dokładne poznanie istniejącego projektu.



Zadania:

1\. Pobierz oficjalne repozytorium.

2\. Sprawdź aktualną gałąź.

3\. Przeczytaj README.

4\. Przeczytaj BUILD\_ANDROID.md.

5\. Przeanalizuj SoftEtherVPN-Android.

6\. Przeanalizuj silnik Cedar i Mayaqua.

7\. Przeanalizuj JNI.

8\. Przeanalizuj VLanAndroid.

9\. Przeanalizuj Windowsowego klienta.

10\. Sporządź macierz funkcji.

11\. Określ ograniczenia Androida.

12\. Przygotuj architekturę rozbudowy.



Wyniki:

\- `docs/AUDIT.md`;

\- `docs/FEATURE\_MATRIX.md`;

\- `docs/ARCHITECTURE.md`;

\- `docs/ROADMAP.md`.



Nie kończ pracy na raporcie. Po jego przygotowaniu kontynuuj realizację projektu, o ile nie ma rzeczywistej przeszkody wymagającej decyzji użytkownika.



\## 59. Etap 1 – Oryginalny projekt i kompilacja



Cel: uzyskanie działającej wersji bazowej.



Zadania:

1\. Przygotuj środowisko.

2\. Zainstaluj wymagane wersje Android SDK.

3\. Zainstaluj NDK.

4\. Zainstaluj CMake.

5\. Przygotuj vcpkg.

6\. Skonfiguruj Gradle.

7\. Zsynchronizuj projekt.

8\. Skompiluj oryginalny APK.

9\. Zainstaluj go na urządzeniu.

10\. Uruchom aplikację.

11\. Sprawdź połączenie z serwerem SoftEther.

12\. Zapisz wyniki.



Nie rozpoczynaj dużej przebudowy przed uzyskaniem działającej wersji bazowej.



Zachowaj możliwość porównania swojej wersji z oryginalnym APK.



\## 60. Etap 2 – Rozbudowa podstawowego klienta



Cel: stabilny klient VPN.



Zadania:

\- poprawna obsługa połączenia;

\- rozłączanie;

\- obsługa błędów;

\- statusy;

\- logi;

\- zarządzanie sesją;

\- prawidłowy cykl życia VpnService;

\- obsługa zmian sieci;

\- działanie w tle.



\## 61. Etap 3 – Profile i uwierzytelnianie



Zadania:

\- zarządzanie profilami;

\- import i eksport CFG;

\- zachowanie nieznanych pól;

\- standardowe hasło;

\- konta domenowe;

\- RADIUS;

\- NPS;

\- NT Domain Authentication;

\- certyfikaty;

\- bezpieczne przechowywanie danych.



\## 62. Etap 4 – IPv4, IPv6, DNS i Local Bridge



Zadania:

\- adresacja;

\- DHCP;

\- IPv4;

\- IPv6;

\- DNS;

\- testy dostępu do LAN;

\- testy SecureNAT;

\- testy Local Bridge;

\- diagnostyka problemów sieciowych.



\## 63. Etap 5 – Rozbudowany routing



Zadania:

\- trasy automatyczne;

\- Full Tunnel;

\- Split Tunnel;

\- routing mieszany;

\- ręczne trasy statyczne;

\- obsługa IPv4;

\- obsługa IPv6;

\- walidacja;

\- konflikty;

\- rzeczywiste zastosowanie tras;

\- diagnostyka.



Etap uznaj za ukończony dopiero po potwierdzeniu ruchu do kilku podsieci.



\## 64. Etap 6 – Monitoring hostów



Zadania:

\- lista hostów;

\- dodawanie i edycja;

\- usuwanie;

\- grupowanie;

\- ICMP Ping;

\- test TCP;

\- monitoring cykliczny;

\- statusy;

\- statystyki;

\- historia;

\- powiadomienia;

\- integracja ze stanem VPN;

\- sprawdzenie prawidłowej drogi pakietów.



\## 65. Etap 7 – Zaawansowane funkcje klienta



Zadania:

\- UDP Acceleration;

\- NAT Traversal;

\- proxy;

\- pozostałe funkcje wykryte w audycie;

\- dodatkowa diagnostyka;

\- zaawansowana konfiguracja;

\- zgodność z ustawieniami Windowsowego klienta.



Realizuj tylko rzeczywiście obsługiwane funkcje.



\## 66. Etap 8 – Integracja systemowa



Zadania:

\- Always-on VPN;

\- działanie w tle;

\- automatyczne łączenie;

\- powiadomienia;

\- obsługa restartu urządzenia;

\- obsługa zmiany sieci;

\- optymalizacja baterii;

\- stabilność.



\## 67. Etap 9 – Testy, poprawki i wydanie



Zadania:

1\. Wykonaj wszystkie testy.

2\. Napraw znalezione błędy.

3\. Zweryfikuj bezpieczeństwo.

4\. Sprawdź licencje.

5\. Usuń niepotrzebne debugowanie.

6\. Przygotuj Release APK.

7\. Sprawdź instalację na urządzeniu.

8\. Przygotuj dokumentację.

9\. Przygotuj listę ograniczeń.

10\. Przygotuj końcową macierz funkcji.



\---



\# CZĘŚĆ XVI. ZASADY PRACY AGENTA



\## 68. Praca z kodem



Pracujesz na rzeczywistym repozytorium.



Obowiązują następujące reguły:



1\. Zawsze najpierw sprawdź istniejącą implementację.

2\. Nie twórz funkcji, które już istnieją.

3\. Nie przepisuj całych modułów bez uzasadnienia.

4\. Nie zmieniaj architektury bez potrzeby.

5\. Nie dodawaj zależności bez uzasadnienia.

6\. Nie wymyślaj API.

7\. Nie wymyślaj metod JNI.

8\. Nie wymyślaj klas ani plików.

9\. Nie pomijaj walidacji.

10\. Nie ukrywaj błędów.

11\. Nie używaj atrap.

12\. Nie zastępuj prawdziwych funkcji symulacją.

13\. Nie usuwaj działających funkcji.

14\. Nie wyłączaj testów, aby uzyskać zielony wynik.

15\. Nie obniżaj bezpieczeństwa.

16\. Nie ignoruj licencji.

17\. Nie zostawiaj niedokończonych wątków.

18\. Nie zostawiaj wycieków pamięci.

19\. Nie zostawiaj nieobsłużonych wyjątków.

20\. Nie deklaruj ukończenia funkcji bez weryfikacji.



\## 69. Zasady wprowadzania zmian



Każda większa zmiana powinna:

\- mieć jasno określony cel;

\- być możliwie mała;

\- być logicznie odseparowana;

\- posiadać obsługę błędów;

\- posiadać test;

\- być udokumentowana.



Po każdej większej zmianie:

1\. skompiluj odpowiedni moduł;

2\. uruchom testy;

3\. sprawdź logi;

4\. sprawdź zachowanie aplikacji;

5\. napraw błędy;

6\. dopiero wtedy przejdź dalej.



Nie zostawiaj projektu w stanie, w którym po kilku zmianach nie wiadomo, która z nich spowodowała regresję.



\## 70. Samodzielność i raportowanie



Nie pytaj użytkownika o informacje, które możesz samodzielnie ustalić z repozytorium, dokumentacji lub kodu.



Nie przerywaj projektu po przygotowaniu planu.



Samodzielnie realizuj kolejne etapy.



Jeśli napotkasz problem:

1\. ustal przyczynę;

2\. przeanalizuj dostępne rozwiązania;

3\. wybierz najbezpieczniejsze;

4\. zaimplementuj;

5\. przetestuj;

6\. opisz wynik.



Zapytaj użytkownika tylko wtedy, gdy decyzja rzeczywiście wymaga jego wyboru i nie da się jej bezpiecznie rozstrzygnąć technicznie.



Regularnie raportuj:

\- wykonane zadania;

\- zmienione pliki;

\- nowe funkcje;

\- wyniki kompilacji;

\- wyniki testów;

\- aktualne ograniczenia;

\- pozostałe zadania.



Nie opisuj jako wykonanej pracy, której faktycznie nie wykonałeś.



\## 71. Zarządzanie projektem



Utrzymuj plik:



`docs/PROJECT\_STATUS.md`



Powinien zawierać:

\- aktualny etap;

\- wykonane zadania;

\- zadania w toku;

\- błędy;

\- ograniczenia;

\- ostatnią udaną kompilację;

\- ostatni udany test;

\- następne zadania.



Utrzymuj również listę zadań, np.:



`docs/TODO.md`



Nie usuwaj zadań tylko dlatego, że są trudne.



Jeśli funkcja jest niemożliwa na standardowym Androidzie, opisz przyczynę i możliwe obejście.



\---



\# CZĘŚĆ XVII. KRYTERIA ODBIORU



\## 72. Podstawowy klient VPN



Aplikacja musi:

\- instalować się jako APK;

\- korzystać z oryginalnego silnika SoftEther;

\- nawiązywać rzeczywiste połączenia;

\- umożliwiać rozłączanie;

\- obsługiwać profile;

\- obsługiwać diagnostykę;

\- działać w tle.



\## 73. Uwierzytelnianie



Musi być zaimplementowane i przetestowane w dostępnym środowisku:

\- hasło SoftEther;

\- obsługiwane metody domenowe;

\- RADIUS/NPS;

\- certyfikaty klienta, jeżeli obsługuje je wybrany silnik i tryb.



Każda metoda, której nie udało się przetestować, musi mieć jawny status.



\## 74. Sieć i routing



Musi być możliwe:

\- korzystanie z IPv4;

\- korzystanie z IPv6, jeżeli tunel i konfiguracja to umożliwiają;

\- korzystanie z DNS;

\- dostęp do hostów w zdalnej sieci;

\- korzystanie z SecureNAT;

\- dostęp do sieci za Local Bridge;

\- używanie tras automatycznych;

\- dodawanie tras ręcznych;

\- korzystanie z tras IPv4 i IPv6;

\- diagnostyka błędów routingu.



\## 75. Monitoring



Musi być możliwe:

\- dodawanie hostów;

\- zapisywanie ich konfiguracji;

\- uruchamianie monitoringu po połączeniu VPN;

\- sprawdzanie dostępności;

\- rzeczywiste testy ICMP, gdy pozwalają na to warunki systemowe;

\- alternatywne testy TCP;

\- prezentowanie czasu odpowiedzi;

\- prezentowanie statusów;

\- zapisywanie historii;

\- zatrzymywanie monitoringu po rozłączeniu VPN;

\- wznowienie po ponownym połączeniu.



\## 76. Końcowa zgodność



Przygotuj końcową macierz zgodności Windows ↔ Android.



Każda funkcja musi otrzymać status i uzasadnienie.



Nie oznaczaj projektu jako pełnego odpowiednika Windowsowego klienta, jeśli występują istotne braki.



Jeżeli pełna zgodność jest niemożliwa z powodu ograniczeń Androida, wyraźnie wskaż:

\- czego brakuje;

\- dlaczego;

\- czy ograniczenie wynika z Androida, silnika czy konfiguracji serwera;

\- czy istnieje obejście;

\- czy obejście wymaga roota.



\---



\# CZĘŚĆ XVIII. KOŃCOWE REZULTATY



\## 77. Pliki i dokumenty



W repozytorium powinny znaleźć się:



\- `docs/AUDIT.md`;

\- `docs/FEATURE\_MATRIX.md`;

\- `docs/ARCHITECTURE.md`;

\- `docs/ROADMAP.md`;

\- `docs/PROJECT\_STATUS.md`;

\- `docs/TODO.md`;

\- `docs/TESTING.md`;

\- `docs/THIRD\_PARTY\_LICENSES.md`;

\- dokumentacja konfiguracji;

\- dokumentacja routingu;

\- dokumentacja monitoringu;

\- dokumentacja ograniczeń Androida.



\## 78. Finalny APK



Przygotuj:

\- APK debug;

\- APK release;

\- informacje o obsługiwanych architekturach;

\- instrukcję instalacji;

\- instrukcję konfiguracji;

\- informacje o wymaganych uprawnieniach.



Zadbaj o odpowiednią obsługę ABI:

\- arm64-v8a;

\- armeabi-v7a, jeśli jest wymagane;

\- x86\_64, jeśli jest wymagane.



Nie deklaruj obsługi ABI, dla którego natywny silnik nie został skompilowany i przetestowany.



\## 79. Końcowy raport



Na koniec przygotuj dokładny raport obejmujący:



1\. Co zostało zaimplementowane.

2\. Co było już w oryginalnym projekcie.

3\. Co zostało zmienione.

4\. Jakie pliki dodano.

5\. Jakie pliki zmodyfikowano.

6\. Jakie funkcje działają.

7\. Jakie funkcje zostały przetestowane.

8\. Jakie testy przeszły.

9\. Jakie testy nie przeszły.

10\. Jakie funkcje są ograniczone przez Androida.

11\. Jakie funkcje wymagają roota.

12\. Jakie funkcje zależą od konfiguracji serwera.

13\. Jak zbudować APK.

14\. Jak zainstalować APK.

15\. Jak utworzyć profil VPN.

16\. Jak skonfigurować routing.

17\. Jak monitorować hosty.

18\. Jak diagnozować problemy.



\## 80. NAJWAŻNIEJSZE ZASADY KOŃCOWE



Priorytety projektu, w kolejności:



1\. Stabilne, rzeczywiste połączenie SoftEther VPN.

2\. Zachowanie jak największej zgodności z Windowsowym SoftEther VPN Client.

3\. Poprawne uwierzytelnianie, w tym domenowe i RADIUS.

4\. Dostęp do sieci LAN za serwerem, także w konfiguracji Local Bridge.

5\. Prawidłowa obsługa IPv4, IPv6 i DNS.

6\. Pełnoprawny moduł automatycznego i ręcznego routingu.

7\. Ręczne trasy statyczne jako rzeczywiście działające rozwiązanie, jeśli trasy automatyczne zawiodą.

8\. Monitoring hostów przez ping przez zestawiony tunel VPN.

9\. Czytelny status dostępności hostów, opóźnienia i historia.

10\. Stabilna praca w tle.

11\. Bezpieczeństwo.

12\. Diagnostyka.

13\. Dopracowany interfejs.

14\. Dokumentacja i finalne APK.



Nie poświęcaj stabilności na rzecz liczby funkcji.



Nie twórz funkcji wyłącznie na pokaz.



Nie uznawaj ekranu w interfejsie za implementację funkcjonalności.



Nie twórz nowego silnika SoftEther.



Nie implementuj funkcji serwerowych.



\*\*Twoim zadaniem jest dostarczenie możliwie kompletnego, stabilnego i rzeczywiście działającego klienta SoftEther VPN na Androida, rozszerzonego o zaawansowane zarządzanie routingiem oraz monitorowanie hostów dostępnych przez VPN.\*\*

