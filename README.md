# DonixScoreBoard

A Java Edition-only Paper plugin that gives Java players a native-dialog selector between two **sidebar** scoreboard providers. Bedrock players are excluded and are left on their normal server scoreboard.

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

## Custom colors, gradients, and shadows

Legacy Sidebar titles and lines use [MiniMessage](https://docs.advntr.dev/minimessage/format.html). You can use exact hex colors, gradients, text decorations, and shadow colors.

The default `legacy.text-prefix` applies a black shadow to the title and every line:

```yaml
legacy:
  text-prefix: "<shadow:#000000:1>"
```

Change the shadow color and opacity, or disable the default shadow with an empty string:

```yaml
legacy:
  text-prefix: "<shadow:#000000:0.65>"
  # text-prefix: ""
```

You can still add individual styles to each title or line:

```yaml
legacy:
  title: "<gradient:#FF00AA:#00D4FF><bold>MY SERVER</bold></gradient>"
  lines:
    - "<#FF3333>Red text"
    - "<#12ABEF>Custom blue text"
    - "<white>Balance: <#55FF55>%vault_eco_balance_formatted%"
    - "<gradient:#FF0000:#00FF00>Gradient text</gradient>"
```

Use `<#RRGGBB>` for custom hex colors, `<gradient:#RRGGBB:#RRGGBB>text</gradient>` for gradients, and `<shadow:#RRGGBB:0.0-1.0>` for a shadow color and opacity. These tags work in the title, static lines, and feature lines. The sidebar renders lines as Adventure components so shadow formatting is preserved.

## Dependencies and compatibility

- Paper 1.21.8+ (native Dialog API required).
- Java 21+.
- TAB plugin required to use **TAB Sidebar** mode. TAB's scoreboard feature must be enabled in its own `config.yml`.
- Floodgate is required for reliable Bedrock detection when using Geyser. Players identified by Floodgate are ignored completely: the plugin does not open dialogs, change their sidebar mode, or assign them a custom scoreboard. Without Floodgate, Geyser Bedrock players cannot be reliably distinguished from Java players.
- PlaceholderAPI is optional for external placeholders in Legacy Sidebar.

## Configuration

Edit `plugins/DonixScoreBoard/config.yml`. The selected mode is saved per UUID and persists across reconnects and restarts. Legacy sidebar title, static lines, feature lines, colors, and text shadow are configurable.

Build with `mvn clean package`. The JAR is generated in `target/`.
