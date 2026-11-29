package com.donix.scoreboard;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogAction;
import io.papermc.paper.dialog.DialogBase;
import io.papermc.paper.dialog.DialogType;
import io.papermc.paper.dialog.body.DialogBody;
import io.papermc.paper.dialog.type.ActionButton;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.event.player.PlayerCustomClickEvent;

import java.util.*;

public final class DonixScoreBoard extends JavaPlugin implements Listener {
    private static final MiniMessage MM = MiniMessage.miniMessage();
    private final Map<UUID, Mode> modes = new HashMap<>();
    private final Map<UUID, Scoreboard> boards = new HashMap<>();
    private BukkitTask refreshTask;

    private enum Mode { TAB, LEGACY }

    @Override public void onEnable() {
        saveDefaultConfig();
        getServer().getPluginManager().registerEvents(this, this);
        Objects.requireNonNull(getCommand("scoreboard")).setExecutor((sender, command, label, args) -> {
            if (!(sender instanceof Player player)) { sender.sendMessage("Players only."); return true; }
            if (!player.hasPermission("donixscoreboard.use")) { player.sendMessage(message("no-permission")); return true; }
            if (isBedrock(player)) { player.sendMessage(message("java-only")); return true; }
            openSelector(player);
            return true;
        });
        Objects.requireNonNull(getCommand("scoreboardmode")).setExecutor((sender, command, label, args) -> {
            if (!(sender instanceof Player player)) { sender.sendMessage("Players only."); return true; }
            if (!player.hasPermission("donixscoreboard.use")) { player.sendMessage(message("no-permission")); return true; }
            if (isBedrock(player)) { player.sendMessage(message("java-only")); return true; }
            if (args.length != 1 || (!args[0].equalsIgnoreCase("tab") && !args[0].equalsIgnoreCase("legacy"))) {
                player.sendMessage(Component.text("Usage: /scoreboardmode <tab|legacy>")); return true;
            }
            setMode(player, args[0].equalsIgnoreCase("tab") ? Mode.TAB : Mode.LEGACY);
            return true;
        });
        long interval = Math.max(1L, getConfig().getLong("refresh-interval", 20L));
        refreshTask = Bukkit.getScheduler().runTaskTimer(this, () -> Bukkit.getOnlinePlayers().forEach(this::render), 1L, interval);
        Bukkit.getOnlinePlayers().forEach(this::loadPlayer);
        getLogger().info("DonixScoreBoard enabled.");
    }

    @Override public void onDisable() {
        if (refreshTask != null) refreshTask.cancel();
        for (Player player : Bukkit.getOnlinePlayers()) {
            player.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
        }
        boards.clear();
    }

    @EventHandler public void onJoin(PlayerJoinEvent event) {
        Bukkit.getScheduler().runTask(this, () -> loadPlayer(event.getPlayer()));
    }

    @EventHandler public void onQuit(PlayerQuitEvent event) {
        modes.remove(event.getPlayer().getUniqueId());
        boards.remove(event.getPlayer().getUniqueId());
    }

    private void loadPlayer(Player player) {
        if (isBedrock(player)) return;
        String stored = getConfig().getString("players." + player.getUniqueId());
        Mode mode;
        try { mode = stored == null ? Mode.valueOf(getConfig().getString("default-mode", "LEGACY").toUpperCase(Locale.ROOT)) : Mode.valueOf(stored); }
        catch (IllegalArgumentException ex) { mode = Mode.LEGACY; }
        modes.put(player.getUniqueId(), mode);
        render(player);
    }

    private void setMode(Player player, Mode mode) {
        modes.put(player.getUniqueId(), mode);
        getConfig().set("players." + player.getUniqueId(), mode.name());
        saveConfig();
        render(player);
        player.sendMessage(message("switched").replaceText(b -> b.matchLiteral("%mode%").replacement(mode == Mode.TAB ? "Tab Scoreboard" : "Legacy Scoreboard")));
    }

    private void openSelector(Player player) {
        Mode current = modes.getOrDefault(player.getUniqueId(), Mode.valueOf(getConfig().getString("default-mode", "LEGACY").toUpperCase(Locale.ROOT)));
        Dialog dialog = Dialog.create(builder -> builder.empty()
            .base(DialogBase.builder(Component.text("Scoreboard Settings"))
                .body(List.of(DialogBody.plainMessage(Component.text("Choose how your scoreboard should appear.\nCurrent mode: " + (current == Mode.TAB ? "Tab Scoreboard" : "Legacy Scoreboard")))))
                .canCloseWithEscape(true).build())
            .type(DialogType.multiAction(List.of(
                ActionButton.builder(Component.text((current == Mode.TAB ? "✓ " : "") + "Tab Scoreboard")).action(DialogAction.customClick(Key.key("donixscoreboard", "mode_tab"), null)).build(),
                ActionButton.builder(Component.text((current == Mode.LEGACY ? "✓ " : "") + "Legacy Scoreboard")).action(DialogAction.customClick(Key.key("donixscoreboard", "mode_legacy"), null)).build()
            ), null))
        );
        player.showDialog(dialog);
    }

    @EventHandler public void onDialogClick(PlayerCustomClickEvent event) {
        Player player = event.getPlayer();
        if (!player.hasPermission("donixscoreboard.use") || isBedrock(player)) return;
        String key = event.getIdentifier().value();
        if (key.equals("mode_tab")) setMode(player, Mode.TAB);
        else if (key.equals("mode_legacy")) setMode(player, Mode.LEGACY);
    }

    private void render(Player player) {
        if (!player.isOnline() || isBedrock(player)) return;
        Mode mode = modes.getOrDefault(player.getUniqueId(), Mode.LEGACY);
        Scoreboard board = boards.computeIfAbsent(player.getUniqueId(), ignored -> Bukkit.getScoreboardManager().getNewScoreboard());
        Objective tab = board.getObjective("dx_tab");
        Objective sidebar = board.getObjective("dx_side");
        if (tab == null) tab = board.registerNewObjective("dx_tab", Criteria.DUMMY, Component.text(" "));
        if (sidebar == null) sidebar = board.registerNewObjective("dx_side", Criteria.DUMMY, mm(getConfig().getString("legacy.title", "Scoreboard")));
        tab.setDisplaySlot(mode == Mode.TAB ? DisplaySlot.PLAYER_LIST : null);
        sidebar.setDisplaySlot(mode == Mode.LEGACY ? DisplaySlot.SIDEBAR : null);

        if (mode == Mode.TAB) {
            for (Player online : Bukkit.getOnlinePlayers()) {
                tab.getScore(online.getName()).setScore(Math.max(0, getConfig().getInt("tab.score", 0)));
            }
            clearEntries(sidebar);
        } else {
            clearEntries(tab);
            clearEntries(sidebar);
            List<String> lines = getConfig().getStringList("legacy.lines");
            int score = lines.size();
            for (String raw : lines) {
                String entry = color(expand(player, raw));
                if (entry.length() > 128) entry = entry.substring(0, 128);
                sidebar.getScore(entry).setScore(score--);
            }
        }
        player.setScoreboard(board);
    }

    private void clearEntries(Objective objective) {
        for (String entry : new HashSet<>(objective.getScoreboard().getEntries())) objective.getScoreboard().resetScores(entry);
    }

    private String expand(Player player, String input) {
        return input.replace("%player%", player.getName()).replace("%world%", player.getWorld().getName())
            .replace("%online%", String.valueOf(Bukkit.getOnlinePlayers().size())).replace("%ping%", String.valueOf(player.getPing()));
    }

    private Component mm(String input) { return MM.deserialize(input == null ? "" : input); }
    private String color(String input) { return ChatColor.translateAlternateColorCodes('&', input); }
    private Component message(String path) { return mm(getConfig().getString("messages.prefix", "") + getConfig().getString("messages." + path, "")); }

    private boolean isBedrock(Player player) {
        if (!getConfig().getBoolean("java-only", true)) return false;
        try {
            Class<?> api = Class.forName("org.geysermc.floodgate.api.FloodgateApi");
            Object instance = api.getMethod("getInstance").invoke(null);
            return (boolean) api.getMethod("isFloodgatePlayer", UUID.class).invoke(instance, player.getUniqueId());
        } catch (ReflectiveOperationException ignored) {
            return false;
        }
    }
}
