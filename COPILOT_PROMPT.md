Repozytorium zawiera kompletny projekt moda Fabric do Minecrafta 1.21.4 ("Auto-Event"). Twoje zadanie: doprowadz go do stanu, w ktorym `./gradlew build` przechodzi, a GitHub Actions wystawia gotowy plik `auto-event-1.0.0.jar` w Releases (tag `latest`).

Kroki:
1. Uruchom `./gradlew build`. Napraw KAZDY blad kompilacji i konfiguracji (Loom `1.9-SNAPSHOT`, Gradle 8.11.1, Java 21, Minecraft 1.21.4, mappings yarn `1.21.4+build.8`, Fabric API `0.119.2+1.21.4` - jesli ktoras wersja nie istnieje, wybierz najblizsza istniejaca dla 1.21.4 i zaktualizuj `gradle.properties`).
2. Zachowaj architekture: Baritone i ThunderHack NIE moga byc zaleznosciami kompilacji - klasa `Ext` laczy sie z nimi wylacznie przez refleksje. Nie dodawaj ich do build.gradle.
3. Nie zmieniaj zachowania bota. Wymagania, ktore musza dzialac:
   - `/start`: bot idzie (Baritone, GoalNear) do najblizszego moba, calkowicie ignorujac graczy; gdy jest 1 kratke od moba, zatrzymuje sie i go bije.
   - Bicie robi aura ThunderHacka (modul "Aura") z ustawieniami: Range 2, ClientLook (rotate client), SmartCrit, OnlyCrit, AutoJump, AutoWeapon, PauseWhileEating; Players wylaczone. Gdy ThunderHack nie jest zaladowany, dziala klasa `Fallback`.
   - `/stop` zatrzymuje wszystko.
   - `/auto eat on` i `/auto eat off` (oraz `/auto eat of`) przelaczaja auto-jedzenie.
   - `/odkladanie`: bot podchodzi do enderchesta i odklada wszystkie zdobyte przedmioty. Dzieje sie to tez automatycznie dopiero po smierci bota (po odrodzeniu).
4. Sprawdz, ze `.github/workflows/build.yml` buduje projekt i publikuje jar do Releases (tag `latest`) oraz do Artifacts.
5. Wszystkie poprawki wrzuc do jednego pull requesta do `main`, w opisie podaj, co naprawiono i skad pobrac jar.
