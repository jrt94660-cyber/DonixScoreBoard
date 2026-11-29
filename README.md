# DonixScoreBoard

A Paper plugin that lets Java Edition players switch between two scoreboard display modes.

## Modes

- **Tab Scoreboard**: Uses the vanilla player-list score column (the number shown beside player names while holding Tab).
- **Legacy Scoreboard**: Uses the traditional sidebar scoreboard.

## Commands

- `/scoreboard` (aliases: `/sb`, `/boards`) — opens the native Minecraft dialog selector.
- `/scoreboardmode <tab|legacy>` — switches mode directly.

Permission: `donixscoreboard.use` (default: true).

## Compatibility

- Paper 1.21.8+ (Dialog API required).
- Java 21+.
- The selector is Java Edition only. Bedrock players are excluded when Floodgate is installed.

## Configuration

Edit `plugins/DonixScoreBoard/config.yml`. Modes are stored per UUID in the plugin config and persist across reconnects.

Build with `mvn clean package`. The JAR is generated in `target/`.
