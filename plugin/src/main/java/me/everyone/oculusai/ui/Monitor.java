package me.everyone.oculusai.ui;

import me.everyone.oculusai.core.Service;
import me.everyone.oculusai.core.threading.TickLoop;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.player.PlayerData;
import me.everyone.oculusai.core.text.Msg;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

public final class Monitor implements Service {

    public static final int PERIOD_TICKS = 20;

    private static final int HEADER_EVERY = 15;

    private static final int MAX_ROWS = 12;

    private static final String CONSOLE = "console";
    private static final String STATE_FILE = "monitor.state";

    private static final class Session {
        private final String id;
        private final CommandSender sender;
        private final List<String> names;
        private final boolean crystal;
        private int lines;

        private Session(String id, CommandSender sender, List<String> names, boolean crystal) {
            this.id = id;
            this.sender = sender;
            this.names = names;
            this.crystal = crystal;
        }
    }

    private final OculusAI plugin;
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private TickLoop.Handle task;
    private final Set<String> globalWatchers = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Long> aimPrinted = new ConcurrentHashMap<>();
    private final Map<UUID, Long> crystalPrinted = new ConcurrentHashMap<>();

    public Monitor(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        loadGlobalWatchers();
        task = plugin.ticks().every(PERIOD_TICKS, this::tick);
    }

    @Override
    public void reload() {
        loadGlobalWatchers();
    }

    private void loadGlobalWatchers() {
        globalWatchers.clear();
        Path state = plugin.getDataFolder().toPath().resolve(STATE_FILE);
        try {
            if (Files.isRegularFile(state)) {
                for (String line : Files.readAllLines(state, StandardCharsets.UTF_8)) {
                    String value = line.trim();
                    if (value.isEmpty() || value.equals("off")) {
                        continue;
                    }
                    if (value.equals(CONSOLE)) {
                        globalWatchers.add(CONSOLE);
                        continue;
                    }
                    try {
                        globalWatchers.add(UUID.fromString(value).toString());
                    } catch (IllegalArgumentException notAWatcher) {
                    }
                }
                return;
            }
        } catch (IOException failure) {
            plugin.getLogger().log(java.util.logging.Level.WARNING,
                    "Could not read " + state + "; using monitor.enabled", failure);
        }
        if (plugin.config().monitorEnabled()) {
            globalWatchers.add(CONSOLE);
        }
    }

    private void saveGlobal() {
        Path state = plugin.getDataFolder().toPath().resolve(STATE_FILE);
        try {
            Files.createDirectories(state.getParent());
            String value = globalWatchers.isEmpty()
                    ? "off" : String.join("\n", new ArrayList<>(globalWatchers));
            Files.writeString(state, value + "\n", StandardCharsets.UTF_8);
        } catch (IOException failure) {
            plugin.getLogger().log(java.util.logging.Level.WARNING,
                    "Could not save the monitor state to " + state, failure);
        }
    }

    @Override
    public void disable() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        sessions.clear();
        globalWatchers.clear();
        aimPrinted.clear();
        crystalPrinted.clear();
    }

    public boolean globalWatching() {
        return !globalWatchers.isEmpty();
    }

    public boolean globalWatching(CommandSender sender) {
        return globalWatchers.contains(idOf(sender));
    }

    public boolean toggleGlobal(CommandSender sender) {
        String id = idOf(sender);
        boolean on = !globalWatchers.remove(id);
        if (on) {
            globalWatchers.add(id);
        }
        saveGlobal();
        return on;
    }

    private CommandSender senderOf(String id) {
        if (id == null) {
            return null;
        }
        if (id.equals(CONSOLE)) {
            return plugin.getServer().getConsoleSender();
        }
        Player player;
        try {
            player = plugin.getServer().getPlayer(UUID.fromString(id));
        } catch (IllegalArgumentException malformed) {
            return null;
        }
        return player != null && player.isOnline() ? player : null;
    }

    public static String idOf(CommandSender sender) {
        if (sender instanceof Player player) {
            return player.getUniqueId().toString();
        }
        return CONSOLE;
    }

    public boolean watching(CommandSender sender) {
        return sessions.containsKey(idOf(sender));
    }

    public int count() {
        return sessions.size();
    }

    public void start(CommandSender sender, List<String> names) {
        start(sender, names, false);
    }

    public void startCrystal(CommandSender sender, List<String> names) {
        start(sender, names, true);
    }

    private void start(CommandSender sender, List<String> names, boolean crystal) {
        Session session = new Session(idOf(sender), sender, List.copyOf(names), crystal);
        sessions.put(session.id, session);
    }

    public boolean toggleCrystal(CommandSender sender) {
        String id = idOf(sender);
        Session current = sessions.get(id);
        if (current != null && current.crystal) {
            sessions.remove(id);
            return false;
        }
        startCrystal(sender, List.of());
        return true;
    }

    public boolean stop(CommandSender sender) {
        return sessions.remove(idOf(sender)) != null;
    }

    public void forget(UUID uuid) {
        sessions.remove(uuid.toString());
        aimPrinted.remove(uuid);
        crystalPrinted.remove(uuid);
    }

    private void tick() {
        if (!globalWatchers.isEmpty()) {
            broadcastCombat();
        }
        for (Session session : new ArrayList<>(sessions.values())) {
            if (session.sender instanceof Player player && !player.isOnline()) {
                sessions.remove(session.id);
                continue;
            }
            String frame = frame(session);
            if (frame != null) {
                session.sender.sendMessage(frame);
                session.lines++;
            }
        }
    }

    private String pvpRow(PlayerData data) {
        String aimVal = formatPercent(shownAimProbability(data));
        String hitsVal = formatPercent(shownHitsProbability(data));
        String buf = data.buffer() > 0.05D
                ? " <dark_gray>[<accent>" + Msg.round(data.buffer(), 1) + "<dark_gray>]"
                : "";
        return plugin.config().prefix() + Msg.parse(plugin.theme().resolveAccent(
                modelBadge(data) + " <gray>@<gradient:#ffffff:#a1a1aa>" + data.name() + "</gradient> "
                        + "<gradient:#9ca3af:#ffffff>aim</gradient> " + aimVal + " "
                        + "<gradient:#ffffff:#9ca3af>hits</gradient> " + hitsVal + buf));
    }

    private void broadcastCombat() {
        List<CommandSender> targets = new ArrayList<>();
        for (String id : globalWatchers) {
            CommandSender watcher = senderOf(id);
            if (watcher != null && watcher.hasPermission("oculusai.alerts")) {
                targets.add(watcher);
            }
        }
        if (targets.isEmpty()) {
            return;
        }
        long window = plugin.config().monitorPvpMs();
        List<String> lines = new ArrayList<>();
        for (PlayerData data : plugin.data().all()) {
            long at = data.lastProbabilityMs();
            if (at > 0L && data.inCombat(window)
                    && !Long.valueOf(at).equals(aimPrinted.put(data.uuid(), at))) {
                lines.add(aimRow(data));
            }
            var crystal = data.crystal().reading();
            if (Double.isFinite(crystal.probability())
                    && !Long.valueOf(crystal.sequence()).equals(crystalPrinted.put(data.uuid(), crystal.sequence()))) {
                var theme = plugin.theme().current();
                lines.add("<gray>@<gradient:#ffffff:#a1a1aa>" + data.name() + "</gradient> <gradient:"
                        + theme.primary() + ":" + theme.secondary() + ">Crystal</gradient> <dark_gray>[<white><bold>"
                        + Msg.probability(crystal.probability())
                        + "</bold><dark_gray>, <accent>" + Msg.round(crystal.buffer(), 1) + "<dark_gray>]");
            }
        }
        if (lines.isEmpty()) {
            return;
        }
        String frame = Msg.parse(plugin.theme().resolveAccent(String.join("\n", lines)));
        for (CommandSender watcher : targets) {
            watcher.sendMessage(frame);
        }
    }

    private String aimRow(PlayerData data) {
        double aimShown = shownAimProbability(data);
        double hits = shownHitsProbability(data);
        String buf = data.buffer() > 0.05D
                ? " <dark_gray>[<accent>" + Msg.round(data.buffer(), 1) + "<dark_gray>]"
                : "";
        return modelBadge(data) + " <gray>@<gradient:#ffffff:#a1a1aa>" + data.name()
                + "</gradient> <gradient:#9ca3af:#ffffff>aim</gradient> " + formatPercent(aimShown)
                + " <gradient:#ffffff:#9ca3af>hits</gradient> " + formatPercent(hits)
                + buf
                + (data.aimTimingUnstable() ? " <accent>lag" : "")
                + " <dark_gray>#" + data.windowsAnalysed();
    }

    private String modelBadge(PlayerData data) {
        var theme = plugin.theme().current();
        return "<gradient:" + theme.primary() + ":" + theme.secondary() + ">"
                + modelName(data) + "</gradient>";
    }

    private double shownAimProbability(PlayerData data) {
        double split = data.aimDisplayProbability();
        if (Double.isFinite(split)) {
            return split;
        }
        return shownProbability(data);
    }

    private double shownHitsProbability(PlayerData data) {
        double hits = data.hitsProbability();
        return Double.isFinite(hits) ? hits : Double.NaN;
    }

    private static String formatPercent(double fraction) {
        if (!Double.isFinite(fraction)) {
            return "<gray>--";
        }
        double clamped = Math.max(0.0D, Math.min(1.0D, fraction));
        return "<accent><bold>" + String.format(Locale.ROOT, "%.1f%%", clamped * 100.0D) + "</bold>";
    }

    private String modelName(PlayerData data) {
        String raw = plugin.api().activeModelName();
        if (raw == null || raw.isBlank()) {
            raw = plugin.api().serviceModel();
        }
        if (raw == null || raw.isBlank()) {
            return "model";
        }
        String clean = raw.replace("<", "").replace(">", "").trim();
        if (clean.regionMatches(true, 0, "oculus ", 0, 7)) {
            clean = clean.substring(7).trim();
        } else if (clean.regionMatches(true, 0, "monolith ", 0, 9)) {
            clean = clean.substring(9).trim();
        }
        return clean.isEmpty() ? "model" : clean.toLowerCase(Locale.ROOT);
    }

    private String frame(Session session) {
        List<PlayerData> rows = new ArrayList<>();
        if (session.names.isEmpty()) {
            for (PlayerData data : plugin.data().all()) {
                if (session.crystal
                        ? (!Double.isNaN(data.crystal().probability()) || data.crystal().buffer() > 0.0D)
                        : (data.windowsAnalysed() > 0 || data.buffer() > 0.0D || data.analysisFailure(plugin.config().combatMs()) != null
                                || data.analysisWaiting(plugin.config().combatMs()) != null)) {
                    rows.add(data);
                }
            }
        } else {
            for (String name : session.names) {
                PlayerData data = plugin.data().byName(name);
                if (data != null) {
                    rows.add(data);
                }
            }
        }
        rows.sort(session.crystal
                ? Comparator.comparingDouble((PlayerData data) -> data.crystal().buffer()).reversed()
                : Comparator.comparingDouble(PlayerData::buffer).reversed());

        StringBuilder out = new StringBuilder();
        if (session.lines % HEADER_EVERY == 0) {
            out.append(Msg.parse(plugin.config().prefix()
                    + "<gray>Monitor <dark_gray>" + rows.size()));
        }

        if (rows.isEmpty()) {
            if (out.length() > 0) {
                out.append('\n');
            }
            out.append(plugin.lang().text("monitor-cmd.empty"));
            return Msg.parse(out.toString());
        }

        int shown = 0;
        for (PlayerData data : rows) {
            if (shown >= MAX_ROWS) {
                break;
            }
            out.append('\n').append(session.crystal ? crystalRow(data) : row(data));
            shown++;
        }
        if (shown < rows.size()) {
            out.append("\n").append(Msg.parse(plugin.lang().text("monitor-cmd.more",
                    Map.of("value", Integer.toString(rows.size() - shown)))));
        }
        return Msg.parse(out.toString());
    }

    private String row(PlayerData data) {
        String failure = data.analysisFailure(plugin.config().combatMs());
        if (failure != null) {
            return Msg.parse("<gray>@" + data.name() + " <red>analysis failed <gray>(" + failure + ")");
        }
        String waiting = data.analysisWaiting(plugin.config().combatMs());
        if (waiting != null && !data.analysing(plugin.hudConfig().staleMs())) {
            return Msg.parse("<gray>@" + data.name() + " <yellow>analysis waiting <gray>(" + waiting + ")");
        }
        return pvpRow(data);
    }

    private String crystalRow(PlayerData data) {
        double probability = data.crystal().probability();
        String value = Double.isNaN(probability)
                ? "<gray>--"
                : "<white><bold>" + Msg.probability(probability) + "</bold>";
        var theme = plugin.theme().current();
        return plugin.config().prefix() + Msg.parse(plugin.theme().resolveAccent(
                "<gray>@<gradient:#ffffff:#a1a1aa>" + data.name() + "</gradient> <gradient:"
                        + theme.primary() + ":" + theme.secondary() + ">Crystal</gradient> <dark_gray>["
                        + value + "<dark_gray>, <accent>"
                        + Msg.round(data.crystal().buffer(), 1) + "<dark_gray>]"));
    }

    private double shownProbability(PlayerData data) {
        if (!plugin.api().acceptsModel(data.uuid(), data.aimModelId())) {
            return Double.NaN;
        }
        return data.displayProbability(!plugin.detection().mathEnabled());
    }

    public List<String> onlineNames(String partial) {
        String lower = partial.toLowerCase(Locale.ROOT);
        List<String> names = new ArrayList<>();
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            if (player.getName().toLowerCase(Locale.ROOT).startsWith(lower)) {
                names.add(player.getName());
            }
        }
        return names;
    }
}
