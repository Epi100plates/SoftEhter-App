# SoftEther VPN — klient Android

Aplikacja Android (Kotlin + Compose, `VpnService`) zbudowana na silniku SoftEther VPN
5.02 Build 5192 z tego repozytorium. Ten plik jest punktem wejścia — pełna
dokumentacja leży w `docs/`, instrukcja budowania w `BUILD_ANDROID.md`.

## Gotowe APK

| Plik | ABI | Rozmiar |
| --- | --- | --- |
| `releases/softether-vpnclient-1.0-arm64-v8a-release.apk` | arm64-v8a (telefony) | 42,6 MB |
| `releases/softether-vpnclient-1.0-x86_64-release.apk` | x86_64 (emulator, Chromebook) | 43,2 MB |

Instalacja:

```powershell
adb install -r releases\softether-vpnclient-1.0-arm64-v8a-release.apk
```

`applicationId` = `org.softether.android`, `minSdk` 29, `targetSdk` 35, `compileSdk` 36.
Warianty `release` są podpisane kluczem debug — to build testowy, nie do dystrybucji
w sklepie.

## Co robi aplikacja

- Uwierzytelnianie: hasło użytkownika, anonimowe, certyfikat klienta PKCS#12/PEM.
- Routing: 5 trybów (bez VPN, cały ruch, tylko trasy serwera, ręczne trasy, mieszany
  z obejściami), trasy per-aplikacja, walidacja i wykrywanie konfliktów CIDR.
- Monitoring: cykliczne sondowanie hostów, progi i histereza, powiadomienia,
  historia, sparkline; diagnostyka (DNS, ping natywny, log w aplikacji i eksport).
- Profile: wiele profili, import/eksport plików `.vpn`/`.cfg`, zachowanie nieznanych
  kluczy, starting przy starcie systemu, widget i kafelek szybkich ustawień.
- Praca w tle: foreground service z powiadomieniem, retry z backoffem,
  auto-reconnect po powrocie sieci.

## Dokumentacja

- [`docs/FEATURE_MATRIX.md`](docs/FEATURE_MATRIX.md) — mapa funkcji Plan.md → stan implementacji.
- [`docs/TEST_REPORT.md`](docs/TEST_REPORT.md) — raport z testów na urządzeniu (emulator Android 14 + serwer SoftEther).
- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md), [`docs/CONFIGURATION.md`](docs/CONFIGURATION.md),
  [`docs/ROUTING.md`](docs/ROUTING.md), [`docs/MONITORING.md`](docs/MONITORING.md) — opis modułów.
- [`docs/ANDROID_LIMITATIONS.md`](docs/ANDROID_LIMITATIONS.md) — ograniczenia platformy i silnika.
- [`docs/TODO.md`](docs/TODO.md) — znane braki i defekty.
- [`docs/Plan.md`](docs/Plan.md) — specyfikacja, według której powstała aplikacja.

## Budowanie

Wymagania i komendy: [`BUILD_ANDROID.md`](BUILD_ANDROID.md). Testy jednostkowe:

```powershell
cd SoftEtherVPN-Android
.\gradlew.bat :app:testDebugUnitTest
```
