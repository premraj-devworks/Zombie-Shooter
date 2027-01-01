# DEAD STREET: Last Night

A 2D top-down survival horror game built with Java Swing and SQLite. Explore a procedurally generated town and forest, rescue survivors, manage limited resources, and return safely to the refugee camp.

## Game features

- Seed-based world generation with roads, buildings, forests, loot and obstacles.
- Twelve survivors to locate, interact with and escort to safety.
- Four enemy types: walkers, spitters, brutes and runners.
- Rifle and revolver combat, ammunition management, reloading, stamina and sprinting.
- Adrenaline boosts, riot shield, enemy grabs and weapon upgrades.
- Dynamic torch lighting, darkness effects, minimap and HUD.
- Dialogue choices, loot searching and camp-based saving.
- SQLite persistence for game progress, survivor state, settings and run history.

## Technology stack

| Technology | Purpose |
| --- | --- |
| Java (JDK 21 tested) | Game logic and object-oriented design |
| Swing | Desktop UI, input events and game loop |
| AWT / Java2D | 2D graphics, animation and lighting |
| SQLite | Local persistent storage |
| Xerial SQLite JDBC 3.55.0.0 | Database access through JDBC |
| Git / GitHub | Version control |

## Getting started

Install a JDK (Java 21 was used during testing) and Git. Confirm that Java and its compiler are available:

```shell
java -version
javac -version
```

Clone the repository:

```shell
git clone https://github.com/premraj-devworks/Zombie-Shooter.git
cd Zombie-Shooter
```

### Windows (PowerShell)

Download the tested SQLite JDBC driver from Maven Central, compile and run:

```powershell
Invoke-WebRequest -Uri "https://repo.maven.apache.org/maven2/org/xerial/sqlite-jdbc/3.55.0.0/sqlite-jdbc-3.55.0.0.jar" -OutFile "sqlite-jdbc.jar"

New-Item -ItemType Directory -Force out | Out-Null
javac -cp ".;sqlite-jdbc.jar" -d out *.java
java -cp "out;sqlite-jdbc.jar" ZombieShooter
```

### Linux / macOS

```bash
curl -fL https://repo.maven.apache.org/maven2/org/xerial/sqlite-jdbc/3.55.0.0/sqlite-jdbc-3.55.0.0.jar -o sqlite-jdbc.jar

mkdir -p out
javac -cp ".:sqlite-jdbc.jar" -d out *.java
java -cp "out:sqlite-jdbc.jar" ZombieShooter
```

The standard [Xerial SQLite JDBC driver](https://github.com/xerial/sqlite-jdbc) includes native libraries for major desktop operating systems. The game can launch without the JDBC JAR, but saving, loading and run history are disabled.

## Controls

| Control | Action |
| --- | --- |
| N (title / end screen) | Start a new night |
| C (title / game over) | Continue from an available save |
| H (title) | View run history |
| F (title) | Toggle torch flicker |
| WASD / arrow keys | Move |
| Shift | Sprint |
| Mouse | Aim |
| Hold left mouse button | Fire rifle |
| Right mouse button / F (gameplay) | Fire revolver |
| R | Reload |
| Q | Adrenaline boost |
| C (gameplay) | Raise / lower riot shield |
| E | Interact or hold to search loot |
| 1–4 | Select dialogue response |
| Space (repeatedly) | Break free of an enemy grab |
| F5 | Save while inside the refugee camp |
| Esc | Exit dialogue, pause / resume, or return from history |
| T (pause / end screen) | Return to title screen |

## Architecture

The game uses object-oriented composition, separate system classes and a shared game state. The Swing event-dispatch thread coordinates input, simulation and drawing. A 16 ms Swing timer schedules updates.

| Class | Responsibility |
| --- | --- |
| `ZombieShooter` | Application entry point and window setup |
| `GamePanel` | Timer, event listeners and painting lifecycle |
| `GameEngine` | Coordinates simulation updates |
| `GameState` / `GameConfig` | Shared session data and game tuning values |
| `WorldSystem` | Deterministic world generation and collision/spatial queries |
| `CombatSystem` | Combat, enemy behavior, abilities and projectiles |
| `DialogueSystem` | NPC behavior, dialogue and loot interactions |
| `GameSession` | New games, save/restore and run recording |
| `GameDatabase` | SQLite schema, prepared statements and transactions |
| `GameInput` | Keyboard and mouse controls |
| `GameRenderer` | World graphics, lighting, HUD and menus |
| Entity classes | NPCs, enemies, bullets, loot, buildings and other world objects |

### Persistence

The game creates `deadstreet.db` in the current working directory. Keep launching from the same directory to continue from your existing save. Progress can be saved at the refugee camp.

The database stores:

- `save_game`: player statistics, world seed, inventory and progress.
- `survivor_state`: survivor positions, health and state.
- `world_changes`: searched loot and changed fake corpses.
- `run_history`: completed run outcomes and scores.
- `settings`: saved gameplay preferences.

Save replacement uses a database transaction to keep the related records consistent. Local database files and compiled output are excluded from version control.

## Testing

Compile the game first, then compile and run the smoke tests.

### Windows (PowerShell)

```powershell
javac -cp out -d out tests/GameSmokeTest.java
java "-Djava.awt.headless=true" -cp out GameSmokeTest
java "-Djava.awt.headless=true" -cp "out;sqlite-jdbc.jar" GameSmokeTest --sqlite
```

### Linux / macOS

```bash
javac -cp out -d out tests/GameSmokeTest.java
java -Djava.awt.headless=true -cp out GameSmokeTest
java -Djava.awt.headless=true -cp "out:sqlite-jdbc.jar" GameSmokeTest --sqlite
```

### Verification results

| Check | Result |
| --- | --- |
| Java compilation | Passed |
| Seeded gameplay, movement and world generation | Passed |
| Combat and reloading | Passed |
| Pause and dialogue | Passed |
| Headless rendering | Passed |
| Original/modular gameplay parity (280 seeded frames) | Passed |
| SQLite save, load, settings, run history and deletion | Passed on Windows with Xerial JDBC 3.55.0.0 |

The parity test matched the original and modular versions on player position, health, ammunition, score, entity counts, elapsed time and the rendered frame hash in the tested scenario. The SQLite smoke test uses a temporary database rather than your actual saved game.

Automated tests do not replace a complete interactive playthrough.

