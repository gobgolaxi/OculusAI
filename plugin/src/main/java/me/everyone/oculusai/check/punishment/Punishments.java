package me.everyone.oculusai.check.punishment;

import me.everyone.oculusai.core.Platform;
import me.everyone.oculusai.core.Service;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.config.Config;
import me.everyone.oculusai.player.PlayerData;
import me.everyone.oculusai.core.text.Msg;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

public final class Punishments implements Service, Listener {

    private static final long INSTANT_KICK_DEDUPE_MS = 3_000L;

    public record BanwaveEntry(UUID uuid, String name, double probability, double buffer, long queuedAt) {
    }

    private final OculusAI plugin;
    private final Map<UUID, Long> lastPunished = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastInstantKick = new ConcurrentHashMap<>();
    private final Map<UUID, BanwaveEntry> banwaveQueue = new ConcurrentHashMap<>();
    private final Set<UUID> held = ConcurrentHashMap.newKeySet();
    private me.everyone.oculusai.core.threading.TickLoop.Handle banwaveTimer;
    private volatile long lastBanwaveAtMs = System.currentTimeMillis();

    public Punishments(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        lastBanwaveAtMs = System.currentTimeMillis();
        banwaveTimer = plugin.ticks().every(20L * 60L, () -> {
            if (!isBanwaveEnabled() || banwaveQueue.isEmpty()) {
                return;
            }
            int intervalMin = banwaveIntervalMinutes();
            if (intervalMin <= 0) {
                return;
            }
            if (System.currentTimeMillis() - lastBanwaveAtMs >= intervalMin * 60_000L) {
                runBanwave("auto");
            }
        });
    }

    @Override
    public void disable() {
        HandlerList.unregisterAll(this);
        if (banwaveTimer != null) {
            banwaveTimer.cancel();
            banwaveTimer = null;
        }
        lastPunished.clear();
        lastInstantKick.clear();
        banwaveQueue.clear();
        held.clear();
    }

    public boolean isBanwaveEnabled() {
        return plugin.getConfig().getBoolean("punishment.banwave.enabled", false);
    }

    public int banwaveIntervalMinutes() {
        return Math.max(0, plugin.getConfig().getInt("punishment.banwave.interval-minutes", 30));
    }

    public List<BanwaveEntry> banwaveQueue() {
        List<BanwaveEntry> list = new ArrayList<>(banwaveQueue.values());
        list.sort(java.util.Comparator.comparingLong(BanwaveEntry::queuedAt));
        return list;
    }

    public boolean removeFromBanwave(UUID uuid) {
        return banwaveQueue.remove(uuid) != null;
    }

    public int clearBanwave() {
        int size = banwaveQueue.size();
        banwaveQueue.clear();
        return size;
    }

    public int runBanwave(String by) {
        lastBanwaveAtMs = System.currentTimeMillis();
        List<BanwaveEntry> snapshot = banwaveQueue();
        if (snapshot.isEmpty()) {
            return 0;
        }
        banwaveQueue.clear();
        int count = 0;
        for (BanwaveEntry entry : snapshot) {
            Player online = org.bukkit.Bukkit.getPlayer(entry.uuid());
            PlayerData live = online != null && online.isOnline() ? plugin.data().get(online) : null;
            if (live != null) {
                execute(live);
                count++;
                continue;
            }
            Map<String, String> placeholders = Map.of(
                    "player", entry.name(),
                    "probability", Msg.probability(entry.probability()),
                    "buffer", Msg.round(entry.buffer(), 1),
                    "punishments", "1");
            String configured = Msg.fill(plugin.config().punishmentBanCommand(), placeholders).trim();
            String cmd = configured.isBlank()
                    ? "ban " + entry.name() + " " + reason(placeholders)
                    : configured;
            plugin.history().note(entry.uuid(), entry.name(), "punish",
                    "banwave (" + by + "): buffer " + Msg.round(entry.buffer(), 1));
            run(cmd);
            plugin.banCounter().banned(entry.uuid());
            count++;
        }
        boolean ru = "ru".equalsIgnoreCase(plugin.config().language());
        String notice = plugin.config().prefix() + Msg.parse(ru
                ? "<white>Banwave завершён (<accent>" + by + "<white>): наказано <red>" + count + "<white>."
                : "<white>Banwave executed (<accent>" + by + "<white>): punished <red>" + count + "<white>.");
        plugin.alerts().announce(plugin.theme().resolveAccent(notice));
        plugin.getLogger().info("Banwave executed by " + by + ": " + count + " player(s).");
        return count;
    }

    public boolean isHeld(UUID uuid) {
        return held.contains(uuid);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onAnimationDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player && isHeld(player.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    public void handle(PlayerData data) {
        if (!plugin.config().analysisEnabled()
                || !plugin.config().punishmentEnabled()
                || !data.player().isOnline()
                || plugin.bypass().isBypassed(data.player())) {
            return;
        }
        if (data.recording() && plugin.config().punishmentSkipWhileRecording()) {
            return;
        }
        long now = System.currentTimeMillis();
        long cooldown = plugin.config().punishmentCooldownMs();
        Long previous = lastPunished.get(data.uuid());
        if (previous != null && now - previous < cooldown) {
            return;
        }
        lastPunished.put(data.uuid(), now);
        if (isBanwaveEnabled()) {
            boolean added = !banwaveQueue.containsKey(data.uuid());
            banwaveQueue.put(data.uuid(), new BanwaveEntry(
                    data.uuid(), data.name(), data.probability(), data.buffer(), now));
            if (added) {
                plugin.history().note(data.uuid(), data.name(), "banwave",
                        "queued for banwave: buffer " + Msg.round(data.buffer(), 1)
                                + ", p " + Msg.probability(data.probability()));
                plugin.replays().capture(data, "banwave");
                boolean ru = "ru".equalsIgnoreCase(plugin.config().language());
                String msg = plugin.config().prefix() + Msg.parse(ru
                        ? "<gray>Игрок <white>" + data.name() + " <gray>добавлен в очередь <accent>Banwave <dark_gray>(<white>"
                                + banwaveQueue.size() + "<dark_gray>)"
                        : "<gray>Player <white>" + data.name() + " <gray>queued for <accent>Banwave <dark_gray>(<white>"
                                + banwaveQueue.size() + "<dark_gray>)");
                plugin.alerts().announce(plugin.theme().resolveAccent(msg));
            }
            return;
        }
        execute(data);
    }

    public boolean manual(Player player, boolean ban, String reason, String by) {
        if (!player.isOnline()) {
            return false;
        }
        UUID uuid = player.getUniqueId();
        String name = player.getName();
        Map<String, String> placeholders = Map.of(
                "player", name,
                "reason", reason,
                "by", by);

        plugin.history().note(uuid, name, "punish",
                (ban ? "manual ban by " : "manual kick by ") + by + ": " + reason);

        PlayerData suspect = plugin.data().get(player);
        if (suspect != null) {
            plugin.replays().capture(suspect, ban ? "manual-ban" : "manual-kick");
        }

        boolean shown = true;
        boolean strip = plugin.config().punishmentStrip();
        if (ban) {
            String configured = Msg.fill(plugin.config().punishmentBanCommand(), placeholders).trim();
            boolean vanilla = configured.isBlank();
            String banCommand = vanilla ? "ban " + name + " " + reason : configured;
            if (vanilla) {
                show(player, strip, () -> run(banCommand));
            } else {
                shown = false;
                run(banCommand);
            }
            plugin.banCounter().banned(uuid);
        } else {
            show(player, strip, () -> plugin.platform().onEntity(player, () -> kick(player, reason)));
        }

        plugin.getLogger().info(by + " " + (ban ? "banned " : "kicked ") + name
                + (shown && strip ? " with the send-off" : "") + ": " + reason);

        String broadcast = plugin.lang().text(ban ? "manual.broadcast-ban" : "manual.broadcast-kick",
                placeholders);
        if (!broadcast.isBlank()) {
            plugin.alerts().announce(broadcast);
        }
        return true;
    }

    public boolean instantKick(PlayerData data, String checkId, String detail) {
        if (data == null) {
            return false;
        }
        Player player = data.player();
        if (player == null
                || !player.isOnline()
                || !plugin.config().analysisEnabled()
                || plugin.bypass().isBypassed(player)) {
            return false;
        }
        long now = System.currentTimeMillis();
        Long previous = lastInstantKick.get(data.uuid());
        if (previous != null && now - previous < INSTANT_KICK_DEDUPE_MS) {
            return false;
        }
        lastInstantKick.put(data.uuid(), now);

        plugin.history().note(data.uuid(), data.name(), "kick-" + checkId, detail);
        plugin.getLogger().info("Instant-kicked " + data.name() + " for " + checkId + ": " + detail);

        Map<String, String> placeholders = Map.of(
                "player", data.name(),
                "check", checkId,
                "reason", detail);
        String kickMessage = reason(placeholders);
        plugin.platform().onEntity(player, () -> {
            if (player.isOnline()) {
                kick(player, kickMessage);
                plugin.alerts().suppression(data, "kick", checkId);
            }
        });
        return true;
    }

    public void forget(UUID uuid) {
        lastPunished.remove(uuid);
        lastInstantKick.remove(uuid);
        held.remove(uuid);
    }

    private void execute(PlayerData data) {
        Player player = data.player();
        if (!player.isOnline()) {
            return;
        }
        plugin.history().note(data.uuid(), data.name(), "punish",
                "buffer " + Msg.round(data.buffer(), 1) + ", p " + Msg.probability(data.probability()));

        plugin.replays().capture(data, "punish");

        int banAfter = plugin.config().punishmentBanAfter();
        int punishments = banAfter > 0
                ? plugin.banCounter().record(data.uuid())
                : plugin.banCounter().count(data.uuid());
        boolean ban = banAfter > 0 && punishments >= banAfter;

        Map<String, String> placeholders = Map.of(
                "player", data.name(),
                "probability", Msg.probability(data.probability()),
                "buffer", Msg.round(data.buffer(), 1),
                "punishments", Integer.toString(punishments));

        String command = Msg.fill(plugin.config().punishmentCommand(), placeholders).trim();
        if (ban) {
            String configured = Msg.fill(plugin.config().punishmentBanCommand(), placeholders).trim();
            boolean vanilla = configured.isBlank();
            String banCommand = vanilla
                    ? "ban " + data.name() + " " + reason(placeholders) : configured;
            boolean strip = vanilla && plugin.config().punishmentStrip();
            if (vanilla) {
                show(player, strip, () -> run(banCommand, () -> plugin.alerts().suppression(data, "ban", "aim")));
            } else {
                run(banCommand, () -> plugin.alerts().suppression(data, "ban", "aim"));
            }
            plugin.banCounter().banned(data.uuid());
            plugin.getLogger().info((strip ? "Stripped, killed and banned " : "Banned ")
                    + data.name() + " after " + punishments + " punishment(s): " + banCommand);
        } else if (command.isBlank()) {
            boolean strip = plugin.config().punishmentStrip();
            show(player, strip,
                    () -> plugin.platform().onEntity(player, () -> {
                        if (player.isOnline()) {
                            kick(player, placeholders);
                            if (!player.isOnline()) plugin.alerts().suppression(data, "kick", "aim");
                        }
                    }));
            plugin.getLogger().info((strip ? "Stripped, killed and kicked " : "Kicked ")
                    + data.name());
        } else {
            run(command);
            plugin.getLogger().info("Executed punishment command for " + data.name()
                    + ": " + command);
        }

        String broadcast = plugin.config().punishmentBroadcast();
        if (!broadcast.isBlank()) {
            plugin.alerts().announce(Msg.parse(broadcast, placeholders));
        }

        plugin.api().reportKick(data.name(), data.uuid().toString(),
                data.probability(), data.buffer(),
                ban ? "ban" : command.isBlank() ? "kick" : "command");
    }

    private void run(String command) {
        run(command, () -> {});
    }

    private void run(String command, Runnable dispatched) {
        String withoutSlash = command.startsWith("/") ? command.substring(1) : command;
        if (withoutSlash.isBlank()) {
            return;
        }
        plugin.platform().onGlobal(() -> {
            if (plugin.getServer().dispatchCommand(plugin.getServer().getConsoleSender(), withoutSlash)) {
                dispatched.run();
            }
        });
    }

    public void playShow(Player player, String chosen, Runnable onStart,
                         IntConsumer onFrame, Runnable atEnd) {
        int total = Animations.ticks(chosen);
        if (total <= 0) {
            if (onStart != null) {
                plugin.platform().onEntity(player, onStart);
            }
            plugin.ticks().after(1L, atEnd);
            return;
        }

        KickCamera camera = new KickCamera();
        boolean customCamera = Animations.usesCustomCamera(chosen);
        UUID uuid = player.getUniqueId();
        plugin.platform().onEntity(player, () -> {
            if (!player.isOnline()) {
                return;
            }
            if (isHeld(uuid) && !customCamera) {
                camera.start(player, plugin.getLogger());
            }
            Animations.start(player, chosen);
            if (onStart != null) {
                onStart.run();
            }
        });

        AtomicInteger tick = new AtomicInteger();
        Platform.Cancellable frames = plugin.platform().entityRepeating(player, 1L, 1L, () -> {
            int now = tick.incrementAndGet();
            if (!customCamera) {
                camera.frame(player, plugin.getLogger(), now, total);
            }
            Animations.frame(player, chosen, now, total);
            if (onFrame != null) {
                onFrame.accept(now);
            }
        });

        plugin.ticks().after(total, () -> {
            frames.cancel();
            plugin.platform().onEntity(player, () -> {
                if (player.isOnline()) {
                    Location where = player.getLocation();
                    Animations.finish(where.getWorld(), where, chosen, uuid);
                } else {
                    Animations.cleanup(uuid);
                }
            });
            atEnd.run();
        });
    }

    private void show(Player player, boolean strip, Runnable disconnect) {
        String chosen = Animations.pick(plugin.config().punishmentAnimation());
        UUID uuid = player.getUniqueId();
        int total = Animations.ticks(chosen);
        if (total > 0) {
            held.add(uuid);
        }

        int beat = total > 0 ? Animations.spillEvery(chosen) : 0;
        List<ItemStack> pending = new ArrayList<>();
        int[] perBeat = {Integer.MAX_VALUE};

        playShow(player, chosen,
                strip ? () -> {
                    pending.addAll(takeEverything(player));
                    if (beat <= 0) {
                        release(player, pending, pending.size(), chosen);
                        return;
                    }
                    int beats = Animations.spillBeats(chosen, total, beat);
                    perBeat[0] = Math.max(1, (pending.size() + beats - 1) / beats);
                } : null,
                strip && beat > 0 ? tick -> {
                    if (tick % beat == 0 && Animations.canSpill(chosen, tick)) {
                        release(player, pending, perBeat[0], chosen);
                    }
                } : null,
                () -> {
                    held.remove(uuid);
                    plugin.platform().onEntity(player, () -> {
                        if (!player.isOnline()) {
                            return;
                        }
                        if (strip) {
                            release(player, pending, pending.size(), chosen);
                            release(player, takeEverything(player), Integer.MAX_VALUE, chosen);
                            player.setHealth(0.0D);
                        }
                    });
                    plugin.ticks().after(1L, disconnect);
                });
    }

    private void release(Player player, List<ItemStack> waiting, int count, String chosen) {
        if (waiting.isEmpty() || !player.isOnline()) {
            return;
        }
        Location from = Animations.spillOrigin(player, chosen);
        World world = from.getWorld();
        if (world == null) {
            return;
        }
        for (int i = 0; i < count && !waiting.isEmpty(); i++) {
            dropOne(world, from, waiting.remove(0), Animations.spill(player, chosen));
        }
    }

    private void kick(Player player, Map<String, String> placeholders) {
        kick(player, reason(placeholders));
    }

    private String reason(Map<String, String> placeholders) {
        String configured = Msg.fill(plugin.config().punishmentKickMessage(), placeholders).trim();
        return configured.isBlank() ? Config.DEFAULT_KICK_MESSAGE : configured;
    }

    private void kick(Player player, String reason) {
        if (player.isOnline()) {
            player.kickPlayer(Msg.parse(reason));
        }
    }

    private List<ItemStack> takeEverything(Player player) {
        PlayerInventory inventory = player.getInventory();
        List<ItemStack> spilling = new ArrayList<>();
        collect(spilling, inventory.getContents());
        collect(spilling, inventory.getArmorContents());
        collect(spilling, new ItemStack[] {inventory.getItemInOffHand()});

        inventory.clear();
        inventory.setArmorContents(null);
        inventory.setItemInOffHand(null);
        Location where = player.getLocation();
        if (!spilling.isEmpty()) {
            Animations.spilled(where.getWorld(), where.clone().add(0.0D, 1.0D, 0.0D));
        }
        return spilling;
    }

    private void collect(List<ItemStack> into, ItemStack[] stacks) {
        if (stacks == null) {
            return;
        }
        for (ItemStack stack : stacks) {
            if (stack == null || stack.getType().isAir()) {
                continue;
            }
            boolean seen = false;
            for (ItemStack already : into) {
                if (already == stack) {
                    seen = true;
                    break;
                }
            }
            if (!seen) {
                into.add(stack);
            }
        }
    }

    private void dropOne(World world, Location where, ItemStack stack, org.bukkit.util.Vector velocity) {
        if (stack != null && !stack.getType().isAir()) {
            world.dropItem(where, stack.clone()).setVelocity(velocity);
        }
    }
}
