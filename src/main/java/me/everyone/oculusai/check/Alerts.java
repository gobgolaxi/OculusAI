package me.everyone.oculusai.check;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.util.core.Service;
import me.everyone.oculusai.util.player.PlayerData;
import me.everyone.oculusai.util.core.Msg;
import me.everyone.oculusai.util.core.Values;
import org.bukkit.entity.Player;

public final class Alerts implements Service {

    public enum Outcome {
        NONE,
        COOLDOWN,
        SENT
    }

    private static final String PERMISSION = "oculusai.alerts";
    private static final long CONFIRM_WINDOW_MS = 5000L;

    private final OculusAI plugin;
    private final Map<String, Long> lastAlert = new ConcurrentHashMap<>();
    private final Map<String, Deque<Long>> failures = new ConcurrentHashMap<>();
    private final Set<UUID> verboseUsers = ConcurrentHashMap.newKeySet();

    public Alerts(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void disable() {
        clear();
    }

    @Override
    public void reload() {
        clear();
    }

    private void clear() {
        lastAlert.clear();
        failures.clear();
    }

    public void forget(UUID uuid) {
        String prefix = uuid + "|";
        lastAlert.keySet().removeIf(key -> key.startsWith(prefix));
        failures.keySet().removeIf(key -> key.startsWith(prefix));
        verboseUsers.remove(uuid);
    }

    public boolean toggleVerbose(UUID uuid) {
        if (verboseUsers.remove(uuid)) {
            return false;
        }
        verboseUsers.add(uuid);
        return true;
    }

    public boolean isVerbose(UUID uuid) {
        return verboseUsers.contains(uuid);
    }

    public void sendVerbose(PlayerData data, Check check, String detail) {
        if (verboseUsers.isEmpty()) {
            return;
        }
        Player suspect = data.player();
        int ping = suspect != null && suspect.isOnline() ? safePing(suspect) : -1;
        String pingTag = ping >= 0 ? (" <dark_gray>| <gray>" + ping + "ms") : "";
        String line = plugin.config().prefix()
                + Msg.parse("<dark_gray>[<white>Verbose<dark_gray>] <white>" + data.name()
                        + " <dark_gray>» <gray>" + check.id()
                        + " <dark_gray>| <white>" + Msg.strip(detail)
                        + pingTag);
        for (UUID viewerId : verboseUsers) {
            Player viewer = plugin.getServer().getPlayer(viewerId);
            if (viewer == null || !viewer.isOnline() || !viewer.hasPermission(PERMISSION)) {
                continue;
            }
            viewer.sendMessage(line);
        }
    }

    private static int safePing(Player player) {
        try {
            return player.getPing();
        } catch (Throwable ignored) {
            return -1;
        }
    }

    public void reset(UUID uuid, String checkId) {
        failures.remove(key(uuid, checkId));
    }

    public Outcome raise(PlayerData data, Check check, CheckResult result, boolean test) {
        long now = System.currentTimeMillis();
        String key = key(data.uuid(), check.id());

        int required = test || check.immediate() ? 1 : confirmations(check);
        if (required > 1 && !confirmed(key, required, now)) {
            return Outcome.NONE;
        }

        long cooldown = cooldownMs(check);
        if (cooldown > 0L) {
            Long previous = lastAlert.get(key);
            if (previous != null && now - previous < cooldown) {
                failures.remove(key);
                return Outcome.COOLDOWN;
            }
        }

        lastAlert.put(key, now);
        deliver(data, check, result, test);
        return Outcome.SENT;
    }

    public void announce(String message) {
        send(message, false);
    }

    public void announce(String message, org.bukkit.Sound sound, float volume, float pitch) {
        for (Player online : plugin.getServer().getOnlinePlayers()) {
            if (!online.hasPermission(PERMISSION)) {
                continue;
            }
            online.sendMessage(message);
            if (sound == null) {
                continue;
            }
            plugin.platform().onEntity(online,
                    () -> online.playSound(online.getLocation(), sound, volume, pitch));
        }
    }

    private void deliver(PlayerData data, Check check, CheckResult result, boolean test) {
        String detail = Msg.strip(result.detail());
        String checkName = plugin.lang().textOr("check.name." + check.id(), check.id());
        String flag = check.flag(data);
        if (flag != null) {
            checkName += " (" + plugin.lang().textOr("check.flag." + flag, flag) + ")";
        }
        String symbol = plugin.config().alertSymbol();
        boolean metrics = check.showsMetrics();
        String primary = plugin.theme().current().primary();
        String secondary = plugin.theme().current().secondary();
        String modelShort = alertModelShort(check);
        String prefix = modelShort.isEmpty()
                ? plugin.config().prefix()
                : Msg.parse("<gradient:" + primary + ":" + secondary + "><bold>"
                        + modelShort + "</bold></gradient> <dark_gray>» <white>");
        String message = prefix + plugin.lang().text(
                test ? "check.test-line" : "check.alert-line",
                Map.ofEntries(
                        Map.entry("player", data.name()),
                        Map.entry("check", checkName),
                        Map.entry("model", modelShort),
                        Map.entry("model_tag", ""),
                        Map.entry("detail", detail),
                        Map.entry("accent", plugin.theme().current().accent()),
                        Map.entry("primary", primary),
                        Map.entry("secondary", secondary),
                        Map.entry("symbol", symbol == null ? "" : symbol),
                        Map.entry("probability", metrics
                                ? Values.probability(plugin.config(), data.probability()) : ""),
                        Map.entry("buffer", metrics
                                ? Values.buffer(plugin.config(), data.buffer()) : ""),
                        Map.entry("max", metrics ? Msg.round(plugin.config().bufferMax(), 1) : ""),
                        Map.entry("metrics", metrics
                                ? Msg.parse("<dark_gray>[<white>"
                                        + Msg.probability(data.probability())
                                        + "<dark_gray>, <" + plugin.theme().current().accent() + ">"
                                        + Msg.round(data.buffer(), 1)
                                        + "<dark_gray>]")
                                : "")));
        message = message.replaceAll("%[A-Za-z0-9_-]+%", "");
        if (!metrics) {
            message = withoutTrailingSeparator(message);
        }

        send(message, true);
        String noted = flag == null ? detail : "[" + flag + "] " + detail;
        plugin.history().note(data.uuid(), data.name(), "check-" + check.id(), noted);
        plugin.getLogger().warning((test ? "Test check " : "Check ") + check.id()
                + " failed for " + data.name() + ": " + noted);
        if (check.reportsToService()) {
            plugin.api().reportAlert(data.name(), data.uuid().toString(),
                    data.probability(), data.buffer());
        }
    }

    private String alertModelShort(Check check) {
        String id = check.id();
        if ("crystal".equals(id)) {
            return "Crystal";
        }
        if ("aim".equals(id)) {
            String name = plugin.api().activeModelName();
            if (name != null && !name.isBlank()) {
                return name.startsWith("Oculus ") ? name.substring("Oculus ".length()).trim() : name;
            }
            String choice = plugin.api().activeModelChoice();
            if (choice == null || choice.isBlank()) {
                choice = plugin.api().serviceModel();
            }
            if (choice != null && !choice.isBlank()) {
                return Character.toUpperCase(choice.charAt(0)) + choice.substring(1);
            }
            return "Pro";
        }
        return "";
    }

    private String withoutTrailingSeparator(String message) {
        String trimmed = message.replaceAll("\\s+$", "");
        trimmed = trimmed.replaceAll("(?s)§[0-9a-fk-or]\\s*[·|]\\s*$", "");
        trimmed = trimmed.replaceAll("(?s)\\s*[·|]\\s*$", "");
        return trimmed.replaceAll("\\s+$", "");
    }

    private void send(String message, boolean sound) {
        for (Player online : plugin.getServer().getOnlinePlayers()) {
            if (!online.hasPermission(PERMISSION)) {
                continue;
            }
            online.sendMessage(message);
            if (sound) {
                plugin.platform().onEntity(online, () -> online.playSound(online.getLocation(),
                        plugin.config().alertSound(), plugin.config().alertSoundVolume(),
                        plugin.config().alertSoundPitch()));
            }
        }
    }

    private int confirmations(Check check) {
        int own = check.confirmations();
        return own > 0 ? own : plugin.config().checkConfirmations();
    }

    private long cooldownMs(Check check) {
        long own = check.cooldownMs();
        return own >= 0L ? own : plugin.config().checkAlertCooldownMs();
    }

    private boolean confirmed(String key, int required, long now) {
        Deque<Long> times = failures.computeIfAbsent(key, ignored -> new ArrayDeque<>());
        synchronized (times) {
            long cutoff = now - CONFIRM_WINDOW_MS;
            while (!times.isEmpty() && times.peekFirst() < cutoff) {
                times.removeFirst();
            }
            times.addLast(now);
            if (times.size() < required) {
                return false;
            }
            failures.remove(key);
            return true;
        }
    }

    private String key(UUID uuid, String checkId) {
        return uuid + "|" + checkId;
    }
}
