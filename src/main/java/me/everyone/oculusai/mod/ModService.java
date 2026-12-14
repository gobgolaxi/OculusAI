package me.everyone.oculusai.mod;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.util.core.Msg;
import me.everyone.oculusai.util.core.Service;
import me.everyone.oculusai.util.core.TickLoop;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

public final class ModService implements Service, Listener {

    private static final int SLOT_KICK = 0;
    private static final int SLOT_BAN = 1;
    private static final int SLOT_NEXT = 3;
    private static final int SLOT_PROFILE = 4;
    private static final int SLOT_CLEAR = 5;
    private static final int SLOT_EXIT = 8;

    private static final class SpecSession {
        final Location origin;
        final GameMode previousMode;
        final ItemStack[] contents;
        final ItemStack[] armor;
        final ItemStack offhand;
        final boolean allowFlight;
        final boolean flying;
        final BossBar bossBar;
        volatile UUID targetId;
        volatile String targetName;
        long lastActionMs;

        SpecSession(Player mod, Player target, BossBar bossBar) {
            this.origin = mod.getLocation().clone();
            this.previousMode = mod.getGameMode();
            this.contents = cloneArray(mod.getInventory().getStorageContents());
            this.armor = cloneArray(mod.getInventory().getArmorContents());
            ItemStack off = mod.getInventory().getItemInOffHand();
            this.offhand = off == null ? null : off.clone();
            this.allowFlight = mod.getAllowFlight();
            this.flying = mod.isFlying();
            this.bossBar = bossBar;
            this.targetId = target.getUniqueId();
            this.targetName = target.getName();
        }

        private static ItemStack[] cloneArray(ItemStack[] source) {
            ItemStack[] copy = new ItemStack[source.length];
            for (int i = 0; i < source.length; i++) {
                copy[i] = source[i] == null ? null : source[i].clone();
            }
            return copy;
        }
    }

    private final OculusAI plugin;
    private final Map<UUID, SpecSession> sessions = new ConcurrentHashMap<>();
    private final Map<UUID, Set<UUID>> focusWatchers = new ConcurrentHashMap<>();
    private final Map<UUID, Long> lastFocusLogMs = new ConcurrentHashMap<>();
    private TickLoop.Handle barTask;

    public ModService(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        barTask = plugin.ticks().every(10L, this::updateBars);
    }

    @Override
    public void disable() {
        if (barTask != null) {
            barTask.cancel();
            barTask = null;
        }
        for (UUID modId : new ArrayList<>(sessions.keySet())) {
            Player mod = Bukkit.getPlayer(modId);
            if (mod != null) {
                stopSpec(mod, false);
            } else {
                SpecSession removed = sessions.remove(modId);
                if (removed != null) {
                    removed.bossBar.removeAll();
                }
            }
        }
        sessions.clear();
        focusWatchers.clear();
        lastFocusLogMs.clear();
        HandlerList.unregisterAll(this);
    }

    public boolean isFocused(UUID targetId) {
        if (targetId == null) {
            return false;
        }
        Set<UUID> watchers = focusWatchers.get(targetId);
        return watchers != null && !watchers.isEmpty();
    }

    public Set<UUID> watchersOf(UUID targetId) {
        if (targetId == null) {
            return Set.of();
        }
        Set<UUID> watchers = focusWatchers.get(targetId);
        return watchers == null || watchers.isEmpty() ? Set.of() : Collections.unmodifiableSet(watchers);
    }

    public boolean toggleSelect(Player mod, Player target) {
        if (mod == null || target == null) {
            return false;
        }
        UUID modId = mod.getUniqueId();
        UUID targetId = target.getUniqueId();
        Set<UUID> watchers = focusWatchers.computeIfAbsent(targetId, ignored -> ConcurrentHashMap.newKeySet());
        if (watchers.remove(modId)) {
            if (watchers.isEmpty()) {
                focusWatchers.remove(targetId, watchers);
            }
            return false;
        }
        watchers.add(modId);
        return true;
    }

    public int clearSelection(UUID modId) {
        if (modId == null) {
            return 0;
        }
        int cleared = 0;
        for (Map.Entry<UUID, Set<UUID>> entry : focusWatchers.entrySet()) {
            Set<UUID> watchers = entry.getValue();
            if (watchers.remove(modId)) {
                cleared++;
                if (watchers.isEmpty()) {
                    focusWatchers.remove(entry.getKey(), watchers);
                }
            }
        }
        return cleared;
    }

    public List<Player> selectedTargetsFor(UUID modId) {
        if (modId == null) {
            return List.of();
        }
        List<Player> out = new ArrayList<>();
        for (Map.Entry<UUID, Set<UUID>> entry : focusWatchers.entrySet()) {
            if (entry.getValue().contains(modId)) {
                Player target = Bukkit.getPlayer(entry.getKey());
                if (target != null && target.isOnline()) {
                    out.add(target);
                }
            }
        }
        return out;
    }

    public void notifyFocusedAim(PlayerData data, double probability, boolean unstable) {
        if (data == null || !isFocused(data.uuid())) {
            return;
        }
        long now = System.currentTimeMillis();
        Long prev = lastFocusLogMs.get(data.uuid());
        if (prev != null && now - prev < 450L) {
            return;
        }
        lastFocusLogMs.put(data.uuid(), now);
        Set<UUID> watchers = focusWatchers.get(data.uuid());
        if (watchers == null || watchers.isEmpty()) {
            return;
        }
        String pct = String.format("%.1f%%", Math.max(0.0D, Math.min(1.0D, probability)) * 100.0D);
        String buf = String.format("%.1f/%.0f", data.buffer(), Math.max(1.0D, plugin.config().bufferMax()));
        String tag = unstable ? " <gray>(unstable)" : "";
        var sentinel = data.sentinelVerdict();
        String sentStr = sentinel != null
                ? String.format(" <dark_gray>| <gray>Sentinel: <light_purple>%s %.0f%%",
                        sentinel.label(), sentinel.probability() * 100.0D)
                : "";
        var msg = plugin.config().prefix() + Msg.parse(
                "<dark_gray>[<light_purple>SEL<dark_gray>] <white>" + data.name()
                        + " <dark_gray>┃ <gray>Aim: <accent>" + pct
                        + " <dark_gray>| <gray>Buf: <yellow>" + buf
                        + sentStr + tag);
        for (UUID watcherId : new HashSet<>(watchers)) {
            Player watcher = Bukkit.getPlayer(watcherId);
            if (watcher == null || !watcher.isOnline()) {
                watchers.remove(watcherId);
                continue;
            }
            watcher.sendMessage(msg);
        }
    }

    public boolean isSpectating(UUID modId) {
        return sessions.containsKey(modId);
    }

    public List<PlayerData> topSuspects(int limit, UUID exclude) {
        List<PlayerData> list = new ArrayList<>();
        for (PlayerData data : plugin.data().all()) {
            Player p = data.player();
            if (p == null || !p.isOnline()) {
                continue;
            }
            if (exclude != null && exclude.equals(p.getUniqueId())) {
                continue;
            }
            if (isSpectating(p.getUniqueId())) {
                continue;
            }
            list.add(data);
        }
        list.sort(Comparator.comparingDouble(this::suspicionRank).reversed());
        return list.subList(0, Math.min(Math.max(1, limit), list.size()));
    }

    public double suspicionRank(PlayerData data) {
        double buf = data.buffer();
        double prob = data.windowsAnalysed() > 0 ? data.displayProbability(!plugin.detection().mathEnabled()) : 0.0;
        var sentinel = data.sentinelVerdict();
        double sentProb = sentinel != null ? sentinel.probability() : 0.0;
        return buf * 10.0 + sentProb * 50.0 + prob * 20.0;
    }

    public void startSpec(Player mod, Player target) {
        SpecSession existing = sessions.get(mod.getUniqueId());
        if (existing != null) {
            existing.targetId = target.getUniqueId();
            existing.targetName = target.getName();
            mod.teleport(target.getLocation());
            updateBar(mod, existing);
            return;
        }

        BossBar bar = Bukkit.createBossBar("OculusAI Mod", BarColor.GREEN, BarStyle.SEGMENTED_10);
        bar.addPlayer(mod);
        SpecSession session = new SpecSession(mod, target, bar);
        sessions.put(mod.getUniqueId(), session);

        hideFromNonStaff(mod);
        mod.setGameMode(GameMode.ADVENTURE);
        mod.setAllowFlight(true);
        mod.setFlying(true);
        mod.setInvulnerable(true);
        mod.setCollidable(false);

        equipHotbar(mod);
        mod.teleport(target.getLocation());
        updateBar(mod, session);
    }

    public boolean stopSpec(Player mod, boolean notify) {
        SpecSession session = sessions.remove(mod.getUniqueId());
        if (session == null) {
            return false;
        }
        session.bossBar.removeAll();
        mod.getInventory().clear();
        mod.getInventory().setStorageContents(session.contents);
        mod.getInventory().setArmorContents(session.armor);
        mod.getInventory().setItemInOffHand(session.offhand);
        mod.setInvulnerable(false);
        mod.setCollidable(true);
        mod.setGameMode(session.previousMode);
        mod.setAllowFlight(session.allowFlight);
        if (session.allowFlight) {
            mod.setFlying(session.flying);
        }
        showToAll(mod);
        if (session.origin != null && session.origin.getWorld() != null) {
            mod.teleport(session.origin);
        }
        if (notify) {
            mod.sendMessage(plugin.config().prefix() + Msg.parse("<white>Вы вышли из режима наблюдения."));
        }
        return true;
    }

    private void equipHotbar(Player mod) {
        mod.getInventory().clear();
        mod.getInventory().setItem(SLOT_KICK, makeItem(Material.IRON_AXE, "§eКикнуть за читы §7(ПКМ)"));
        mod.getInventory().setItem(SLOT_BAN, makeItem(Material.NETHERITE_SWORD, "§cЗабанить за читы §7(ПКМ)"));
        mod.getInventory().setItem(SLOT_NEXT, makeItem(Material.COMPASS, "§bСледующий подозреваемый §7(ПКМ)"));
        mod.getInventory().setItem(SLOT_PROFILE, makeItem(Material.BOOK, "§fПрофиль игрока §7(ПКМ)"));
        mod.getInventory().setItem(SLOT_CLEAR, makeItem(Material.LIME_DYE, "§aСбросить буфер (чистый) §7(ПКМ)"));
        mod.getInventory().setItem(SLOT_EXIT, makeItem(Material.RED_BED, "§cВыйти из спектата §7(ПКМ)"));
    }

    private static ItemStack makeItem(Material mat, String displayName) {
        ItemStack stack = new ItemStack(mat);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(displayName);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private void hideFromNonStaff(Player mod) {
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other.getUniqueId().equals(mod.getUniqueId())) {
                continue;
            }
            if (!isStaff(other)) {
                other.hidePlayer(plugin, mod);
            }
        }
    }

    private void showToAll(Player mod) {
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (!other.getUniqueId().equals(mod.getUniqueId())) {
                other.showPlayer(plugin, mod);
            }
        }
    }

    private static boolean isStaff(Player player) {
        return player.isOp()
                || player.hasPermission("oculusai.admin")
                || player.hasPermission("oculusai.mod");
    }

    private void updateBars() {
        for (Map.Entry<UUID, SpecSession> entry : sessions.entrySet()) {
            Player mod = Bukkit.getPlayer(entry.getKey());
            if (mod == null || !mod.isOnline()) {
                continue;
            }
            updateBar(mod, entry.getValue());
        }
    }

    private void updateBar(Player mod, SpecSession session) {
        Player target = Bukkit.getPlayer(session.targetId);
        if (target == null || !target.isOnline()) {
            session.bossBar.setTitle("§c" + session.targetName + " §7(оффлайн) — ПКМ по компасу для переключения");
            session.bossBar.setColor(BarColor.WHITE);
            session.bossBar.setProgress(0.0);
            return;
        }
        PlayerData data = plugin.data().get(target.getUniqueId());
        double maxBuf = Math.max(1.0, plugin.config().bufferMax());
        double buf = data != null ? data.buffer() : 0.0;
        double prob = (data != null && data.windowsAnalysed() > 0)
                ? data.displayProbability(!plugin.detection().mathEnabled())
                : 0.0;
        var sentinel = data != null ? data.sentinelVerdict() : null;
        String sentLabel = sentinel != null ? sentinel.label() : "—";
        int ping = 0;
        try {
            ping = target.getPing();
        } catch (Throwable ignored) {
        }

        String focusTag = isFocused(target.getUniqueId()) ? "§d[SEL] " : "";
        String probStr = (data != null && data.windowsAnalysed() > 0)
                ? String.format("%.0f%%", prob * 100.0)
                : "—";
        String title = String.format(
                "%s§f%s §8| §7Score: §b%s §8| §7Buf: §e%.1f/%.0f §8| §7Sentinel: §d%s §8| §7Ping: §f%dms",
                focusTag, target.getName(), probStr, buf, maxBuf, sentLabel, ping
        );
        session.bossBar.setTitle(title);
        session.bossBar.setProgress(Math.max(0.0, Math.min(1.0, buf / maxBuf)));
        if (buf >= maxBuf * 0.5 || prob >= 0.85) {
            session.bossBar.setColor(BarColor.RED);
        } else if (buf >= maxBuf * 0.2 || prob >= 0.60) {
            session.bossBar.setColor(BarColor.YELLOW);
        } else {
            session.bossBar.setColor(BarColor.GREEN);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteract(PlayerInteractEvent event) {
        Player mod = event.getPlayer();
        SpecSession session = sessions.get(mod.getUniqueId());
        if (session == null) {
            return;
        }
        if (event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        event.setCancelled(true);
        long now = System.currentTimeMillis();
        if (now - session.lastActionMs < 400L) {
            return;
        }
        session.lastActionMs = now;

        int slot = mod.getInventory().getHeldItemSlot();
        String targetName = session.targetName;
        switch (slot) {
            case SLOT_KICK -> {
                mod.performCommand("ai kick " + targetName);
                cycleNextOrExit(mod, session);
            }
            case SLOT_BAN -> {
                mod.performCommand("ai ban " + targetName);
                cycleNextOrExit(mod, session);
            }
            case SLOT_NEXT -> cycleNext(mod, session);
            case SLOT_PROFILE -> mod.performCommand("ai player " + targetName);
            case SLOT_CLEAR -> {
                PlayerData td = plugin.data().get(session.targetId);
                if (td != null) {
                    td.resetBuffer();
                    plugin.alerts().reset(td.uuid(), "aim");
                    mod.sendMessage(plugin.config().prefix() + Msg.parse(
                            "<white>Буфер игрока <accent>" + targetName + "<white> сброшен."));
                    updateBar(mod, session);
                }
            }
            case SLOT_EXIT -> stopSpec(mod, true);
            default -> {}
        }
    }

    private void cycleNext(Player mod, SpecSession session) {
        List<PlayerData> suspects = topSuspects(20, mod.getUniqueId());
        if (suspects.isEmpty()) {
            mod.sendMessage(plugin.config().prefix() + Msg.parse("<gray>Других игроков онлайн нет."));
            return;
        }
        int curIdx = -1;
        for (int i = 0; i < suspects.size(); i++) {
            if (suspects.get(i).uuid().equals(session.targetId)) {
                curIdx = i;
                break;
            }
        }
        PlayerData next = suspects.get((curIdx + 1) % suspects.size());
        startSpec(mod, next.player());
        mod.sendMessage(plugin.config().prefix() + Msg.parse(
                "<white>Переключение на <accent>" + next.name() + "<white>."));
    }

    private void cycleNextOrExit(Player mod, SpecSession session) {
        List<PlayerData> suspects = topSuspects(10, mod.getUniqueId());
        for (PlayerData candidate : suspects) {
            if (!candidate.uuid().equals(session.targetId)) {
                startSpec(mod, candidate.player());
                return;
            }
        }
        stopSpec(mod, true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (isSpectating(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onInvClick(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player p && isSpectating(p.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent event) {
        if (isSpectating(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player p && isSpectating(p.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onAttack(EntityDamageByEntityEvent event) {
        if (event.getDamager() instanceof Player p && isSpectating(p.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player joined = event.getPlayer();
        if (isStaff(joined)) {
            return;
        }
        for (UUID modId : sessions.keySet()) {
            Player mod = Bukkit.getPlayer(modId);
            if (mod != null && mod.isOnline()) {
                joined.hidePlayer(plugin, mod);
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player left = event.getPlayer();
        UUID leftId = left.getUniqueId();
        if (isSpectating(leftId)) {
            stopSpec(left, false);
        }
        focusWatchers.remove(leftId);
        lastFocusLogMs.remove(leftId);
        clearSelection(leftId);
    }
}
