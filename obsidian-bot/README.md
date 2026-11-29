# Obsidian Bot (Fabric 1.21.4, mod kliencki)

Pętla: portal → nether → wykopanie ramy portalu → zebranie obsydianu → `/home` → klik w obsydian w menu →
stanie 5 s → odłożenie do skrzynki → od nowa, aż klikniesz STOP.

## Budowanie
Opcja A (najłatwiejsza): wrzuć folder na GitHub – Actions zbuduje plik `.jar` (zakładka Actions → artifact `obsidianbot`).
Opcja B (lokalnie, Java 21 + Gradle 8.12+): `gradle build` → `build/libs/obsidianbot-1.0.0.jar`.

## Instalacja
Do folderu `mods` w Twoim Minecrafcie (Fabric Loader 0.16+, Fabric API 0.119.2+1.21.4). To mod KLIENTA, nie serwera.

## Użycie
1. Stań blisko portalu do nethera (max 48 bloków), w ekwipunku w hotbarze miej kilof(y).
2. Prawy Shift → GUI. Spójrz na skrzynkę/beczkę i kliknij „Ustaw skrzynkę” (albo zostaw auto = najbliższa po /home).
3. START. STOP zatrzymuje w każdej chwili.

## Założenia
- `/home` otwiera menu, w którym jest ikona obsydianu (bot klika pierwszy slot z obsydianem; jeśli menu się nie otworzy, po prostu czeka na teleport).
- Teleport wykrywany po zmianie wymiaru lub skoku pozycji > 6 bloków.
- Bot zatrzymuje się przy HP < 3 serca, pełnej skrzynce, braku portalu/skrzynki lub utknięciu.
