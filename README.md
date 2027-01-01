# DEAD STREET: Last Night

A Java Swing 2D top-down survival horror game. Explore a procedurally generated town and forest, find survivors, and escort them to the refugee camp. SQLite stores progress, settings and run history.

## Requirements

- JDK 21 (tested compiler version; the game uses standard Java Swing/AWT and JDBC APIs).
- SQLite JDBC JAR, named `sqlite-jdbc.jar` in this directory, for persistence. Obtain the driver from the [SQLite JDBC project's releases](https://github.com/xerial/sqlite-jdbc/releases). Include any runtime dependencies required by the selected driver release on the classpath. The game can run without SQLite, but saving and history are disabled.

## Compile and run

From the repository directory, in Windows PowerShell:

```powershell
New-Item -ItemType Directory -Force out | Out-Null
javac -cp ".;sqlite-jdbc.jar" -d out *.java
java -cp "out;sqlite-jdbc.jar" ZombieShooter
```

On Linux/macOS:

```bash
mkdir -p out
javac -cp ".:sqlite-jdbc.jar" -d out *.java
java -cp "out:sqlite-jdbc.jar" ZombieShooter
```

Keep running from the same working directory to use the same `deadstreet.db` file. The refactor keeps the original SQLite table definitions and save slot.

## Controls

| Control | Action |
| --- | --- |
| N / C / H / F (title) | New night / continue / history / toggle torch flicker |
| WASD or arrows | Move |
| Shift | Sprint |
| Mouse / left click | Aim / fire rifle |
| R | Reload |
| Right click or F | Requiem revolver |
| Q / C | Adrenaline / riot shield |
| E | Interact or hold to search |
| 1–4 | Dialogue choices |
| Space (repeatedly) | Break free of a grab |
| F5 | Save in camp |
| Esc | Exit dialogue or pause |

## Architecture

- `ZombieShooter`: application entry point.
- `GamePanel`: Swing timer, event listeners and paint lifecycle.
- `GameEngine`: advances the simulation.
- `GameState` and `GameConfig`: shared session data and tuning constants.
- `WorldSystem`: deterministic generation, collision resolution and spatial queries.
- `CombatSystem`: weapons, enemies, projectiles, damage and abilities.
- `DialogueSystem`: NPCs, choices, survivor behavior and loot.
- `GameSession`: new game, save and restore, run recording.
- `GameDatabase`: SQLite schema and JDBC queries/transactions.
- `GameInput` and `GameRenderer`: controls and drawing.
- Entity classes such as `NPC`, `Enemy`, `Bullet` and `Loot`: world and combat data.

Systems use composition and share a single game state on Swing's event-dispatch thread. There is no database schema migration or game balance change in this refactor.

## Smoke tests

Compile the game as above, then in PowerShell:

```powershell
javac -cp out -d out tests/GameSmokeTest.java
java -Djava.awt.headless=true -cp out GameSmokeTest
java -Djava.awt.headless=true -cp "out;sqlite-jdbc.jar" GameSmokeTest --sqlite
```

On Linux/macOS use `out:sqlite-jdbc.jar` for the last command. If your driver needs additional JARs, add them to its classpath.

The first test checks deterministic movement, shooting, reload, world counts, pause, dialogue and offscreen painting. The optional SQLite check uses a temporary database and verifies save/restore, settings, history and deletion; it does not touch your actual saved game.

## Review notes

This is a structural refactor of the working game, not a new gameplay edition. In local headless testing, the original and modular versions matched player position, health, ammunition, score, entity counts, elapsed time and an offscreen frame hash for a 280-frame seeded scenario. Interactive desktop gameplay and real SQLite integration must still be checked on a machine with the driver.
