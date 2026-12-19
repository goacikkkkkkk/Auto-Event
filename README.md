# Auto-Event (Minecraft 1.21.4, Fabric)

Bot kliencki. Idzie do najblizszego moba (Baritone), staje 1 kratke od niego i bije go aura ThunderHacka.

## Komendy
| Komenda | Dzialanie |
|---|---|
| `/start` | start: idzie do najblizszego moba, **ignoruje wszystkich graczy**, przy 1 kratce staje i bije |
| `/stop` | zatrzymuje wszystko |
| `/auto eat on` / `/auto eat off` (lub `of`) | wlacza/wylacza auto-jedzenie (je od 9,5 kurczaka, czyli glod 19/20) |
| `/odkladanie on` / `off` (lub `of`) | **on**: po smierci bota (i odrodzeniu) bot sam odklada zdobyte rzeczy do enderchesta. **off**: nic nie odklada |
| `/odkladanie` | odklada zdobyte rzeczy do enderchesta od razu |
| `/autoevent mobs hostile` / `all` | cele: tylko wrogie moby (domyslnie) albo wszystkie (bez wiesniakow, golemow, oswojonych) |

## Ustawienia aury (ustawiane automatycznie przy /start)
Range 2,5, ClientLook (rotate client), SmartCrit, OnlyCrit, AutoJump (podczas bicia), AutoWeapon, PauseWhileEating,
Players OFF, DisableOnDeath OFF.

## Wymagane mody (folder `mods`)
- Fabric Loader >= 0.16, **Fabric API 0.119.2+1.21.4**
- **Baritone** w wersji 1.21.4 (Fabric)
- **ThunderHack** dzialajacy na 1.21.4 (opcjonalny: bez niego mod uzywa wbudowanej, prostszej aury o tych samych zasadach)

Mod laczy sie z Baritone i ThunderHackiem przez refleksje, wiec nie sa potrzebne do kompilacji.

## Jak "prezenty" sa rozpoznawane
Przy pierwszym `/start` mod zapamietuje Twoj ekwipunek. Wszystko ponad to (zdobyte przedmioty) jest odkladane do enderchesta.
Bot zbiera tez przedmioty wyrzucone przez moby w promieniu 8 blokow. Baritone ma wylaczone niszczenie i stawianie blokow.

## Budowanie
`./gradlew build` -> `build/libs/auto-event-1.0.0.jar`. GitHub Actions robi to samo i wystawia plik w Releases -> latest.
