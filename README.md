# Obsidian Bot (Fabric 1.21.4)

## Jak dostac .jar (najprosciej, bez instalowania czegokolwiek)
1. Zaloz konto na github.com i utworz nowe repo (np. `obsibot`).
2. Wrzuc do niego CALA zawartosc tego folderu (razem z ukrytym folderem `.github`).
   Najlatwiej: "Add file > Upload files" i przeciagnij wszystko.
3. Wejdz w zakladke **Actions** -> workflow **build** -> po ok. 2-3 minutach kliknij ostatni run.
4. Na dole w **Artifacts** pobierz `obsibot-jar` (zip z gotowym `obsibot-1.1.0.jar`).
5. Wrzuc jar do `.minecraft/mods/` razem z **Fabric Loader** i **Fabric API** dla 1.21.4.

## Budowanie lokalnie
Zainstaluj JDK 21 i Gradle 8.12, potem w tym folderze:  `gradle build`
Jar bedzie w `build/libs/obsibot-1.1.0.jar` (NIE ten z `-sources`).

## Uzycie
- **M** - menu (ustawienia + START/STOP). Mozna przebindowac w Opcje > Sterowanie > Obsidian Bot.
- **K** - szybkie wlaczenie/wylaczenie bota. Tez do przebindowania.
- Ustawienia zapisuja sie w `config/obsibot.json`.
