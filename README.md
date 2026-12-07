# PickpocketPouch 4.1.0

A Paper plugin source project for a configurable pickpocket-style minigame.

## Changes in 4.1.0

- Default target range is 30 blocks. The range check uses squared distance and checks both the target selector and the active session.
- Cooldown begins on the first successful action, not when the selector or target inventory GUI is merely opened or closed.
- The default allow-list contains `xnervuv` (case-insensitive).
- The plugin configuration is included in `src/main/resources/config.yml`.

## Requirements

- Java 25
- Maven 3.9+
- A Paper server matching the Paper API version in `pom.xml` (`26.3.build.255-stable`)

## Build

```bash
mvn clean package
```

The plugin JAR will be created at `target/PickpocketPouch-4.1.0.jar`.

## Install

1. Build the project.
2. Copy `target/PickpocketPouch-4.1.0.jar` into your Paper server's `plugins` folder.
3. Start the server once to create `plugins/PickpocketPouch/config.yml`.
4. If upgrading an existing installation, open its existing `plugins/PickpocketPouch/config.yml` and set `range: 30.0`. Bukkit does not overwrite an existing config when a plugin is updated.
5. Run `/pouch reload` or restart the server.

## Commands

- `/pouch give` — give yourself a pouch (player only)
- `/pouch give <player>` — give a pouch to a player
- `/pouch reload` — reload the configuration

## Permissions

| Permission | Default | Purpose |
|---|---|---|
| `pickpocket.use` | true | Use the pouch |
| `pickpocket.scramble` | true | Use the scramble action |
| `pickpocket.forcedrop` | true | Use the force-drop action |
| `pickpocket.give` | op | Give pouches and reload |
| `pickpocket.immune` | false | Prevent a player from being targeted |

## Configuration notes

- `range`: maximum distance in blocks; set to `30.0` for 30 blocks.
- `cooldown-seconds`: cooldown duration after the first successful inventory action.
- `allowed-players`: names allowed to use the pouch. An empty list allows all players with permission.
- `session-seconds`: maximum duration of a target inventory session.
- `max-steal-amount`: maximum amount taken per click; `0` means the whole stack.

## Notes

This is a rebuilt source implementation based on the uploaded plugin's metadata/configuration and inspected bytecode behavior, not a byte-for-byte recovery of the original author's source. Test it on a staging server before deploying it to a live server. API compatibility depends on the Paper server version.
