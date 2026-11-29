# DonixScoreBoard

A Paper plugin that gives Java Edition players a native-dialog selector between two **sidebar** scoreboard providers.

## Modes

- **TAB Sidebar** — shows the sidebar configured in the TAB plugin. The plugin uses TAB's public API to control its visibility.
- **Legacy Sidebar** — shows this plugin's own traditional sidebar, configured in `config.yml`.

The player list / tablist remains fully managed by the TAB plugin. DonixScoreBoard does not register or modify a player-list objective.

## Command

- `/scb` — opens the native Minecraft dialog selector.

Permission: `donixscoreboard.use` (default: true).

## Legacy Sidebar content

The following lines can be enabled or disabled independently in `config.yml`:

- Money
- Shards
- Kills
- Deaths
- Playtime
- KeyAll
- Teams

Each feature has its own `enabled` setting and configurable `line`. PlaceholderAPI is optional; install it plus the relevant expansions/plugins to resolve external placeholders. The example KeyAll and Team placeholders are generic and must be replaced with placeholders supplied by the plugins you use.

These feature toggles apply to **Legacy Sidebar**. The TAB Sidebar content is configured in TAB's own scoreboard configuration.

## Dependencies and compatibility

- Paper 1.21.8+ (native Dialog API required).
- Java 21+.
- TAB plugin required to use **TAB Sidebar** mode. TAB's scoreboard feature must be enabled in its own `config.yml`.
- Floodgate is optional and used to exclude Bedrock players from this Java-only selector.
- PlaceholderAPI is optional for external placeholders in Legacy Sidebar.

## Configuration

Edit `plugins/DonixScoreBoard/config.yml`. The selected mode is saved per UUID and persists across reconnects and restarts. Legacy sidebar title, static lines, and feature lines are configurable.

Build with `mvn clean package`. The JAR is generated in `target/`.
