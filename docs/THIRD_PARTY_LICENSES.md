# THIRD PARTY LICENSES — co realnie wchodzi do APK

Weryfikacja **z drzewa**, nie z pamięci: sprawdzone pliki `LICENSE`/`COPYING`
w repozytorium oraz `share/<port>/copyright` z drzewa vcpkg użytego do buildu
(`SoftEtherVPN-Android/app/.cxx/.../vcpkg_installed/x64-android/share/`).
Kolorem nadrzędnym jest zasada: APK zawiera **statycznie linkowane** biblioteki
natywne + kod Kotlin; nie ma w nim binarek serwera ani zasobów ikon SoftEther.

---

## 1. Rdzeń SoftEther VPN

| Element | Licencja | Dowód |
|---|---|---|
| SoftEther VPN (całe drzewo: `src/Cedar`, `src/Mayaqua`, `src/libhamcore`, `src/bin/hamcore`) | **Apache License 2.0** | `LICENSE:1-4` (nagłówek „Apache License Version 2.0”) |
| Przejście z GPLv2 na Apache-2.0 (2021) | oświadczenie w repo | `Declaration_Switch_License_from_GPL_to_Apache.pdf` (101 512 B, w katalogu głównym) |
| `libhamcore` (osobny plik licencji) | Apache-2.0 | `src/libhamcore/LICENSE:1-4` |
| Zasoby `src/bin/hamcore` (strtable, warning_*.txt, root_certs.dat, eula.txt, legal.txt, ikony w `wwwroot`/`webui`, `vpn16.exe`, `winpcap_installer*.exe`) | Apache-2.0, **z wyjątkiem binarek WinPcap** | `src/bin/hamcore/SOURCES_OF_BINARY_FILES.TXT:1-2` („All binary files on the 'hamcore' directory are free software under the Apache License, Version 2.0. (Except WinPcap binaries.)”), `:57-60` (WinPcap) |
| Noty stron trzecich w zasobach | wymienione w `legal.txt` | `src/bin/hamcore/legal.txt`: BitVisor (1), MS C Runtime (16), PKCS#11/Cryptoki (21), WinPcap (31), libedit (46), libiconv (**LGPL**, 60), ncurses (218), OpenSSL (231), zlib (274) |

**Ważne dla dystrybucji APK.** `hamcore.se2` jest generowany w czasie budowy z
`src/bin/hamcore` (`scripts/gen-hamcore.ps1:70-76`) i pakowany do
`assets/hamcore.se2` (12 163 255 B w zbudowanym APK). Zasób jest tylko
odczytywany przez `libhamcore` w czasie działania (ścieżki ustawia
`nativeSetPaths`, `KT/SeNative.kt:82`), nie jest linkowany. Noty `legal.txt`
i `eula.txt` są częścią archiwum — czyli **materiały licencyjne SoftEther jadą w
APK** i muszą tam pozostać.

## 2. Biblioteki linkowane do `libmayaqua.so` / `libcedar.so` (Android)

| Biblioteka | Wersja/źródło | Licencja | Dowód |
|---|---|---|---|
| OpenSSL 3 | vcpkg port `openssl` (`vcpkg.json`), statycznie do APK | **Apache-2.0** | `...\vcpkg_installed\x64-android\share\openssl\copyright:1-4`; historyczna nota OpenSSL w `src/bin/hamcore/legal.txt:231-260` |
| libsodium | vcpkg port `libsodium` (nagłówek `unofficial-sodium`) | **ISC** | `...\share\libsodium\copyright:1-4` („ISC License, Copyright (c) 2013-2026 Frank Denis”) |
| zlib | vcpkg port `zlib` (na Androidzie wchodzi też przez NDK sysroot, `CMakeLists.txt:58-59`) | **Zlib** | `...\share\zlib\copyright:1-3` |

`vcpkg.json` deklaruje dokładnie trzy zależności: `libsodium`, `openssl`, `zlib`.

## 3. Kod w `3rdparty/` i `src/Mayaqua/3rdparty/`

| Komponent | Licencja | Dowód | Czy w APK Androida |
|---|---|---|---|
| BLAKE2 | **CC0 1.0 Universal** | `3rdparty/BLAKE2/COPYING:1-4` | tak (kompilowany do `libmayaqua`) |
| tinydir | **BSD-2-Clause** | `3rdparty/tinydir/COPYING:1-12` („Copyright (c) 2013-2016, tinydir authors… All rights reserved.” + warunki BSD) | tak (używany przez libhamcore na hoście; w APK tylko jeśli kompilowany — patrz uwaga) |
| cpu_features | **Apache-2.0** | `src/Mayaqua/3rdparty/cpu_features/LICENSE:1-4` | **nie** — `SKIP_CPU_FEATURES` (`CMakeLists.txt:63,70`) |
| liboqs | **MIT** (+ licencje podkomponentów w podkatalogach) | `src/Mayaqua/3rdparty/liboqs/LICENSE.txt:1-8` | **nie** — `OQS_ENABLE OFF` (`CMakeLists.txt:62`) |
| oqs-provider | **MIT** | `src/Mayaqua/3rdparty/oqs-provider/LICENSE.txt:1-4` | **nie** — `SKIP_OQS_PROVIDER` (`CMakeLists.txt:70`) |

Uwaga o tinydir: w drzewie vcpkg-hostowym jest używany przez `hamcorebuilder`
(`scripts/gen-hamcore.ps1:33`), czyli narzędzie budowy, nie kod w APK.

## 4. Warstwa Androida (Kotlin/Compose)

| Zależność | Licencja | Dowód |
|---|---|---|
| Kotlin stdlib, Compose (BOM `2026.05.01`), Material3, `activity-compose`, `lifecycle-*`, `core-ktx`, `ui-tooling` | **Apache-2.0** | deklaracje w `app/build.gradle.kts:173-183`; projekty AndroidX/JetBrains są publikowane na Apache-2.0 |
| `kotlinx-coroutines-test` | **Apache-2.0** | `app/build.gradle.kts:186` (tylko testy) |
| JUnit 4.13.2 | **EPL-1.0** | `app/build.gradle.kts:185` — zakres `testImplementation`, **nie wchodzi do APK** |

## 5. Czego APK **nie** zawiera

| Element | Stan w APK |
|---|---|
| Ikony/logo SoftEther | **nie użyte**: aplikacja ma własne wektory (`res/drawable/ic_launcher_fg_padded.xml`, `ic_state_*.xml`, `ic_tile.xml`, `softether_vpn.xml`; adaptive icon w `res/mipmap-anydpi/ic_launcher.xml`) — brak plików PNG z drzewa SoftEther |
| `vpnserver`, `vpncmd`, `vpnclient`, `vpnbridge` | nie — `src/CMakeLists.txt` nie dodaje ich przy `ANDROID` (`CMakeLists.txt:6-8`) |
| Sterowniki Windows (`*.sys`), `vpn16.exe`, WinPcap | nie — leżą w `src/bin/hamcore` i **nie są** kopiowane do APK przez `gen-hamcore.ps1`? patrz uwaga niżej |
| Biblioteki liboqs/oqs-provider/cpu_features | nie (wyłączone flagami) |

**Uwaga o zawartości `hamcore.se2`.** Skrypt generuje archiwum z **całego**
katalogu `src/bin/hamcore` (`scripts/gen-hamcore.ps1:70-71`), więc archiwum może
zawierać także binaria Windows obecne w tym katalogu (m.in. `vpn16.exe`,
`winpcap_installer*.exe`). Nie są one wykonywane na Androidzie, ale **są
rozpowszechniane** w APK razem z ich notami w `legal.txt`. Jeśli to niepożądane,
należy zawęzić listę plików źródłowych generatora (zmiana w `scripts/gen-hamcore.ps1`
— poza zakresem tej dokumentacji).

## 6. Obowiązki przy redystrybucji

1. **Apache-2.0** (SoftEther, libhamcore, OpenSSL 3, cpu_features): zachować
   `LICENSE`, noty i informację o zmianach w plikach, których dokonano. Aplikacja
   jest zmodyfikowanym klientem Android — nie zmienia plików rdzenia Cedar/Mayaqua
   poza `src/Cedar/VLanAndroid.c` (upstream) i `SoftEtherVPN-Android/**`.
2. **Apache-2.0 + noty stron trzecich**: `legal.txt` i `eula.txt` muszą pozostać
   w archiwum `hamcore.se2` (są).
3. **ISC (libsodium), Zlib (zlib), BSD-2 (tinydir), MIT (liboqs/oqs-provider —
   jeśli kiedyś włączone)**: zachować nagłówki copyright w kodzie/binarkach.
4. **CC0 (BLAKE2)**: brak obowiązków atrybucji, ale zachować plik `COPYING`.
5. **EPL-1.0 (JUnit)**: tylko zależność testowa, nie trafia do APK.
6. **Play Store**: `FOREGROUND_SERVICE_SPECIAL_USE` wymaga deklaracji podtypu
   (jest: `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`, `AndroidManifest.xml:40-42`),
   a `QUERY_ALL_PACKAGES` (`AndroidManifest.xml:7`) — uzasadnienia w konsoli.

## 7. Granice tej weryfikacji

- Nie odczytywano treści PDF `Declaration_Switch_License_from_GPL_to_Apache.pdf`
  (binarny); fakt zmiany licencji potwierdza `LICENSE` (Apache-2.0) i sama
  obecność dokumentu.
- Wersje OpenSSL/libsodium/zlib pochodzą z drzewa vcpkg użytego do buildu
  (porty bez numerów w `vcpkg.json` — wersję wyznacza baseline vcpkg).
- Nie analizowano łańcucha zależności tranzytywnych vcpkg (porty budują własne
  zależności; `share/<port>/copyright` w drzewie vcpkg jest źródłem prawdy przy
  wydaniu).
