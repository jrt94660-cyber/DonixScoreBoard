package com.donix.scoreboard;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.ActionButton;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import io.papermc.paper.scoreboard.numbers.NumberFormat;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import java.io.File;
import org.bukkit.scheduler.BukkitTask;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.connection.PlayerGameConnection;

import java.lang.reflect.Method;
import java.util.*;

public final class DonixScoreBoard extends JavaPlugin implements Listener {
    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final List<String> FEATURES = List.of("money", "shards", "kills", "deaths", "playtime", "keyall", "teams");
    private final Map<UUID, Mode> modes = new HashMap<>();
    private final Map<UUID, Scoreboard> legacyBoards = new HashMap<>();
    private final Map<UUID, Scoreboard> originalBoards = new HashMap<>();
    private BukkitTask refreshTask;
    private FileConfiguration scoreboardConfig;
    private File scoreboardFile;
    private final Set<UUID> hiddenPlayers = new HashSet<>();

    private enum Mode { TAB_SIDEBAR, LEGACY }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        enforceTabDefault();
        resetPlayerModesOnStartup();
        loadScoreboardConfig();
        getServer().getPluginManager().registerEvents(this, this);

        if (getServer().getPluginManager().isPluginEnabled("Geyser-Spigot")
            && !getServer().getPluginManager().isPluginEnabled("floodgate")) {
            getLogger().warning("Geyser is installed without Floodgate. Bedrock players cannot be reliably identified; install Floodgate to keep them excluded.");
        }

        if (getCommand("scb") == null) {
            getLogger().severe("Command 'scb' is missing from plugin.yml. Disabling DonixScoreBoard.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        getCommand("scb").setExecutor((sender, command, label, args) -> {
            if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
                if (!sender.hasPermission("donixscoreboard.reload")) {
                    sender.sendMessage(Component.text("You do not have permission to reload DonixScoreBoard."));
                    return true;
                }
                reloadConfig();
                enforceTabDefault();
                loadScoreboardConfig();
                if (refreshTask != null) refreshTask.cancel();
                refreshTask = Bukkit.getScheduler().runTaskTimer(this,
                    () -> Bukkit.getOnlinePlayers().forEach(this::render), 1L,
                    Math.max(1L, getConfig().getLong("refresh-interval", 20L)));
                Bukkit.getOnlinePlayers().forEach(player -> {
                    if (!isBedrock(player)) render(player);
                });
                sender.sendMessage(Component.text("DonixScoreBoard configuration reloaded."));
                getLogger().info(sender.getName() + " reloaded the configuration.");
                return true;
            }
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Players only. Use /scb reload from console.");
                return true;
            }
            if (!player.hasPermission("donixscoreboard.use")) {
                player.sendMessage(message("no-permission"));
                return true;
            }
            // Bedrock players are intentionally ignored by this Java-only plugin.
            if (isBedrock(player)) return true;
            openSelector(player);
            return true;
        });

        if (getCommand("sb") == null) {
            getLogger().severe("Command 'sb' is missing from plugin.yml. Disabling DonixScoreBoard.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        getCommand("sb").setExecutor((sender, command, label, args) -> {
            if (!(sender instanceof Player player)) { sender.sendMessage("Players only."); return true; }
            if (!player.hasPermission("donixscoreboard.use")) { player.sendMessage(message("no-permission")); return true; }
            if (!isBedrock(player)) toggleVisibility(player);
            return true;
        });

        refreshTask = Bukkit.getScheduler().runTaskTimer(this,
            () -> Bukkit.getOnlinePlayers().forEach(this::render), 1L,
            Math.max(1L, getConfig().getLong("refresh-interval", 20L)));

        Bukkit.getOnlinePlayers().forEach(this::loadPlayer);
        getLogger().info("DonixScoreBoard enabled.");
    }

    @Override
    public void onDisable() {
        if (refreshTask != null) refreshTask.cancel();
        for (Player player : Bukkit.getOnlinePlayers()) {
            Scoreboard original = originalBoards.get(player.getUniqueId());
            if (original != null) player.setScoreboard(original);
            setTabSidebarVisible(player, true);
        }
        legacyBoards.clear();
        originalBoards.clear();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        long delayTicks = Math.max(0L, scoreboardConfig.getLong("scoreboard.delay-on-join-milliseconds", 0L)) / 50L;
        Bukkit.getScheduler().runTaskLater(this, () -> loadPlayer(event.getPlayer()), delayTicks);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        modes.remove(id);
        hiddenPlayers.remove(id);
        legacyBoards.remove(id);
        originalBoards.remove(id);
    }

    private void resetPlayerModesOnStartup() {
        // Mode selections are session-specific: every server/plugin startup begins in TAB mode.
        getConfig().set("player-modes", null);
        getConfig().set("players", null); // Remove legacy mode storage so it cannot override the TAB startup default.
        saveConfig();
    }

    private void enforceTabDefault() {
        // Migrate existing installations whose bundled/default config still says LEGACY.
        if (!"TAB_SIDEBAR".equalsIgnoreCase(getConfig().getString("default-mode", ""))) {
            getConfig().set("default-mode", "TAB_SIDEBAR");
            saveConfig();
        }
    }

    private void loadPlayer(Player player) {
        if (isBedrock(player)) return;
        originalBoards.putIfAbsent(player.getUniqueId(), player.getScoreboard());
        String stored = getConfig().getString("player-modes." + player.getUniqueId());
        if (stored == null) {
            String legacyStored = getConfig().getString("players." + player.getUniqueId());
            if (legacyStored != null && !legacyStored.contains(".")) {
                stored = legacyStored;
                getConfig().set("player-modes." + player.getUniqueId(), stored);
            }
        }
        Mode mode;
        try {
            mode = stored == null
                ? Mode.valueOf(getConfig().getString("default-mode", "TAB_SIDEBAR").toUpperCase(Locale.ROOT))
                : Mode.valueOf(stored);
        } catch (IllegalArgumentException ex) {
            mode = Mode.TAB_SIDEBAR;
        }
        modes.put(player.getUniqueId(), mode);
        if (mode == Mode.TAB_SIDEBAR && !isTabSidebarAvailable()) {
            getLogger().warning("TAB Sidebar mode is saved for " + player.getName()
                + " but TAB's scoreboard feature is unavailable. Falling back to Legacy Sidebar.");
            modes.put(player.getUniqueId(), Mode.LEGACY);
        }
        boolean hidden = scoreboardConfig.getBoolean("scoreboard.hidden-by-default", false);
        String visibilityPath = "scoreboard.player-visibility." + player.getUniqueId();
        if (scoreboardConfig.getBoolean("scoreboard.remember-toggle-choice", true) && scoreboardConfig.contains(visibilityPath)) hidden = !scoreboardConfig.getBoolean(visibilityPath);
        if (hidden) hiddenPlayers.add(player.getUniqueId()); else hiddenPlayers.remove(player.getUniqueId());
        render(player);
    }

    private void toggleVisibility(Player player) {
        UUID id = player.getUniqueId();
        if (hiddenPlayers.contains(id)) hiddenPlayers.remove(id); else hiddenPlayers.add(id);
        if (scoreboardConfig.getBoolean("scoreboard.remember-toggle-choice", true)) {
            scoreboardConfig.set("scoreboard.player-visibility." + id, !hiddenPlayers.contains(id));
            saveScoreboardConfig();
        }
        render(player);
        player.sendMessage(mm(hiddenPlayers.contains(id) ? "<gray>Scoreboard hidden." : "<green>Scoreboard shown."));
    }

    private void setMode(Player player, Mode mode) {
        if (mode == Mode.TAB_SIDEBAR && !isTabSidebarAvailable()) {
            player.sendMessage(message("tab-unavailable"));
            return;
        }
        modes.put(player.getUniqueId(), mode);
        getConfig().set("player-modes." + player.getUniqueId(), mode.name());
        saveConfig();
        render(player);
        String display = mode == Mode.TAB_SIDEBAR ? "TAB Sidebar" : "Legacy Sidebar";
        player.sendMessage(message("switched").replaceText(b -> b.matchLiteral("%mode%").replacement(display)));
    }

    private void openSelector(Player player) {
        Mode current = modes.getOrDefault(player.getUniqueId(), Mode.TAB_SIDEBAR);
        List<ActionButton> buttons = new ArrayList<>();
        String modeButtonLabel = current == Mode.TAB_SIDEBAR
            ? "Currently using: TAB Sidebar  →  Switch to Legacy"
            : "Currently using: Legacy Sidebar  →  Switch to TAB";
        buttons.add(ActionButton.builder(Component.text("▶ " + modeButtonLabel))
            .action(DialogAction.customClick(Key.key("donixscoreboard", "mode_switch"), null)).build());

        if (current == Mode.LEGACY) {
            for (String feature : FEATURES) {
                boolean enabled = isFeatureEnabled(player, feature);
                String label = feature.substring(0, 1).toUpperCase(Locale.ROOT) + feature.substring(1);
                buttons.add(ActionButton.builder(Component.text(label + ": " + (enabled ? "ON" : "OFF")))
                    .action(DialogAction.customClick(Key.key("donixscoreboard", "feature_" + feature), null)).build());
            }
        }

        Dialog dialog = Dialog.create(builder -> builder.empty()
            .base(DialogBase.builder(Component.text("Scoreboard Settings"))
                .canCloseWithEscape(true)
                .build())
            .type(DialogType.multiAction(buttons, null, 1))
        );
        player.showDialog(dialog);
    }

    @EventHandler
    public void onDialogClick(PlayerCustomClickEvent event) {
        if (!(event.getCommonConnection() instanceof PlayerGameConnection connection)) return;
        Player player = connection.getPlayer();
        if (!player.hasPermission("donixscoreboard.use") || isBedrock(player)) return;
        String key = event.getIdentifier().value();
        if (key.equals("mode_switch")) {
            Mode current = modes.getOrDefault(player.getUniqueId(), Mode.TAB_SIDEBAR);
            setMode(player, current == Mode.TAB_SIDEBAR ? Mode.LEGACY : Mode.TAB_SIDEBAR);
            openSelector(player);
        } else if (key.startsWith("feature_")) {
            String feature = key.substring("feature_".length());
            if (FEATURES.contains(feature) && modes.getOrDefault(player.getUniqueId(), Mode.LEGACY) == Mode.LEGACY) {
                String path = "player-features." + player.getUniqueId() + "." + feature;
                getConfig().set(path, !isFeatureEnabled(player, feature));
                saveConfig();
                render(player);
                openSelector(player);
            }
        }
    }

    private void render(Player player) {
        if (!player.isOnline() || isBedrock(player)) return;
        UUID id = player.getUniqueId();
        if (!scoreboardConfig.getBoolean("scoreboard.enabled", true) || hiddenPlayers.contains(id)) {
            Scoreboard original = originalBoards.computeIfAbsent(id, ignored -> player.getScoreboard());
            player.setScoreboard(original);
            setTabSidebarVisible(player, false);
            return;
        }
        Mode mode = modes.getOrDefault(id, Mode.TAB_SIDEBAR);
        Scoreboard original = originalBoards.computeIfAbsent(id, ignored -> player.getScoreboard());

        if (mode == Mode.LEGACY && getActiveScoreboardKey() == null) {
            player.setScoreboard(original);
            setTabSidebarVisible(player, false);
            return;
        }

        if (mode == Mode.TAB_SIDEBAR) {
            player.setScoreboard(original);
            if (!setTabSidebarVisible(player, true)) {
                getLogger().warning("Could not enable TAB Sidebar for " + player.getName()
                    + "; reverting to Legacy Sidebar.");
                modes.put(id, Mode.LEGACY);
                getConfig().set("player-modes." + id, Mode.LEGACY.name());
                saveConfig();
                renderLegacy(player);
            }
            return;
        }
        setTabSidebarVisible(player, false);
        renderLegacy(player);
    }

    private void renderLegacy(Player player) {
        if (Bukkit.getScoreboardManager() == null) {
            getLogger().severe("Cannot create Legacy Sidebar: the server scoreboard manager is unavailable.");
            return;
        }
        String layoutKey = getActiveScoreboardKey();
        if (layoutKey == null) return;
        String layoutPath = "scoreboard.scoreboards." + layoutKey;

        Scoreboard board = legacyBoards.computeIfAbsent(player.getUniqueId(),
            ignored -> Bukkit.getScoreboardManager().getNewScoreboard());

        String title = scoreboardConfig.getString(layoutPath + ".title", "<aqua>Scoreboard");
        Objective sidebar = board.getObjective("dx_side");
        if (sidebar == null) {
            sidebar = board.registerNewObjective("dx_side", Criteria.DUMMY, mm(translateFormatting(expand(player, title))));
        } else {
            sidebar.displayName(mm(expand(player, translateFormatting(title))));
        }
        sidebar.setDisplaySlot(DisplaySlot.SIDEBAR);
        // Hide the default red score values shown at the right of each sidebar line.
        sidebar.numberFormat(NumberFormat.blank());

        List<String> lines = new ArrayList<>(scoreboardConfig.getStringList(layoutPath + ".lines"));
        if (lines.isEmpty()) {
            getLogger().warning("scoreboard.yml has no lines under " + layoutPath + ".lines; using config.yml legacy.lines as fallback.");
            lines = new ArrayList<>(getConfig().getStringList("legacy.lines"));
        }
        // Clear the previous objective entries and only the line teams owned by this plugin.
        for (String entry : new HashSet<>(board.getEntries())) {
            if (sidebar.getScore(entry).isScoreSet()) sidebar.getScore(entry).resetScore();
        }
        for (Team team : new HashSet<>(board.getTeams())) {
            if (team.getName().startsWith("dxl")) team.unregister();
        }

        // Apply the per-player feature switches to the configured scoreboard.yml layout.
        // Static/custom lines remain visible; recognized feature lines are omitted when OFF.
        lines.removeIf(raw -> {
            String feature = detectFeature(raw);
            return feature != null && !isFeatureEnabled(player, feature);
        });

        int score = lines.size();
        for (int i = 0; i < lines.size(); i++) {
            String raw = lines.get(i);
            String teamName = "dxl" + Integer.toString(i, 36);
            String entry = uniqueEntry(i);
            Team lineTeam = board.registerNewTeam(teamName);
            lineTeam.addEntry(entry);
            lineTeam.prefix(mm(translateFormatting(expand(player, raw))));
            sidebar.getScore(entry).setScore(score--);
        }
        player.setScoreboard(board);
    }

    private String getActiveScoreboardKey() {
        org.bukkit.configuration.ConfigurationSection layouts =
            scoreboardConfig.getConfigurationSection("scoreboard.scoreboards");
        if (layouts == null) return null;

        boolean hasExplicitEnableFlags = false;
        for (String key : layouts.getKeys(false)) {
            String path = "scoreboard.scoreboards." + key;
            if (scoreboardConfig.contains(path + ".enabled")) hasExplicitEnableFlags = true;
            if (scoreboardConfig.getBoolean(path + ".enabled", false)) return key;
        }

        // Backward compatibility: older configurations had only scoreboard-java and no enabled flags.
        if (!hasExplicitEnableFlags && layouts.contains("scoreboard-java")) return "scoreboard-java";
        return null;
    }

    private String uniqueEntry(int index) {
        ChatColor[] colors = ChatColor.values();
        int first = index / 16;
        int second = index % 16;
        if (first >= 16) first = first % 16;
        return ChatColor.COLOR_CHAR + String.valueOf(colors[first].getChar())
            + ChatColor.COLOR_CHAR + colors[second].getChar();
    }

    private void loadScoreboardConfig() {
        scoreboardFile = new File(getDataFolder(), "scoreboard.yml");
        if (!scoreboardFile.exists()) saveResource("scoreboard.yml", false);
        scoreboardConfig = YamlConfiguration.loadConfiguration(scoreboardFile);
    }

    private void saveScoreboardConfig() {
        try { scoreboardConfig.save(scoreboardFile); }
        catch (java.io.IOException ex) { getLogger().severe("Could not save scoreboard.yml: " + ex.getMessage()); }
    }

    private boolean isTabSidebarAvailable() {
        if (!Bukkit.getPluginManager().isPluginEnabled("TAB")) return false;
        try {
            Object api = Class.forName("me.neznamy.tab.api.TabAPI").getMethod("getInstance").invoke(null);
            Object manager = api.getClass().getMethod("getScoreboardManager").invoke(api);
            return manager != null;
        } catch (ReflectiveOperationException | LinkageError ex) {
            return false;
        }
    }

    private boolean setTabSidebarVisible(Player player, boolean visible) {
        if (!Bukkit.getPluginManager().isPluginEnabled("TAB")) return false;
        try {
            Class<?> apiClass = Class.forName("me.neznamy.tab.api.TabAPI");
            Object api = apiClass.getMethod("getInstance").invoke(null);
            Object tabPlayer = apiClass.getMethod("getPlayer", UUID.class).invoke(api, player.getUniqueId());
            Object manager = apiClass.getMethod("getScoreboardManager").invoke(api);
            if (tabPlayer == null || manager == null) return false;
            for (Method method : manager.getClass().getMethods()) {
                if (method.getName().equals("setScoreboardVisible") && method.getParameterCount() == 3) {
                    method.invoke(manager, tabPlayer, visible, false);
                    return true;
                }
            }
            return false;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException ex) {
            getLogger().warning("TAB API call failed: " + ex.getClass().getSimpleName() + ": " + ex.getMessage());
            return false;
        }
    }

    /**
     * Identifies feature rows in the user-editable scoreboard.yml layout.
     * Detection uses common placeholder names and visible labels so existing
     * configurations do not need special marker syntax.
     */
    private String detectFeature(String line) {
        if (line == null || line.isBlank()) return null;
        String value = line.toLowerCase(Locale.ROOT);
        if (value.contains("%vault_eco_") || value.contains("%economy_")
                || value.contains("%vault_balance%") || value.contains("money:")
                || value.contains("balance:")) return "money";
        if (value.contains("%glazeshards_") || value.contains("%coinsengine_balance_clean_shards%")
                || value.contains("%shards%") || value.contains("shards:")) return "shards";
        if (value.contains("%statistic_player_kills%") || value.contains("%player_kills%")
                || value.contains("kills:")) return "kills";
        if (value.contains("%statistic_deaths%") || value.contains("%player_deaths%")
                || value.contains("deaths:")) return "deaths";
        if (value.contains("%statistic_time_played") || value.contains("%playtime%")
                || value.contains("playtime:")) return "playtime";
        if (value.contains("%keyall_") || value.contains("%keyall%") || value.contains("keyall:")) return "keyall";
        if (value.contains("%team_") || value.contains("%team%") || value.contains("team:")) return "teams";
        return null;
    }

    private boolean isFeatureEnabled(Player player, String feature) {
        String playerPath = "player-features." + player.getUniqueId() + "." + feature;
        return getConfig().getBoolean(playerPath, getConfig().getBoolean("features." + feature + ".enabled", true));
    }

    private String expand(Player player, String input) {
        String expanded = input.replace("%player%", player.getName())
            .replace("%world%", player.getWorld().getName())
            .replace("%online%", String.valueOf(Bukkit.getOnlinePlayers().size()))
            .replace("%ping%", String.valueOf(player.getPing()));
        if (Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI")) {
            try {
                Class<?> papi = Class.forName("me.clip.placeholderapi.PlaceholderAPI");
                expanded = (String) papi.getMethod("setPlaceholders", Player.class, String.class)
                    .invoke(null, player, expanded);
            } catch (ReflectiveOperationException | RuntimeException ex) {
                getLogger().warning("Could not parse PlaceholderAPI placeholders: " + ex.getMessage());
            }
        }
        // Resolve LuckPerms placeholders directly so the LuckPerms PlaceholderAPI
        // expansion is not required for rank prefixes and primary groups.
        expanded = expandLuckPerms(player, expanded);
        return expanded;
    }

    private String expandLuckPerms(Player player, String input) {
        if (!Bukkit.getPluginManager().isPluginEnabled("LuckPerms") || input == null) return input;
        try {
            Class<?> provider = Class.forName("net.luckperms.api.LuckPermsProvider");
            Object luckPerms = provider.getMethod("get").invoke(null);
            Object userManager = luckPerms.getClass().getMethod("getUserManager").invoke(luckPerms);
            Object user = userManager.getClass().getMethod("getUser", UUID.class)
                .invoke(userManager, player.getUniqueId());
            if (user == null) return input;

            Object cachedData = user.getClass().getMethod("getCachedData").invoke(user);
            Object metaData = cachedData.getClass().getMethod("getMetaData").invoke(cachedData);
            Object prefixValue = metaData.getClass().getMethod("getPrefix").invoke(metaData);
            Object primaryGroupValue = metaData.getClass().getMethod("getPrimaryGroup").invoke(metaData);
            String prefix = prefixValue == null ? "" : prefixValue.toString();
            String primaryGroup = primaryGroupValue == null ? "" : primaryGroupValue.toString();

            String result = input
                .replace("%luckperms_prefix%", prefix)
                .replace("%luckperms_primary_group_name%", primaryGroup)
                .replace("%luckperms_primary_group%", primaryGroup)
                .replace("%luckperms_group_name%", primaryGroup);

            java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("%luckperms_meta_([a-zA-Z0-9_.-]+)%").matcher(result);
            StringBuffer output = new StringBuffer();
            while (matcher.find()) {
                Object value = metaData.getClass().getMethod("getMetaValue", String.class)
                    .invoke(metaData, matcher.group(1));
                matcher.appendReplacement(output, java.util.regex.Matcher.quoteReplacement(
                    value == null ? "" : value.toString()));
            }
            matcher.appendTail(output);
            return output.toString();
        } catch (ReflectiveOperationException | LinkageError ex) {
            getLogger().fine("LuckPerms metadata lookup unavailable: " + ex.getClass().getSimpleName());
            return input;
        }
    }

    // Converts LuckPerms legacy and hex prefix formats into MiniMessage components.
    private String translateFormatting(String input) {
        if (input == null) return "";
        // LuckPerms prefixes may use section-sign formatting or the legacy
        // expanded hex form (§x§R§R§G§G§B§B / &x&...). Normalize both.
        String converted = input.replace('§', '&');
        java.util.regex.Matcher legacyHex = java.util.regex.Pattern
            .compile("(?i)&x(?:&([0-9a-f])){6}").matcher(converted);
        StringBuffer hexOutput = new StringBuffer();
        while (legacyHex.find()) {
            String token = legacyHex.group();
            String hex = token.replaceAll("(?i)&x|&", "");
            legacyHex.appendReplacement(hexOutput, java.util.regex.Matcher.quoteReplacement("<#" + hex + ">"));
        }
        legacyHex.appendTail(hexOutput);
        converted = hexOutput.toString().replaceAll("(?i)&#([0-9a-f]{6})", "<#$1>");
        String[][] codes = {
            {"&0", "<black>"}, {"&1", "<dark_blue>"}, {"&2", "<dark_green>"},
            {"&3", "<dark_aqua>"}, {"&4", "<dark_red>"}, {"&5", "<dark_purple>"},
            {"&6", "<gold>"}, {"&7", "<gray>"}, {"&8", "<dark_gray>"},
            {"&9", "<blue>"}, {"&a", "<green>"}, {"&b", "<aqua>"},
            {"&c", "<red>"}, {"&d", "<light_purple>"}, {"&e", "<yellow>"},
            {"&f", "<white>"}, {"&k", "<obfuscated>"}, {"&l", "<bold>"},
            {"&m", "<strikethrough>"}, {"&n", "<underlined>"}, {"&o", "<italic>"},
            {"&r", "<reset>"}
        };
        for (String[] code : codes) converted = converted.replaceAll("(?i)" + java.util.regex.Pattern.quote(code[0]), code[1]);
        return converted;
    }

    private Component mm(String input) {
        return MM.deserialize(input == null ? "" : input);
    }

    private Component message(String path) {
        return mm(getConfig().getString("messages.prefix", "") + getConfig().getString("messages." + path, ""));
    }

    private boolean isBedrock(Player player) {
        try {
            Class<?> api = Class.forName("org.geysermc.floodgate.api.FloodgateApi");
            Object instance = api.getMethod("getInstance").invoke(null);
            return (boolean) api.getMethod("isFloodgatePlayer", UUID.class).invoke(instance, player.getUniqueId());
        } catch (ReflectiveOperationException ignored) {
            return false;
        }
    }
}
