package me.everyone.oculusai.check;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.command.Commands;
import me.everyone.oculusai.core.Service;
import me.everyone.oculusai.player.PlayerData;
import me.everyone.oculusai.core.text.Msg;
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
    private static final String MOD_PERMISSION = "oculusai.mod";

    private static boolean canSeeAlerts(Player player) {
        return Commands.allowed(player, PERMISSION) || player.hasPermission(MOD_PERMISSION);
    }
    private static final long CONFIRM_WINDOW_MS = 5000L;

    private final OculusAI plugin;
    private final Map<String, Long> lastAlert = new ConcurrentHashMap<>();
    private final Map<String, Deque<Long>> failures = new ConcurrentHashMap<>();
    public enum VerboseScope { ALL, MOVEMENT, ELYTRA }

    private record VerboseFilter(VerboseScope scope, UUID target) {
        boolean matches(VerboseScope eventScope, UUID player) {
            return (scope == VerboseScope.ALL || scope == eventScope)
                    && (target == null || target.equals(player));
        }
    }

    private final Map<UUID, VerboseFilter> verboseUsers = new ConcurrentHashMap<>();

    public Alerts(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void disable() {
        verboseUsers.clear();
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
        lastHitNotice.remove(uuid);
    }

    public boolean toggleVerbose(UUID viewer, VerboseScope scope, UUID target) {
        var requested = new VerboseFilter(scope, target);
        return verboseUsers.compute(viewer, (id, current) -> requested.equals(current) ? null : requested) != null;
    }

    public boolean verboseEnabled(UUID viewer) {
        return verboseUsers.containsKey(viewer);
    }

    public void stopVerbose(UUID viewer) {
        verboseUsers.remove(viewer);
    }

    private void sendVerbose(PlayerData data, Check check, String detail) {
        Set<UUID> watchers = (plugin.mod() != null && data != null)
                ? plugin.mod().watchersOf(data.uuid())
                : Set.of();
        if (verboseUsers.isEmpty() && watchers.isEmpty()) {
            return;
        }
        VerboseScope scope = VerboseScope.ALL;
        String plain = visibleDetail(check, Msg.strip(detail));
        var vl = VL_SUFFIX.matcher(plain);
        String count = vl.find() ? " <gray>×" + vl.group(1) : "";
        if (!count.isEmpty()) plain = plain.substring(0, vl.start());
        String body = playerName(data.name()) + " <dark_gray>┃ "
                + themeGradient(displayCheck(check.id(), true)) + count
                + (plain.isBlank() ? "" : " <dark_gray>┃ <white>" + plain.replace("<", "\\<"));
        var line = alertPrefix() + Msg.parse(body);
        for (var subscription : verboseUsers.entrySet()) {
            if (!subscription.getValue().matches(scope, data.uuid())) {
                continue;
            }
            UUID viewerId = subscription.getKey();
            Player viewer = plugin.getServer().getPlayer(viewerId);
            if (viewer == null || !viewer.isOnline() || !canSeeAlerts(viewer)) {
                continue;
            }
            viewer.sendMessage(line);
        }
        if (!watchers.isEmpty()) {
            var focusLine = alertPrefix() + Msg.parse("<dark_gray>[<light_purple>SEL<dark_gray>] ") + Msg.parse(body);
            for (UUID viewerId : watchers) {
                var subscription = verboseUsers.get(viewerId);
                if (subscription != null && subscription.matches(scope, data.uuid())) {
                    continue;
                }
                Player viewer = plugin.getServer().getPlayer(viewerId);
                if (viewer == null || !viewer.isOnline() || !canSeeAlerts(viewer) || mutedAlerts.contains(viewerId)) {
                    continue;
                }
                viewer.sendMessage(focusLine);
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
        sendVerbose(data, check, result.detail());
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
            if (canSeeAlerts(online) && !mutedJoins.contains(online.getUniqueId())) {
                online.sendMessage(alertPrefix() + message);
            }
        }
    }

    public void announce(String message) {
        send(alertPrefix() + message, false);
    }

    public void announce(String message, org.bukkit.Sound sound, float volume, float pitch) {
        for (Player online : plugin.getServer().getOnlinePlayers()) {
            if (!canSeeAlerts(online) || mutedAlerts.contains(online.getUniqueId())) {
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
        boolean ru = "ru".equalsIgnoreCase(plugin.config().language());
        String value = vl.find() ? vl.group(1) : switch (check.id()) {
            case "aim" -> Msg.round(data.buffer(), 1);
            case "crystal" -> Msg.round(data.crystal().buffer(), 1);
            default -> "";
        };
        String level = value.isEmpty() ? "" : " <accent>VL: <white>" + value;
        String message = alertPrefix() + Msg.parse(plugin.theme().resolveAccent(
                (test ? "<gray>[TEST] " : "") + playerName(data.name())
                + (ru ? " <white>Подозревается в " : " <white>Suspected of ")
                + themeGradient(displayCheck(check.id(), false)) + level));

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
            case "velocity" -> "Velocity";
            case "hitbox" -> "Hitbox";
            case "reach" -> "Reach";
            case "wallhit" -> "WallHit";
            case "blockreach" -> "BlockReach";
            case "nopush" -> "NoPush";
            case "fastbreak" -> "FastBreak";
            case "fastplace" -> "FastPlace";
            case "fastuse" -> "FastUse";
            case "keepsprint" -> "KeepSprint";
            case "autototem" -> "AutoTotem";
            case "airstuck" -> "AirStuck";
            case "backtrack" -> "BackTrack";
            case "inventorymove", "invmove" -> "InventoryMove";
            case "inventoryswap" -> "InventorySwap";
            case "itemdelay" -> "ItemDelay";
            case "groundspoof" -> "NoFall";
            case "multiactions" -> "MultiActions";
            default -> base.isEmpty() ? id : Character.toUpperCase(base.charAt(0)) + base.substring(1);
        };
        return variant && split > 0 ? name + " (" + id.substring(split + 1).toUpperCase(java.util.Locale.ROOT) + ")" : name;
    }

    public void suppression(PlayerData data, String action, String checkId) {
        if (!"kick".equalsIgnoreCase(action) && !"ban".equalsIgnoreCase(action)) {
            long now = System.currentTimeMillis();
            Long last = lastHitNotice.get(data.uuid());
            if (last != null && now - last < 3000L) return;
            lastHitNotice.put(data.uuid(), now);
        }
        boolean ru = "ru".equalsIgnoreCase(plugin.config().language());
        String message = alertPrefix() + Msg.parse(plugin.theme().resolveAccent(
                (ru ? "<white>Применил наказание " : "<white>Applied penalty ")
                + "<accent>" + action.toLowerCase(java.util.Locale.ROOT)
                + (ru ? " <white>к игроку " : " <white>to player ") + playerName(data.name())));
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
            if (!canSeeAlerts(online) || mutedAlerts.contains(online.getUniqueId())) {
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
