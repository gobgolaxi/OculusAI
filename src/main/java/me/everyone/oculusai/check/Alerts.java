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
        String visibleDetail = visibleDetail(check, Msg.strip(detail));
        String line = alertPrefix() + Msg.parse(alertPlayer(data.name())
                + " <dark_gray>Verbose " + themeGradient(check.id())
                + (visibleDetail.isBlank() ? "" : " <dark_gray>| <white>" + visibleDetail) + pingTag);
        for (UUID viewerId : verboseUsers) {
            Player viewer = plugin.getServer().getPlayer(viewerId);
            if (viewer == null || !viewer.isOnline() || !viewer.hasPermission(PERMISSION) || mutedAlerts.contains(viewerId)) {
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

    private final Set<UUID> mutedAlerts = ConcurrentHashMap.newKeySet();
    private final Set<UUID> mutedJoins = ConcurrentHashMap.newKeySet();

    public boolean toggleAlerts(UUID viewer, boolean joins) {
        Set<UUID> muted = joins ? mutedJoins : mutedAlerts;
        if (muted.remove(viewer)) return true;
        muted.add(viewer);
        return false;
    }

    public void announceJoin(String message) {
        for (Player online : plugin.getServer().getOnlinePlayers()) {
            if (online.hasPermission(PERMISSION) && !mutedJoins.contains(online.getUniqueId())) {
                online.sendMessage(message);
            }
        }
    }

    public void announce(String message) {
        send(message, false);
    }

    public void announce(String message, org.bukkit.Sound sound, float volume, float pitch) {
        for (Player online : plugin.getServer().getOnlinePlayers()) {
            if (!online.hasPermission(PERMISSION) || mutedAlerts.contains(online.getUniqueId())) {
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
            checkName += " " + plugin.lang().textOr("check.flag." + flag, flag);
        }
        String accent = plugin.theme().current().accent();
        String visibleDetail = visibleDetail(check, detail);
        String message = alertPrefix() + Msg.parse(alertPlayer(data.name())
                + (test ? " <dark_gray>TEST" : "") + " " + themeGradient(Msg.strip(checkName))
                + (visibleDetail.isBlank() ? "" : " <dark_gray>| <gray>" + visibleDetail)
                + (check.showsMetrics() ? " <dark_gray>| <white>" + Msg.probability(data.probability())
                        + " <dark_gray>| <" + accent + ">" + Msg.round(data.buffer(), 1) : ""));

        send(message, true);
        String noted = flag == null ? detail : "[" + flag + "] " + detail;
        plugin.history().note(data.uuid(), data.name(), "check-" + check.id(), noted);
        plugin.getLogger().warning((test ? "Test check " : "Check ") + check.id()
                + " failed for " + data.name() + ": " + noted);
        String eventDetail = (test ? "[TEST] " : "") + Msg.strip(checkName)
                + (visibleDetail.isBlank() ? "" : " | " + visibleDetail);
        plugin.api().reportAlert(data.name(), data.uuid().toString(), data.probability(),
                data.buffer(), eventDetail, check.reportsToService());
    }

    private String alertPrefix() {
        return Msg.parse(themeGradient("OculusAI") + " <dark_gray>> ");
    }

    private String themeGradient(String text) {
        var theme = plugin.theme().current();
        return "<gradient:" + theme.primary() + ":" + theme.secondary() + ">" + text + "</gradient>";
    }

    private static String alertPlayer(String name) {
        return "<gray>@<gradient:#ffffff:#a1a1aa>" + name + "</gradient>";
    }

    private static String visibleDetail(Check check, String detail) {
        return "aim".equals(check.id()) ? "" : detail;
    }

    private void send(String message, boolean sound) {
        for (Player online : plugin.getServer().getOnlinePlayers()) {
            if (!online.hasPermission(PERMISSION) || mutedAlerts.contains(online.getUniqueId())) {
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
