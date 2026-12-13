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

    private static final java.util.regex.Pattern VL_SUFFIX =
            java.util.regex.Pattern.compile(" \\[VL (\\d+)/\\d+\\]$");
    private final Map<UUID, Long> lastHitNotice = new ConcurrentHashMap<>();

    private static final String PERMISSION = "oculusai.alerts";
    private static final long CONFIRM_WINDOW_MS = 5000L;

    private final OculusAI plugin;
    private final Map<String, Long> lastAlert = new ConcurrentHashMap<>();
    private final Map<String, Deque<Long>> failures = new ConcurrentHashMap<>();
    private static final UUID ALL_TARGETS = new UUID(0L, 0L);
    private final Map<UUID, UUID> elytraVerboseUsers = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> verboseUsers = new ConcurrentHashMap<>();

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
        lastHitNotice.clear();
    }

    public void forget(UUID uuid) {
        String prefix = uuid + "|";
        lastAlert.keySet().removeIf(key -> key.startsWith(prefix));
        failures.keySet().removeIf(key -> key.startsWith(prefix));
        verboseUsers.remove(uuid);
        elytraVerboseUsers.remove(uuid);
        lastHitNotice.remove(uuid);
    }

    public boolean toggleVerbose(UUID viewer, UUID target, boolean elytra) {
        Map<UUID, UUID> subscriptions = elytra ? elytraVerboseUsers : verboseUsers;
        UUID filter = target == null ? ALL_TARGETS : target;
        return subscriptions.compute(viewer, (id, previous) -> filter.equals(previous) ? null : filter) != null;
    }

    public boolean isVerbose(UUID viewer) {
        return verboseUsers.containsKey(viewer);
    }

    private static boolean matches(UUID filter, UUID target) {
        return ALL_TARGETS.equals(filter) || target.equals(filter);
    }

    public boolean hasElytraDebugViewers() {
        return !elytraVerboseUsers.isEmpty();
    }

    public boolean tracesElytra(UUID target) {
        for (UUID filter : elytraVerboseUsers.values()) {
            if (matches(filter, target)) return true;
        }
        return false;
    }

    public void elytraTrace(Player player, String detail) {
        if (!tracesElytra(player.getUniqueId())) return;
        String line = alertPrefix() + Msg.parse(playerName(player.getName()) + " <aqua>Elytra <gray>┃ <white>" + detail);
        for (UUID id : elytraVerboseUsers.keySet()) {
            if (!matches(elytraVerboseUsers.get(id), player.getUniqueId())) continue;
            Player viewer = plugin.getServer().getPlayer(id);
            if (viewer != null && viewer.isOnline() && viewer.hasPermission(PERMISSION)
                    && !mutedAlerts.contains(id)) viewer.sendMessage(line);
        }
    }

    public void sendVerbose(PlayerData data, Check check, String detail) {
        if (verboseUsers.isEmpty() && elytraVerboseUsers.isEmpty()) {
            return;
        }
        String flight = "";
        if (!elytraVerboseUsers.isEmpty() && check instanceof me.everyone.oculusai.check.engine.PacketCheck) {
            boolean transition = data.checkState().isElytraTransition(System.nanoTime());
            if (transition) flight = "transition";
            else if (data.player().isGliding()) flight = "gliding";
        }
        if (verboseUsers.isEmpty() && flight.isEmpty()) return;
        String plain = visibleDetail(check, Msg.strip(detail));
        var vl = VL_SUFFIX.matcher(plain);
        String count = vl.find() ? " <gray>×" + vl.group(1) : "";
        if (!count.isEmpty()) plain = plain.substring(0, vl.start());
        String line = alertPrefix() + Msg.parse(playerName(data.name()) + " <dark_gray>┃ "
                + themeGradient(displayCheck(check.id(), true)) + count
                + (plain.isBlank() ? "" : " <dark_gray>┃ <white>" + plain.replace("<", "\\<")));
        for (UUID viewerId : verboseUsers.keySet()) {
            if (!matches(verboseUsers.get(viewerId), data.uuid())) continue;
            if (!flight.isEmpty() && matches(elytraVerboseUsers.get(viewerId), data.uuid())) continue;
            Player viewer = plugin.getServer().getPlayer(viewerId);
            if (viewer == null || !viewer.isOnline() || !viewer.hasPermission(PERMISSION) || mutedAlerts.contains(viewerId)) {
                continue;
            }
            viewer.sendMessage(line);
        }
        if (!flight.isEmpty()) {
            String debug = line + Msg.parse(" <dark_gray>┃ <aqua>Elytra: <gray>" + flight);
            for (UUID viewerId : elytraVerboseUsers.keySet()) {
                if (!matches(elytraVerboseUsers.get(viewerId), data.uuid())) continue;
                Player viewer = plugin.getServer().getPlayer(viewerId);
                if (viewer != null && viewer.isOnline() && viewer.hasPermission(PERMISSION)
                        && !mutedAlerts.contains(viewerId)) {
                    viewer.sendMessage(debug);
                }
            }
        }
    }

    public void reset(UUID uuid, String checkId) {
        failures.remove(key(uuid, checkId));
    }

    public Outcome raise(PlayerData data, Check check, CheckResult result, boolean test) {
        return raise(data, check, result, test, false);
    }

    public Outcome raise(PlayerData data, Check check, CheckResult result, boolean test, boolean enforced) {
        long now = System.currentTimeMillis();
        String key = key(data.uuid(), check.id());

        int required = enforced || test || check.immediate() ? 1 : confirmations(check);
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
                online.sendMessage(alertPrefix() + message);
            }
        }
    }

    public void announce(String message) {
        send(alertPrefix() + message, false);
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
        String visibleDetail = visibleDetail(check, detail);
        var vl = VL_SUFFIX.matcher(detail);
        String level = vl.find() ? " <gray>(VL" + vl.group(1) + ")" : "";
        String message = alertPrefix() + Msg.parse(playerName(data.name())
                + (test ? " <gray>[TEST]" : "") + " <white>failed "
                + themeGradient(displayCheck(check.id(), false)) + level);

        send(message, true);
        String noted = flag == null ? detail : "[" + flag + "] " + detail;
        plugin.history().note(data.uuid(), data.name(), "check-" + check.id(), noted);
        plugin.getLogger().fine((test ? "Test check " : "Check ") + check.id()
                + " failed for " + data.name() + ": " + noted);
        String eventDetail = (test ? "[TEST] " : "") + Msg.strip(checkName)
                + (visibleDetail.isBlank() ? "" : " | " + visibleDetail);
        plugin.api().reportAlert(data.name(), data.uuid().toString(), data.probability(),
                data.buffer(), eventDetail, check.reportsToService());
    }

    private String alertPrefix() {
        return plugin.theme().chatPrefix();
    }

    private String themeGradient(String text) {
        var theme = plugin.theme().current();
        return "<gradient:" + theme.primary() + ":" + theme.secondary() + ">" + text + "</gradient>";
    }

    private static String playerName(String name) {
        return "<gradient:#e4e4e7:#71717a>@" + name + "</gradient>";
    }

    private static String displayCheck(String id, boolean variant) {
        if (id.equals("aim")) return "KillAura";
        int split = id.lastIndexOf('_');
        String base = split > 0 ? id.substring(0, split) : id;
        String name = switch (base) {
            case "combatreach" -> "Reach";
            case "combathitbox" -> "Hitbox";
            case "combatwall" -> "Wall";
            case "badpackets" -> "BadPackets";
            case "inventorymove", "invmove" -> "InventoryMove";
            case "inventoryswap" -> "InventorySwap";
            case "itemdelay" -> "ItemDelay";
            default -> base.isEmpty() ? id : Character.toUpperCase(base.charAt(0)) + base.substring(1);
        };
        return variant && split > 0 ? name + " (" + id.substring(split + 1).toUpperCase(java.util.Locale.ROOT) + ")" : name;
    }

    public void suppression(PlayerData data, String action, String checkId) {
        if ("hits".equals(action)) {
            long now = System.currentTimeMillis();
            Long last = lastHitNotice.get(data.uuid());
            if (last != null && now - last < 3000L) return;
            lastHitNotice.put(data.uuid(), now);
        }
        boolean ru = "ru".equalsIgnoreCase(plugin.config().language());
        String message = alertPrefix() + Msg.parse("<white>" + (ru ? "Подавление " : "Mitigation ")
                + playerName(data.name()) + " " + themeGradient(action)
                + (ru ? " <white>сработал " : " <white>triggered ")
                + themeGradient(displayCheck(checkId, false)));
        org.bukkit.Sound sound = switch (action) {
            case "ban" -> org.bukkit.Sound.BLOCK_NOTE_BLOCK_BASS;
            case "kick" -> org.bukkit.Sound.BLOCK_NOTE_BLOCK_PLING;
            default -> org.bukkit.Sound.BLOCK_NOTE_BLOCK_HAT;
        };
        announce(message, sound, 0.55F, "ban".equals(action) ? 0.75F : 1.25F);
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
