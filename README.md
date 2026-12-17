# Mariusz Runner

Aplikacja do biegania na Androida 10+. Ustawiasz czas w minutach, biegniesz, gong oznajmia koniec,
a historia pokazuje, czy w tym samym czasie przebiegasz więcej. Dane zostają w telefonie.

## Instalacja

Pobierz `mariusz-runner.apk` z [najnowszego wydania](../../releases/latest) i otwórz go na telefonie.
Na Xiaomi ustaw potem autostart, baterię bez ograniczeń i wyświetlanie na ekranie blokady
(aplikacja pokaże, gdzie to jest).

## Nowe wydanie

1. Tylko za pierwszym razem: w Settings → Secrets and variables → Actions dodaj sekrety
   `KEYSTORE_BASE64` (`tools/setup-signing.sh klucz` kopiuje wartość do schowka) i
   `KEYSTORE_PASSWORD` (`tools/setup-signing.sh haslo`). Zrób kopię katalogu z kluczem.
2. `git tag v0.1.0 && git push origin v0.1.0`. GitHub Actions zbuduje APK i doda go do wydań.

## Kod

- `core/`: logika bez Androida (pomiar, automatyczna pauza, porównania, przypomnienia), z testami.
- `WorkoutService`: pomiar GPS w tle i powiadomienie.
- `WorkoutStore`: historia w SQLite, eksport i import.
- `ui/`: ekrany w Jetpack Compose.
- `tools/make_sounds.py`: generuje dźwięki z `res/raw`.

Budowanie lokalne: JDK 17, Android SDK 35, Gradle 8.11.1, `gradle testDebugUnitTest assembleDebug`.
