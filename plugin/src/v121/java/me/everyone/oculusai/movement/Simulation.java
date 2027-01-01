package me.everyone.oculusai.movement;

import com.destroystokyo.paper.event.player.PlayerElytraBoostEvent;
import io.netty.channel.Channel;
import io.papermc.paper.entity.TeleportFlag;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.Check;
import me.everyone.oculusai.check.Checks;
import me.everyone.oculusai.check.CheckResult;
import me.everyone.oculusai.core.Service;
import me.everyone.oculusai.core.threading.TickLoop;
import me.everyone.oculusai.player.PlayerData;
import me.everyone.packetapi.PacketAPI;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Firework;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Minecart;
import org.bukkit.entity.Player;
import org.bukkit.entity.Shulker;
import org.bukkit.entity.Vehicle;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Event;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import com.destroystokyo.paper.event.player.PlayerLaunchProjectileEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.BoundingBox;

/**
 * Replays every client tick and reports players who end up where an unmodified client could not.
 * Whoever breaks the rules is put back until they stop; commands run only when the config names them.
 */
public final class Simulation implements Service, Listener {

    private static final int PING_PERIOD = 4;
    private static final int STEPS_PER_TICK = 40;
    private static final long CHANGE_GRACE = 600_000_000L;
    /** What the world around a change the client may not know yet can add to a move. */
    private static final double UNKNOWN_BLOCK = 0.5D;
    private static final long PISTON_GRACE = 1_000_000_000L;
    private static final int[][] AROUND = {{0, 0, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1},
            {0, 0, -1}};
    private static final double PISTON_PUSH = 1.05D;
    /** Ticks a refused knockback is carried out for. */
    private static final int FLIGHT = 10;
    /** A client that answers this long without a tick is holding its movement back. */
    private static final long SILENCE = 700_000_000L;
    private static final List<Flags.Kind> COOLING = List.of(Flags.Kind.PACKETS, Flags.Kind.HITBOX, Flags.Kind.REACH,
            Flags.Kind.WALL, Flags.Kind.BLOCKS, Flags.Kind.PUSH, Flags.Kind.BREAK, Flags.Kind.PLACE, Flags.Kind.USE,
            Flags.Kind.CRITICALS, Flags.Kind.SPRINT, Flags.Kind.TOTEM, Flags.Kind.BACKTRACK, Flags.Kind.STRAFE,
            Flags.Kind.DIRECTION, Flags.Kind.AIRSTUCK);
    private static final List<String> OTHER_ATTRIBUTES = List.of("bounciness", "air_drag_modifier", "friction_modifier");

    private record Piston(UUID world, int x, int y, int z, long atNanos) {
    }

    private static final class Followed {
        final Link link;
        final Tracker tracker;
        final TickClock clock = new TickClock();
        final Map<Long, Long> changed = new HashMap<>();
        /** Changes the client did not make itself. */
        final Map<Long, Long> foreign = new HashMap<>();
        final Map<Long, Long> clicked = new HashMap<>();
        final Deque<Link.Change> toConfirm = new ArrayDeque<>();
        final Set<Long> pretend = new HashSet<>();
        final List<Firework> rockets = new ArrayList<>(2);
        UUID world;
        boolean sameVersion;
        /** What has built up against each kind of cheating. */
        final double[] heat = new double[Flags.Kind.values().length];
        /** Where the player last was by the rules. */
        double[] safe;
        /** Until when an answer to our own teleport is awaited. */
        long returning;
        long returned;
        int sinks;
        /** How far the player fell while claiming to stand. */
        double hiddenFall;
        double lastY = Double.NaN;
        long swapBlocked;
        int blatant;
        long respawned;
        final Set<Flags.Kind> caught = java.util.EnumSet.noneOf(Flags.Kind.class);
        int age;
        /** For how many server ticks an item has been in use. */
        int usedFor;
        /** Whether another player is close enough to be fought. */
        boolean near;
        /** How many entities were close lately, by server tick. */
        final byte[] close = new byte[128];
        /** Where the player was, by server tick. */
        final double[][] spots = new double[128][];
        /** How long pings took lately. */
        final long[] trips = new long[128];
        Riding riding;
        int unpushed;
        /** Step of an attack that must slow its sprinting attacker down. */
        long slowedStep;
        /** When it last sat in a vehicle or stood by something solid that is no block, and ticks spent steering a boat. */
        long rode = Long.MIN_VALUE / 2L;
        int aboard;
        /** The newest knockback sent, and the step before which it was sent. */
        Step.Push push;
        long pushStep;
        /** Where a player who refused a knockback is being carried, with what speed, and for how many ticks yet. */
        double[] flung;
        int flying;
        /** When the client last lacked the chunk it is in; without it the client keeps still. */
        long blind = Long.MIN_VALUE / 2L;
        long chunk;
        boolean seen;
        /** Step of the newest attack. */
        long hitStep;
        /** How tall the player may have been, by step. */
        @SuppressWarnings("unchecked")
        final List<Double>[] heights = new List[128];
        /** The block being broken, the step that started it, and the best speed it was worked with. */
        long digging = Long.MIN_VALUE;
        long digStep;
        float digSpeed;
        org.bukkit.block.Block digBlock;
        /** Serial that tells when the client saw its totem go, the step after it, and the newest step. */
        long totemSerial;
        long totemStep;
        long lastStep;
        /** How tall the player was, by server tick. */
        final float[] tall = new float[128];

        Followed(Link link, Tracker tracker, UUID world, boolean sameVersion) {
            this.link = link;
            this.tracker = tracker;
            this.world = world;
            this.sameVersion = sameVersion;
        }
    }

    private record Movement(Flags.Kind kind) implements Check {
        @Override
        public String id() {
            return kind.id;
        }

        @Override
        public boolean immediate() {
            return true;
        }
    }

    private final OculusAI plugin;
    private final Map<Flags.Kind, Check> checks = new EnumMap<>(Flags.Kind.class);
    private final Map<Flags.Kind, List<Flags.Action>> actions = new EnumMap<>(Flags.Kind.class);
    private final Flags flags = new Flags();
    private final Map<UUID, Followed> followed = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> unsupported = new ConcurrentHashMap<>();
    private final Deque<Piston> pistons = new java.util.concurrent.ConcurrentLinkedDeque<>();
    private final List<Attribute> others = new ArrayList<>();
    private Method toBukkit;
    private TickLoop.Handle task;
    private double threshold;
    private double limit;
    private boolean stops;
    private int kickAt;
    private final Set<Flags.Kind> active = java.util.EnumSet.noneOf(Flags.Kind.class);
    private int ticks;

    public Simulation(OculusAI plugin) {
        this.plugin = plugin;
        for (Flags.Kind kind : Flags.Kind.values()) {
            checks.put(kind, new Movement(kind));
        }
    }

    @Override
    public void enable() {
        var config = plugin.getConfig();
        active.clear();
        boolean wanted = config.contains(Checks.MOVEMENT_PATH, true) && config.getBoolean(Checks.MOVEMENT_PATH);
        // Old installations stored enabled=true for every check behind a disabled master switch.
        if (!config.contains("checks.individual-checks", true)) {
            if (!wanted) {
                for (Check check : checks.values()) config.set(check.enabledPath(), false);
                config.set(Checks.MOVEMENT_PATH, true);
                wanted = true;
            }
            config.set("checks.individual-checks", true);
            plugin.saveConfig();
        }
        plugin.checks().movement(List.copyOf(checks.values()), this::status);
        if (!wanted) {
            return;
        }
        for (Flags.Kind kind : Flags.Kind.values()) {
            if (config.getBoolean(checks.get(kind).enabledPath(), false)) {
                active.add(kind);
            }
        }
        if (active.isEmpty()) {
            return;
        }
        stops = config.getBoolean("checks.simulation.setback", true);
        kickAt = config.getInt("checks.badpackets.kick-at", 3);
        threshold = Math.max(1.0E-5D, config.getDouble("checks.simulation.threshold", 0.001D));
        limit = Math.max(1.0D, config.getDouble("checks.simulation.buffer", 3.0D));
        flags.fade(Math.max(1.0D, config.getDouble("checks.simulation.flags.fade-seconds", 30.0D)));
        for (Flags.Kind kind : Flags.Kind.values()) {
            actions.put(kind, readActions(config.getStringList("checks.simulation.flags.commands." + kind.id)));
        }
        others.clear();
        for (String name : OTHER_ATTRIBUTES) {
            Attribute attribute = Registry.ATTRIBUTE.get(NamespacedKey.minecraft(name));
            if (attribute != null) {
                others.add(attribute);
            }
        }
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            plugin.platform().onEntity(player, () -> follow(player));
        }
        task = plugin.ticks().every(1L, this::tick);
    }

    @Override
    public void disable() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        HandlerList.unregisterAll(this);
        for (Followed one : followed.values()) {
            release(one);
        }
        followed.clear();
        unsupported.clear();
        pistons.clear();
    }

    @Override
    public void reload() {
        disable();
        enable();
    }

    // ── Players ──────────────────────────────────────────────────────────────

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        follow(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        unsupported.remove(event.getPlayer().getUniqueId());
        Followed one = followed.remove(event.getPlayer().getUniqueId());
        if (one != null) {
            release(one);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorld(PlayerChangedWorldEvent event) {
        Followed one = followed.get(event.getPlayer().getUniqueId());
        if (one != null) {
            one.world = event.getPlayer().getWorld().getUID();
            one.changed.clear();
            one.foreign.clear();
            one.clicked.clear();
            one.pretend.clear();
            one.toConfirm.clear();
            one.tracker.suspend(null);
            one.safe = null;
            one.hiddenFall = 0.0D;
        }
    }

    /** Whoever keeps clicking while walking gets no more clicks through. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onClick(InventoryClickEvent event) {
        Followed one = followed.get(event.getWhoClicked().getUniqueId());
        if (one != null && stops && hot(one, Flags.Kind.INVENTORY) && one.link.walking()) {
            event.setCancelled(true);
            return;
        }
        boolean totem = event.getClick() == org.bukkit.event.inventory.ClickType.SWAP_OFFHAND
                ? event.getCurrentItem() != null && event.getCurrentItem().getType() == Material.TOTEM_OF_UNDYING
                : event.getSlot() == 40 && event.getCursor() != null
                && event.getCursor().getType() == Material.TOTEM_OF_UNDYING;
        if (totem && event.getWhoClicked() instanceof Player player && refilled(player)) {
            event.setCancelled(true);
        }
    }

    /** A client using an item drops its attack clicks. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onAttack(PrePlayerAttackEntityEvent event) {
        Player player = event.getPlayer();
        Followed one = followed.get(player.getUniqueId());
        if (one == null || exemption(player, one) != null) {
            return;
        }
        if (stops && System.nanoTime() < one.swapBlocked) {
            event.setCancelled(true);
            return;
        }
        int target = event.getAttacked().getEntityId();
        Act act = one.link.act(done -> done.kind == Act.Kind.ATTACK && done.entity == target);
        if (act != null && event.getAttacked() instanceof Player other && watched(player)
                && refuse(player, one, act, Sight.attack(player, act, eyes(player, one, act), other.getWidth(),
                        tallest(other, one.link.lagTicks() + 8), key -> uncertain(one, key)))) {
            event.setCancelled(true);
            return;
        }
        if (act != null && event.getAttacked() instanceof Player other && watched(player)) {
            // The client only slows down for a hit it holds for charged, by its own ticks.
            if (act.sprinting && act.rested > 20.0D / Math.max(0.1D, value(player, Attribute.ATTACK_SPEED, 4.0D))) {
                one.slowedStep = act.step;
            }
            one.hitStep = act.step;
            if (outdated(player, one, act, other) && stops) {
                event.setCancelled(true);
                return;
            }
        }
        if (slowedByItem(player) && one.usedFor > one.link.lagTicks() + 3
                && (suspect(player, one, Flags.Kind.ACTIONS, 3.0D, 1.0D, "attacks while using an item")
                || hot(one, Flags.Kind.ACTIONS)) && stops) {
            event.setCancelled(true);
        }
    }

    /** Whether the target left this spot longer ago than the connection explains, while the client's own packets flow. */
    private boolean outdated(Player player, Followed one, Act act, Player target) {
        Followed other = followed.get(target.getUniqueId());
        if (other == null || !active.contains(Flags.Kind.BACKTRACK) || one.age < 200 || other.age < 128
                || !one.link.steady()) {
            return false;
        }
        long usual = Long.MAX_VALUE;
        for (long trip : one.trips) {
            usual = Math.min(usual, trip);
        }
        if (one.link.roundTripNanos() - usual < 90_000_000L) {
            return false;
        }
        double range = value(player, Attribute.ENTITY_INTERACTION_RANGE, 3.0D);
        double half = target.getWidth() / 2.0D;
        double nearest = Double.MAX_VALUE;
        for (int i = 0; i < Math.min(120, usual / 50_000_000L + 5L); i++) {
            double[] at = other.spots[other.age - i & 127];
            if (at == null) {
                return false;
            }
            double dx = Math.max(0.0D, Math.abs(at[0] - act.x) - half);
            double dz = Math.max(0.0D, Math.abs(at[2] - act.z) - half);
            nearest = Math.min(nearest, Math.hypot(dx, dz));
        }
        return nearest > range + 0.15D && (suspect(player, one, Flags.Kind.BACKTRACK, 3.0D, 1.0D, String.format(Locale.ROOT,
                "hits where the target was, now %.2f away, ping up by %d ms", nearest,
                (one.link.roundTripNanos() - usual) / 1_000_000L)) || hot(one, Flags.Kind.BACKTRACK));
    }

    /** A critical hit needs a fall, and whoever the replay sees standing does not fall. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (!event.isCritical() || !(event.getDamager() instanceof Player player)) {
            return;
        }
        Followed one = followed.get(player.getUniqueId());
        if (one != null && exemption(player, one) == null && watched(player) && one.tracker.grounded()
                && one.lastStep <= one.hitStep && one.hitStep - one.lastStep <= 1L
                && active.contains(Flags.Kind.CRITICALS)) {
            suspect(player, one, Flags.Kind.CRITICALS, 2.0D, 1.0D, "critical hit while standing");
            if (stops) {
                event.setDamage(event.getDamage() / 1.5D);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Followed one = followed.get(event.getPlayer().getUniqueId());
        if (one != null && tooMany(event.getPlayer(), one, Flags.Kind.PLACE, "blocks placed")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onThrow(PlayerLaunchProjectileEvent event) {
        Followed one = followed.get(event.getPlayer().getUniqueId());
        if (one != null && tooMany(event.getPlayer(), one, Flags.Kind.USE, "items thrown")) {
            event.setCancelled(true);
        }
    }

    /** Holding the button repeats every fourth tick, and nobody clicks once per tick for a second. */
    private boolean tooMany(Player player, Followed one, Flags.Kind kind, String what) {
        if (!active.contains(kind) || exemption(player, one) != null || !watched(player)) {
            return false;
        }
        int times = one.link.used(kind == Flags.Kind.PLACE);
        if (times < 18) {
            return false;
        }
        suspect(player, one, kind, 3.0D, 1.0D, what + " in a second: " + times);
        return stops;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent event) {
        Player player = event.getPlayer();
        Followed one = followed.get(player.getUniqueId());
        if (one == null || !active.contains(Flags.Kind.USE) || exemption(player, one) != null || !watched(player)) {
            return;
        }
        int needed = event.getItem().getMaxItemUseDuration(player);
        if (one.usedFor > 0 && one.usedFor + 2 < needed * 0.8D) {
            suspect(player, one, Flags.Kind.USE, 2.0D, 1.0D, "finished an item in " + one.usedFor + " of " + needed
                    + " ticks");
            if (stops) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onVehicleTeleport(org.bukkit.event.entity.EntityTeleportEvent event) {
        for (Entity rider : event.getEntity().getPassengers()) {
            Followed one = followed.get(rider.getUniqueId());
            if (one != null) {
                one.riding = null;
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTotem(EntityResurrectEvent event) {
        Followed one = event.getEntity() instanceof Player player ? followed.get(player.getUniqueId()) : null;
        if (one != null) {
            one.totemSerial = one.link.upcoming();
            one.totemStep = 0L;
            one.link.ping();
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        if (event.getOffHandItem() != null && event.getOffHandItem().getType() == Material.TOTEM_OF_UNDYING
                && refilled(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    /** Nobody sees a totem go and has the next one in hand within two ticks, time after time. */
    private boolean refilled(Player player) {
        Followed one = followed.get(player.getUniqueId());
        if (one == null || one.totemSerial == 0L || !active.contains(Flags.Kind.TOTEM)
                || exemption(player, one) != null || !watched(player)) {
            return false;
        }
        replay(player, one, null, Long.MAX_VALUE);
        if (one.totemStep == 0L) {
            return false;
        }
        long took = one.lastStep - one.totemStep;
        one.totemSerial = 0L;
        return took <= 2L && suspect(player, one, Flags.Kind.TOTEM, 2.0D, 1.5D,
                "next totem in hand after " + Math.max(0L, took) * 50L + " ms") && stops;
    }

    /** Clicking a block starts breaking it or places against it. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent event) {
        boolean dig = event.getAction() == Action.LEFT_CLICK_BLOCK;
        if (event.getClickedBlock() != null && (dig || event.getAction() == Action.RIGHT_CLICK_BLOCK
                && event.getHand() != null)
                && impossible(event.getPlayer(), dig ? Act.Kind.DIG : Act.Kind.PLACE, event.getClickedBlock())) {
            event.setUseInteractedBlock(Event.Result.DENY);
            event.setUseItemInHand(Event.Result.DENY);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (impossible(event.getPlayer(), Act.Kind.DIG, event.getBlock())) {
            event.setCancelled(true);
        }
        Followed one = followed.get(event.getPlayer().getUniqueId());
        if (one != null) {
            one.digging = Long.MIN_VALUE;
            one.digBlock = null;
        }
    }

    private boolean impossible(Player player, Act.Kind kind, org.bukkit.block.Block block) {
        Followed one = followed.get(player.getUniqueId());
        if (one == null) {
            return false;
        }
        Act act = one.link.act(done -> done.kind == kind && done.blockX == block.getX()
                && done.blockY == block.getY() && done.blockZ == block.getZ());
        if (act == null || exemption(player, one) != null || !watched(player)) {
            return false;
        }
        return kind == Act.Kind.DIG && hurried(player, one, act, block) || active.contains(Flags.Kind.BLOCKS)
                && refuse(player, one, act, Sight.block(player, act, eyes(player, one, act), key -> uncertain(one, key)));
    }

    /** Whether a block broke in fewer ticks than even the best speed seen while digging needs. */
    private boolean hurried(Player player, Followed one, Act act, org.bukkit.block.Block block) {
        long key = WorldTerrain.key(block.getX(), block.getY(), block.getZ());
        float speed = block.getBreakSpeed(player);
        if (one.digging != key) {
            one.digging = key;
            one.digStep = act.step;
            one.digSpeed = speed;
            one.digBlock = block;
            return false;
        }
        double done = (act.step - one.digStep + 1L) * (double) Math.max(speed, one.digSpeed);
        if (act.start) {
            one.digStep = act.step;
            one.digSpeed = speed;
            return false;
        }
        if (!active.contains(Flags.Kind.BREAK) || done >= 0.93D) {
            return false;
        }
        boolean sure = suspect(player, one, Flags.Kind.BREAK, 2.0D, 1.0D, String.format(Locale.ROOT, "breaks %s after %d%% of the work",
                block.getType().name().toLowerCase(Locale.ROOT), (int) (done * 100.0D)));
        return stops && (sure || hot(one, Flags.Kind.BREAK));
    }

    /** Reports what the client could not have done; true when it must not happen either. */
    private boolean refuse(Player player, Followed one, Act act, Sight.Fault fault) {
        if (fault == null || !active.contains(fault.kind())) {
            return false;
        }
        if (plugin.getLogger().isLoggable(Level.FINE)) {
            plugin.getLogger().fine("Act of " + player.getName() + " refused: " + fault.detail() + " | " + act + " " + act.note);
        }
        suspect(player, one, fault.kind(), 2.0D, 1.0D, fault.detail());
        return stops;
    }

    private boolean watched(Player player) {
        return plugin.config().checksEnabled() && plugin.config().analysisEnabled()
                && !plugin.bypass().isBypassed(player);
    }

    /** The heights the client's eyes may have had, by the pose the replay arrives at. */
    private List<Double> eyes(Player player, Followed one, Act act) {
        replay(player, one, null, act.step);
        // A busy server judges a click late, when the replay is already past the tick it was made in.
        List<Double> tall = one.lastStep < act.step ? one.tracker.heights()
                : one.lastStep - act.step < one.heights.length && one.heights[(int) (act.step & 127)] != null
                ? new ArrayList<>(one.heights[(int) (act.step & 127)]) : new ArrayList<>();
        if (!tall.isEmpty()) {
            // Two histories with different poses can explain the same way; the server has its own opinion.
            tall.add(player.getHeight());
        }
        List<Double> eyes = new ArrayList<>(3);
        double scale = value(player, Attribute.SCALE, 1.0D);
        for (double height : tall) {
            double eye = (height < scale ? 0.4F : height < 1.7D * scale ? 1.27F : 1.62F) * scale;
            if (!eyes.contains(eye)) {
                eyes.add(eye);
            }
        }
        return eyes.isEmpty() ? List.of((double) 1.62F * scale, 1.27F * scale, 0.4F * scale) : eyes;
    }

    private double tallest(Player target, int ticks) {
        double most = target.getHeight();
        Followed one = followed.get(target.getUniqueId());
        for (int i = 0; one != null && i < Math.min(ticks, 128); i++) {
            most = Math.max(most, one.tall[one.age - i & 127]);
        }
        return most;
    }

    private static boolean uncertain(Followed one, long key) {
        Long at = one.foreign.get(key);
        return at != null && System.nanoTime() - at < CHANGE_GRACE + one.link.roundTripNanos()
                || one.pretend.contains(key);
    }

    /** Judges a move before the server carries it out, so that nobody ever sees an impossible one. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Followed one = event.getClass() == PlayerMoveEvent.class ? followed.get(event.getPlayer().getUniqueId()) : null;
        if (one == null || event.getPlayer().isInsideVehicle()) {
            return;
        }
        try {
            replay(event.getPlayer(), one, event.getTo(), Long.MAX_VALUE);
        } catch (Throwable failure) {
            drop(event.getPlayer(), one, failure);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBoost(PlayerElytraBoostEvent event) {
        Followed one = followed.get(event.getPlayer().getUniqueId());
        if (one != null) {
            one.rockets.add(event.getFirework());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onExtend(BlockPistonExtendEvent event) {
        piston(event.getBlock().getLocation());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onRetract(BlockPistonRetractEvent event) {
        piston(event.getBlock().getLocation());
    }

    private void piston(Location at) {
        pistons.addLast(new Piston(at.getWorld().getUID(), at.getBlockX(), at.getBlockY(), at.getBlockZ(),
                System.nanoTime()));
        while (pistons.size() > 512) {
            pistons.pollFirst();
        }
    }

    private void follow(Player player) {
        try {
            int protocol = protocol(player);
            Physics physics = Physics.forProtocol(protocol);
            Channel channel = PacketAPI.get().getChannel(player);
            if (physics == null || channel == null) {
                unsupported.put(player.getUniqueId(), protocol);
                plugin.getLogger().info("Movement of " + player.getName()
                        + " is not checked: client protocol " + protocol);
                return;
            }
            Location at = player.getLocation();
            int keys = 0;
            try {
                var input = player.getCurrentInput();
                keys = (input.isForward() ? Step.FORWARD : 0) | (input.isBackward() ? Step.BACKWARD : 0)
                        | (input.isLeft() ? Step.LEFT : 0) | (input.isRight() ? Step.RIGHT : 0)
                        | (input.isJump() ? Step.JUMP : 0) | (input.isSneak() ? Step.SHIFT : 0);
            } catch (LinkageError older) {
                // The first key change fills it in.
            }
            Link link = new Link(PacketAPI.get().resolver(), player.getEntityId(), at.getYaw(), at.getPitch(),
                    keys, player.isSprinting());
            channel.eventLoop().execute(() -> {
                var pipeline = channel.pipeline();
                if (pipeline.get(Link.NAME) != null) {
                    pipeline.remove(Link.NAME);
                }
                if (pipeline.get("packet_handler") != null) {
                    pipeline.addBefore("packet_handler", Link.NAME, link);
                }
            });
            boolean same = protocol == Bukkit.getUnsafe().getProtocolVersion();
            Tracker tracker = new Tracker(physics, at.getX(), at.getY(), at.getZ());
            // The client is still catching up on what the server tells it at the start.
            tracker.quiet(60);
            followed.put(player.getUniqueId(), new Followed(link, tracker, player.getWorld().getUID(), same));
        } catch (Throwable failure) {
            plugin.getLogger().log(Level.WARNING, "Movement of " + player.getName() + " cannot be checked", failure);
        }
    }

    private static void release(Followed one) {
        Link link = one.link;
        Channel channel = link.channel();
        if (channel != null) {
            channel.eventLoop().execute(() -> {
                if (channel.pipeline().get(Link.NAME) == link) {
                    channel.pipeline().remove(link);
                }
            });
        }
    }

    private static int protocol(Player player) {
        if (Bukkit.getPluginManager().getPlugin("ViaVersion") != null) {
            try {
                Object api = Class.forName("com.viaversion.viaversion.api.Via").getMethod("getAPI").invoke(null);
                return (int) Class.forName("com.viaversion.viaversion.api.ViaAPI")
                        .getMethod("getPlayerVersion", UUID.class).invoke(api, player.getUniqueId());
            } catch (ReflectiveOperationException absent) {
                // Fall through to what the connection said.
            }
        }
        return player.getProtocolVersion();
    }

    // ── Every server tick ────────────────────────────────────────────────────

    private void tick() {
        long now = System.nanoTime();
        while (!pistons.isEmpty() && now - pistons.peekFirst().atNanos() > 3_000_000_000L) {
            pistons.pollFirst();
        }
        if (++ticks % 1200 == 0) {
            flags.sweep(System.currentTimeMillis());
        }
        for (var entry : followed.entrySet()) {
            Player player = plugin.getServer().getPlayer(entry.getKey());
            if (player == null) {
                continue;
            }
            Followed one = entry.getValue();
            if (plugin.platform().folia()) {
                plugin.platform().onEntity(player, () -> judge(player, one));
            } else {
                judge(player, one);
            }
        }
    }

    private void judge(Player player, Followed one) {
        try {
            follow(player, one);
        } catch (Throwable failure) {
            drop(player, one, failure);
        }
    }

    private void drop(Player player, Followed one, Throwable failure) {
        followed.remove(player.getUniqueId(), one);
        release(one);
        plugin.getLogger().log(Level.WARNING, "Movement check stopped for " + player.getName(), failure);
    }

    private void follow(Player player, Followed one) {
        long now = System.nanoTime();
        one.age++;
        one.usedFor = slowedByItem(player) ? one.usedFor + 1 : 0;
        one.near = one.age % 10 == 0 ? others(player) : one.near;
        one.tall[one.age & 127] = (float) player.getHeight();
        one.close[one.age & 127] = one.age % 2 == 0 ? (byte) close(player) : one.close[one.age - 1 & 127];
        Location here = player.getLocation();
        one.spots[one.age & 127] = new double[] {here.getX(), here.getY(), here.getZ()};
        one.trips[one.age & 127] = one.link.roundTripNanos();
        if (one.digBlock != null) {
            one.digSpeed = Math.max(one.digSpeed, one.digBlock.getWorld() == here.getWorld()
                    ? one.digBlock.getBreakSpeed(player) : 0.0F);
        }
        long chunk = Chunk.getChunkKey(here);
        if (one.chunk != chunk || !one.seen) {
            // Paper 1.21.4 denies having sent chunks that are on its own list.
            one.seen = player.isChunkSent(chunk) || player.getSentChunkKeys().contains(chunk);
            one.chunk = chunk;
            one.blind = one.seen ? one.blind : now;
        }
        carry(player, one);
        silent(player, one, now);
        ride(player, one);
        one.rockets.removeIf(rocket -> !rocket.isValid());
        boolean changed = one.tracker.observe(one.link.upcoming(), traits(player), player.isGliding(),
                slowedByItem(player), one.rockets.size());
        // With others in reach it matters to the tick what this client has seen.
        if (changed || one.age % PING_PERIOD == 0 || one.near) {
            one.link.ping();
        }
        one.tracker.lag(one.link.lagTicks());
        absorbChanges(player, one, now);
        replay(player, one, null, Long.MAX_VALUE);
    }

    private void ride(Player player, Followed one) {
        Entity vehicle = player.getVehicle();
        row(player, one, vehicle);
        if (vehicle == null || !active.contains(Flags.Kind.VEHICLE) || !watched(player) || player.getAllowFlight()
                || player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) {
            one.riding = null;
            one.link.ridden(-1);
            one.link.rides().clear();
            return;
        }
        if (one.riding == null || !one.riding.vehicle().equals(vehicle)) {
            one.riding = new Riding(vehicle);
            one.link.ridden(vehicle.getEntityId());
            one.link.rides().clear();
        }
        cool(one, Flags.Kind.VEHICLE);
        double[] at;
        while ((at = one.link.rides().poll()) != null) {
            if (at.length == 5) {
                one.riding.from(at[0], at[1], at[2]);
                continue;
            }
            if (at.length == 4) {
                one.riding.thrown(at[0], at[1], at[2]);
                continue;
            }
            Riding.Fault fault = one.riding.move(at[0], at[1], at[2]);
            if (fault == null || !suspect(player, one, Flags.Kind.VEHICLE, 6.0D, 0.5D + Math.min(10.0D, fault.offset() * 5.0D),
                    fault.detail())) {
                continue;
            }
            if (stops) {
                double[] safe = one.riding.safe();
                one.riding = null;
                one.link.rides().clear();
                player.leaveVehicle();
                if (safe != null) {
                    Location back = new Location(vehicle.getWorld(), safe[0], safe[1], safe[2],
                            vehicle.getLocation().getYaw(), vehicle.getLocation().getPitch());
                    vehicle.setVelocity(new org.bukkit.util.Vector());
                    if (plugin.platform().folia()) {
                        vehicle.teleportAsync(back);
                    } else {
                        vehicle.teleport(back);
                    }
                }
                return;
            }
        }
    }

    /** Eating may go on while rowing, but nobody can begin it then. */
    private void row(Player player, Followed one, Entity vehicle) {
        one.rode = vehicle == null ? one.rode : System.nanoTime();
        one.aboard = vehicle instanceof Boat && !vehicle.getPassengers().isEmpty()
                && vehicle.getPassengers().get(0).equals(player) ? one.aboard + 1 : 0;
        one.link.steers(one.aboard > one.link.lagTicks() + 10);
        if (one.link.rowed() == 0 || !active.contains(Flags.Kind.ACTIONS) || !watched(player) || !one.link.ticking()) {
            return;
        }
        suspect(player, one, Flags.Kind.ACTIONS, 2.0D, 1.0D, "starts using an item while rowing a boat");
        if (stops) {
            player.clearActiveItem();
        }
    }

    /** Two players that overlap push each other apart; one who never moves for it ignores that. */
    private void pushed(Player player, Followed one, Step step) {
        if (!step.overlapped || one.link.pushless() || !pushable(player)) {
            return;
        }
        if (!one.tracker.unshoved()) {
            one.unpushed = 0;
            return;
        }
        if (++one.unpushed >= 6) {
            one.unpushed = 0;
            if (suspect(player, one, Flags.Kind.PUSH, 2.0D, 1.0D, "is not pushed by the player it stands in")) {
                stop(player, one);
            }
        }
    }

    private static boolean pushable(Player player) {
        BoundingBox around = player.getBoundingBox().expand(0.1D, 0.0D, 0.1D).shift(0.0D, 0.05D, 0.0D);
        if (climbs(player) || player.getWorld().hasCollisionsIn(around)) {
            return false;
        }
        for (Entity near : player.getNearbyEntities(1.5D, 1.5D, 1.5D)) {
            if (near instanceof LivingEntity other && (!(other instanceof Player) || other.isDead() || climbs(other)
                    || other.isInsideVehicle() || other.isSleeping() || !((Player) other).isCollidable()
                    || ((Player) other).getGameMode() == GameMode.SPECTATOR || ruled((Player) other))) {
                return false;
            }
        }
        return player.isCollidable() && !ruled(player);
    }

    private static boolean ruled(Player player) {
        org.bukkit.scoreboard.Team team = player.getScoreboard().getEntryTeam(player.getName());
        return team != null && team.getOption(org.bukkit.scoreboard.Team.Option.COLLISION_RULE)
                != org.bukkit.scoreboard.Team.OptionStatus.ALWAYS;
    }

    private static boolean climbs(LivingEntity entity) {
        return entity.isClimbing() || org.bukkit.Tag.CLIMBABLE.isTagged(entity.getLocation().getBlock().getType());
    }

    /** Works off the client's ticks, up to the one that ended at {@code until} if given and before {@code number}. */
    private void replay(Player player, Followed one, Location until, long number) {
        long now = System.nanoTime();
        boolean unsuitable = unsuitable(player, one);
        if (one.link.overflowed()) {
            one.tracker.suspend(null);
            one.clock.reset();
        }
        WorldTerrain terrain = null;
        for (int i = 0; i < STEPS_PER_TICK; i++) {
            Step step = one.link.next(number);
            if (step == null) {
                break;
            }
            if (step.teleport) {
                one.returning = 0L;
                one.safe = new double[] {step.x, step.y, step.z};
            } else {
                timer(player, one, step);
            }
            if (unsuitable) {
                one.tracker.suspend(step);
                one.safe = null;
                one.hiddenFall = 0.0D;
                continue;
            }
            if (terrain == null) {
                terrain = new WorldTerrain(player.getWorld());
            }
            habits(player, one, step);
            weigh(player, one, terrain, step, now);
            one.lastStep = step.number;
            one.heights[(int) (step.number & 127)] = one.tracker.heights();
            if (one.totemSerial != 0L && one.totemStep == 0L && step.acked >= one.totemSerial) {
                one.totemStep = step.number;
            }
            if (step.number == one.slowedStep && one.tracker.kept() && suspect(player, one, Flags.Kind.SPRINT, 2.0D,
                    1.0D, "keeps its full speed after a sprint hit")) {
                stop(player, one);
            }
            pushed(player, one, step);
            one.lastY = step.moved ? step.y : one.lastY;
            if (until != null && step.moved && step.x == until.getX() && step.y == until.getY()
                    && step.z == until.getZ()) {
                break;
            }
        }
    }

    private void weigh(Player player, Followed one, WorldTerrain terrain, Step step, long now) {
        if (!one.sameVersion && !step.pushes.isEmpty()) {
            // Translated velocity is rounded a second time.
            one.tracker.loosen(5.0E-4D);
        }
        for (Step.Push push : step.pushes) {
            if (Math.hypot(push.x(), push.z()) > 0.05D || push.y() > 0.1D) {
                one.push = push;
                one.pushStep = step.number;
            }
        }
        Tracker.Verdict verdict = one.tracker.step(terrain, step, () -> crowd(player, one, step));
        switch (verdict.kind()) {
            case CLEAN -> {
                cool(one, Flags.Kind.SIMULATION);
                cool(one, Flags.Kind.GROUND);
                cool(one, Flags.Kind.VELOCITY);
                if (step.moved && one.returning == 0L) {
                    one.safe = new double[] {step.x, step.y, step.z};
                }
                landed(player, one, step);
            }
            case OFFSET -> {
                if (verdict.offset() < threshold) {
                    return;
                }
                boolean hangs = one.tracker.still();
                boolean excused = hangs && blind(one, now)
                        || excused(player, one, terrain, now, verdict.offset())
                        || verdict.offset() < 0.03D && verdict.where().equals("water") && onSlime(player);
                if (plugin.getLogger().isLoggable(Level.FINE)) {
                    plugin.getLogger().fine("Movement of " + player.getName() + " off by " + verdict.offset()
                            + " (" + verdict.where() + (excused ? ", excused) " : ") ") + one.tracker);
                }
                if (excused) {
                    return;
                }
                if (verdict.offset() >= 0.1D) {
                    one.tracker.disown();
                }
                boolean push = active.contains(Flags.Kind.VELOCITY) && one.tracker.pushed();
                // The further off, the less it takes: a fast flight is stopped at its first move.
                Flags.Kind odd = one.tracker.oddity();
                boolean stuck = !push && hangs && verdict.where().equals("air")
                        && active.contains(Flags.Kind.AIRSTUCK);
                Flags.Kind kind = push ? Flags.Kind.VELOCITY : stuck ? Flags.Kind.AIRSTUCK
                        : odd != null && active.contains(odd) ? odd : Flags.Kind.SIMULATION;
                if (suspect(player, one, kind, push || kind == odd ? 2.0D : limit,
                        verdict.offset() < 0.1D ? 1.0D : 1.0D + Math.min(100.0D, verdict.offset()) * 10.0D,
                        String.format(Locale.ROOT, stuck ? "hangs in the %s, offset %.5f" : "%s, offset %.5f",
                                verdict.where(), verdict.offset()))) {
                    stop(player, one);
                    if (stuck) {
                        sink(player, one);
                    }
                    if (push) {
                        fling(player, one, step.number);
                    }
                }
            }
            case GROUND -> {
                if (excused(player, one, terrain, now, 0.0D)) {
                    return;
                }
                if (step.onGround && step.moved && step.y < one.lastY) {
                    one.hiddenFall += one.lastY - step.y;
                }
                if (suspect(player, one, Flags.Kind.GROUND, limit, 1.0D, step.onGround
                        ? "says it stands on the ground in the air" : "hides standing on the ground")
                        && !step.onGround) {
                    stop(player, one);
                }
            }
            default -> {
                if (step.moved && one.safe == null) {
                    one.safe = new double[] {step.x, step.y, step.z};
                }
            }
        }
    }

    private void timer(Player player, Followed one, Step step) {
        long ahead = one.clock.tick(step.arrivedNanos, step.provenNanos);
        if (ahead <= 0L || !normalSpeed()) {
            cool(one, Flags.Kind.TIMER);
            return;
        }
        if (suspect(player, one, Flags.Kind.TIMER, limit, 1.0D, "ahead by " + ahead / 1_000_000L + " ms")) {
            stop(player, one);
        }
    }

    private void habits(Player player, Followed one, Step step) {
        cool(one, Flags.Kind.INVENTORY);
        cool(one, Flags.Kind.SWAP);
        cool(one, Flags.Kind.ACTIONS);
        // Held movement comes in single bursts, far apart.
        one.heat[Flags.Kind.BLINK.ordinal()] = Math.max(0.0D, one.heat[Flags.Kind.BLINK.ordinal()] - 0.001D);
        for (Flags.Kind kind : COOLING) {
            cool(one, kind);
        }
        if (step.clickedMoving && suspect(player, one, Flags.Kind.INVENTORY, 2.0D, 1.0D,
                "clicks in a window while walking") && stops) {
            player.closeInventory();
            stop(player, one);
        }
        if (step.swapped && suspect(player, one, Flags.Kind.SWAP, 3.0D, 1.0D, "changes slot right after acting")) {
            one.swapBlocked = System.nanoTime() + 1_000_000_000L;
        }
        if (step.broken != null) {
            boolean flagged = suspect(player, one, Flags.Kind.PACKETS, 2.0D, step.blatant ? 2.0D : 1.0D, step.broken);
            if (flagged && step.blatant && kickAt > 0 && ++one.blatant >= kickAt) {
                kick(player);
            }
        }
        if (step.heldNanos > 0L && normalSpeed() && suspect(player, one, Flags.Kind.BLINK, 2.0D, 1.0D,
                "held its movement for " + step.heldNanos / 1_000_000L + " ms")) {
            stop(player, one);
        }
    }

    private void kick(Player player) {
        plugin.getLogger().info("Kicked " + player.getName() + " for impossible packets");
        plugin.platform().onEntity(player, () -> player.kick(net.kyori.adventure.text.Component.text(
                "ru".equalsIgnoreCase(plugin.config().language()) ? "Недопустимые пакеты" : "Invalid packets")));
    }

    private static void cool(Followed one, Flags.Kind kind) {
        one.heat[kind.ordinal()] = Math.max(0.0D, one.heat[kind.ordinal()] - 0.005D);
    }

    /** Whether the player was caught lately, so that the next slip counts at once. */
    private static boolean hot(Followed one, Flags.Kind kind) {
        return one.heat[kind.ordinal()] >= 1.0D && one.caught.contains(kind);
    }

    /** Adds to the suspicion; true when that was enough for a flag. */
    private boolean suspect(Player player, Followed one, Flags.Kind kind, double enough, double weight, String detail) {
        if (!active.contains(kind) || one.returning != 0L && System.nanoTime() < one.returning) {
            return false;
        }
        double heat = one.heat[kind.ordinal()] + weight;
        if (heat < enough) {
            one.heat[kind.ordinal()] = heat;
            return false;
        }
        // Stopped players stay one slip away from the next stop; without stopping that would flood the alerts.
        one.heat[kind.ordinal()] = stops ? enough - 0.5D : enough * 0.5D;
        one.caught.add(kind);
        return raise(player, kind, detail);
    }

    /** Puts the player back where they last were by the rules, lower each time while they hang in the air. */
    private void stop(Player player, Followed one) {
        if (!stops || one.safe == null) {
            return;
        }
        long now = System.nanoTime();
        World world = player.getWorld();
        one.sinks = now - one.returned < 2_000_000_000L ? Math.min(8, one.sinks + 1) : 0;
        if (!player.isInWater() && !player.isInLava()) {
            double half = player.getWidth() / 2.0D - 1.0E-3D;
            for (int i = 0; i < one.sinks; i++) {
                double y = one.safe[1] - 0.25D;
                if (world.hasCollisionsIn(new BoundingBox(one.safe[0] - half, y, one.safe[2] - half,
                        one.safe[0] + half, y + player.getHeight(), one.safe[2] + half))) {
                    break;
                }
                one.safe[1] = y;
            }
        }
        Location here = player.getLocation();
        if (here.getX() == one.safe[0] && here.getY() == one.safe[1] && here.getZ() == one.safe[2]) {
            // The server drops the move being judged only when the player is found elsewhere after it.
            one.safe[1] += 1.0E-7D;
        }
        Location back = new Location(world, one.safe[0], one.safe[1], one.safe[2],
                player.getLocation().getYaw(), player.getLocation().getPitch());
        one.returned = now;
        one.returning = now + 2_000_000_000L + one.link.roundTripNanos();
        if (plugin.platform().folia()) {
            player.teleportAsync(back, TeleportCause.UNKNOWN, TeleportFlag.Relative.YAW, TeleportFlag.Relative.PITCH);
        } else if (!player.teleport(back, TeleportCause.UNKNOWN, TeleportFlag.Relative.YAW,
                TeleportFlag.Relative.PITCH)) {
            one.returning = 0L;
        }
    }

    /** Starts carrying the player along the knockback their client refused. */
    private void fling(Player player, Followed one, long step) {
        // Moves already under way still belong to the same refusal.
        if (!stops || one.safe == null || one.push == null || one.flying > 0
                || step - one.pushStep > one.link.lagTicks() + 20L) {
            return;
        }
        one.flung = new double[] {one.safe[0], one.safe[1], one.safe[2], limited(one.push.x()), limited(one.push.y()),
                limited(one.push.z())};
        one.flying = FLIGHT;
        one.push = null;
    }

    /** Starts lowering a player who hangs in the air. */
    private void sink(Player player, Followed one) {
        if (!stops || one.flying > 0) {
            return;
        }
        Location here = player.getLocation();
        one.flung = new double[] {here.getX(), here.getY(), here.getZ(), 0.0D, -0.0784D, 0.0D};
        one.flying = FLIGHT;
    }

    /** A client whose packets merely got stuck answers nothing either; one that answers has ticked as well. */
    private void silent(Player player, Followed one, long now) {
        if (one.link.silentNanos() < SILENCE || !active.contains(Flags.Kind.AIRSTUCK) || !watched(player)
                || one.age < 100 || now - one.link.respawnedNanos() < 5_000_000_000L || blind(one, now)
                || exemption(player, one) != null || !airborne(player)) {
            return;
        }
        if (one.flying > 0) {
            // Still silent on the way down: all the way, then.
            one.flying = Math.max(one.flying, 2);
        } else if (suspect(player, one, Flags.Kind.AIRSTUCK, 1.0D, 1.0D, String.format(Locale.ROOT,
                "sends no movement for %d ms in the air", one.link.silentNanos() / 1_000_000L))) {
            sink(player, one);
        }
    }

    private static boolean airborne(Player player) {
        return !player.isInWater() && !player.isInLava() && !climbs(player)
                && !player.getWorld().hasCollisionsIn(player.getBoundingBox().expandDirectional(0.0D, -0.1D, 0.0D));
    }

    private static boolean blind(Followed one, long now) {
        return now - one.blind < 2_000_000_000L + one.link.roundTripNanos();
    }

    private static double limited(double speed) {
        return Math.max(-2.0D, Math.min(2.0D, speed));
    }

    /** One tick of that flight, by the game's own fall and drag, stopping at blocks. */
    private void carry(Player player, Followed one) {
        if (one.flying <= 0) {
            return;
        }
        one.flying--;
        double[] at = one.flung;
        Location here = player.getLocation();
        if (player.isDead() || player.isInsideVehicle() || exemption(player, one) != null
                || Math.abs(here.getX() - at[0]) + Math.abs(here.getY() - at[1]) + Math.abs(here.getZ() - at[2]) > 6.0D) {
            one.flying = 0;
            return;
        }
        boolean falling = at[4] <= 0.0D;
        boolean ground = false;
        for (int axis : new int[] {1, 0, 2}) {
            double free = free(player, at, axis, at[3 + axis]);
            ground |= axis == 1 && falling && free != at[4];
            if (free != at[3 + axis]) {
                at[3 + axis] = 0.0D;
            }
            at[axis] += free;
        }
        at[4] = (at[4] - 0.08D) * 0.98D;
        at[3] *= ground ? 0.546D : 0.91D;
        at[5] *= ground ? 0.546D : 0.91D;
        if (ground) {
            one.flying = Math.min(one.flying, 2);
        }
        one.safe = new double[] {at[0], at[1], at[2]};
        one.returned = System.nanoTime();
        one.returning = one.returned + 2_000_000_000L + one.link.roundTripNanos();
        Location to = new Location(player.getWorld(), at[0], at[1], at[2], here.getYaw(), here.getPitch());
        if (plugin.platform().folia()) {
            player.teleportAsync(to, TeleportCause.UNKNOWN, TeleportFlag.Relative.YAW, TeleportFlag.Relative.PITCH);
        } else {
            player.teleport(to, TeleportCause.UNKNOWN, TeleportFlag.Relative.YAW, TeleportFlag.Relative.PITCH);
        }
    }

    /** How much of a move along one axis is free of blocks. */
    private static double free(Player player, double[] at, int axis, double far) {
        double half = player.getWidth() / 2.0D - 1.0E-3D;
        for (double part = 1.0D; part > 0.1D; part -= 0.25D) {
            double way = far * part;
            BoundingBox box = new BoundingBox(at[0] - half, at[1] + 1.0E-3D, at[2] - half, at[0] + half,
                    at[1] + player.getHeight() - 1.0E-3D, at[2] + half);
            box.expandDirectional(axis == 0 ? way : 0.0D, axis == 1 ? way : 0.0D, axis == 2 ? way : 0.0D);
            if (!player.getWorld().hasCollisionsIn(box)) {
                return way;
            }
        }
        return 0.0D;
    }

    /** Gives back the fall that was hidden by claiming to stand; the server then deals its usual damage. */
    private void landed(Player player, Followed one, Step step) {
        if (one.hiddenFall <= 0.0D || !active.contains(Flags.Kind.GROUND)) {
            return;
        }
        if (step.onGround) {
            if (stops && one.hiddenFall > 1.0D && !player.isInWater() && !plugin.bypass().isBypassed(player)) {
                player.setFallDistance(player.getFallDistance() + (float) one.hiddenFall);
            }
            one.hiddenFall = 0.0D;
        } else if (step.moved && step.y > one.lastY || player.isInWater()) {
            one.hiddenFall = 0.0D;
        }
    }

    private boolean normalSpeed() {
        return Math.abs(plugin.getServer().getServerTickManager().getTickRate() - 20.0F) < 0.01F;
    }

    private List<Flags.Action> readActions(List<String> lines) {
        List<Flags.Action> read = new ArrayList<>(lines.size());
        for (String line : lines) {
            Flags.Action action = Flags.Action.parse(line);
            if (action == null) {
                plugin.getLogger().warning("checks.simulation.flags.commands: cannot read \"" + line
                        + "\", expected \"20: kick %player%\"");
            } else {
                read.add(action);
            }
        }
        return List.copyOf(read);
    }

    private boolean raise(Player player, Flags.Kind kind, String detail) {
        PlayerData data = plugin.data().get(player);
        if (data == null || !plugin.config().checksEnabled() || !plugin.config().analysisEnabled()
                || plugin.bypass().isBypassed(player)) {
            return false;
        }
        Flags.Raised raised = flags.add(player.getUniqueId(), kind, actions.get(kind), System.currentTimeMillis());
        plugin.alerts().raise(data, checks.get(kind),
                CheckResult.fail(detail + " [VL " + raised.level() + "/0]"), false);
        for (Flags.Action action : raised.reached()) {
            run(player, kind, action, raised.level());
        }
        return true;
    }

    private void run(Player player, Flags.Kind kind, Flags.Action action, int level) {
        // The name becomes part of a console command.
        if (!player.getName().matches("[A-Za-z0-9_.*-]{1,32}")) {
            plugin.getLogger().warning("Not running a command for a player with an unusual name");
            return;
        }
        String command = action.fill(player.getName(),
                plugin.lang().textOr("check.name." + kind.id, kind.id), level);
        plugin.getLogger().info("VL " + level + " of " + kind.id + " for " + player.getName() + ": " + command);
        plugin.platform().onGlobal(() -> plugin.getServer()
                .dispatchCommand(plugin.getServer().getConsoleSender(), command));
    }

    // ── Where the simulation has nothing to say ──────────────────────────────

    private boolean unsuitable(Player player, Followed one) {
        if (exemption(player, one) != null) {
            return true;
        }
        long respawned = one.link.respawnedNanos();
        if (respawned != one.respawned) {
            one.respawned = respawned;
            return true;
        }
        return false;
    }

    /** What the check says about this player, for /oai diag. */
    private String status(Player player) {
        boolean ru = "ru".equalsIgnoreCase(plugin.config().language());
        if (active.isEmpty() || !plugin.config().checksEnabled() || !plugin.config().analysisEnabled()) {
            return ru ? "<red>проверки выключены" : "<red>checks are off";
        }
        if (plugin.bypass().isBypassed(player)) {
            return ru ? "<red>не проверяется: право oculusai.bypass (его даёт и *) или /oai bypass"
                    : "<red>not checked: permission oculusai.bypass (* grants it too) or /oai bypass";
        }
        Integer version = unsupported.get(player.getUniqueId());
        if (version != null) {
            return (ru ? "<red>не проверяется: неизвестная версия клиента, протокол "
                    : "<red>not checked: unknown client version, protocol ") + version;
        }
        Followed one = followed.get(player.getUniqueId());
        if (one == null) {
            return ru ? "<red>не проверяется: ошибка, смотри консоль" : "<red>not checked: see the console";
        }
        String why = exemption(player, one);
        if (why != null) {
            return (ru ? "<yellow>сейчас не проверяется: " : "<yellow>not checked right now: ") + why;
        }
        StringBuilder text = new StringBuilder(ru ? "<green>проверяется" : "<green>checked");
        for (Flags.Kind kind : Flags.Kind.values()) {
            int level = flags.level(player.getUniqueId(), kind, System.currentTimeMillis());
            if (level > 0) {
                text.append(" <dark_gray>| <gray>").append(plugin.lang().textOr("check.name." + kind.id, kind.id))
                        .append(" <white>VL").append(level);
            }
        }
        return text.toString();
    }

    /** Why this player's movement is left alone at the moment, or null. */
    private String exemption(Player player, Followed one) {
        boolean ru = "ru".equalsIgnoreCase(plugin.config().language());
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) {
            return ru ? "режим " + player.getGameMode() : "game mode " + player.getGameMode();
        }
        if (player.isFlying() || player.getAllowFlight()) {
            return ru ? "разрешён полёт (/fly)" : "flight is allowed (/fly)";
        }
        if (!one.link.ticking()) {
            return ru ? "клиент не сообщает о своих тиках" : "the client does not report its ticks";
        }
        if (player.isDead() || player.isInsideVehicle() || player.isSleeping() || player.isRiptiding()
                || !player.hasGravity()) {
            return ru ? "смерть, транспорт, сон, тягун или нет гравитации"
                    : "dead, riding, sleeping, riptiding or without gravity";
        }
        for (Attribute attribute : others) {
            AttributeInstance value = player.getAttribute(attribute);
            if (value != null && value.getValue() != value.getDefaultValue()) {
                return ru ? "изменён атрибут " + attribute.getKey().getKey()
                        : "changed attribute " + attribute.getKey().getKey();
            }
        }
        return atBorder(player) ? ru ? "край мира" : "the world border" : null;
    }

    private static boolean atBorder(Player player) {
        var border = player.getWorldBorder() != null ? player.getWorldBorder() : player.getWorld().getWorldBorder();
        Location at = player.getLocation();
        double edge = border.getSize() / 2.0D - 4.0D;
        return Math.abs(at.getX() - border.getCenter().getX()) > edge
                || Math.abs(at.getZ() - border.getCenter().getZ()) > edge;
    }

    /** Under water, slime alternates between two drags by a bounce too small to be reported. */
    private static boolean onSlime(Player player) {
        return player.getLocation().subtract(0.0D, 0.3D, 0.0D).getBlock().getType() == Material.SLIME_BLOCK;
    }

    /** Whether the client may have seen different blocks, or something solid that is not a block. */
    private boolean excused(Player player, Followed one, WorldTerrain terrain, long now, double offset) {
        if (terrain.missing()) {
            return true;
        }
        // Even a piston or a boat moves nobody further than this in one tick.
        if (offset > PISTON_PUSH + one.tracker.speed()) {
            return false;
        }
        if (terrain.unsteady()) {
            return true;
        }
        long grace = CHANGE_GRACE + one.link.roundTripNanos();
        for (long key : terrain.read().keySet()) {
            Long at = one.changed.get(key);
            if (one.pretend.contains(key) && offset <= UNKNOWN_BLOCK + one.tracker.speed()) {
                return true;
            }
            if (at != null && now - at < grace && offset <= UNKNOWN_BLOCK + one.tracker.speed()) {
                // Once in a while a block is to blame, time and again it is not.
                return !suspect(player, one, Flags.Kind.SIMULATION, limit, offset < threshold ? 0.0D : offset < 0.1D ? 0.1D : 0.1D + offset,
                        String.format(Locale.ROOT, "keeps moving wrong around changed blocks, offset %.5f", offset));
            }
        }
        Location where = player.getLocation();
        for (Piston piston : pistons) {
            if (now - piston.atNanos() < PISTON_GRACE + one.link.roundTripNanos()
                    && piston.world().equals(one.world) && Math.abs(piston.x() - where.getX()) < 16.0D
                    && Math.abs(piston.y() - where.getY()) < 16.0D && Math.abs(piston.z() - where.getZ()) < 16.0D) {
                return true;
            }
        }
        for (Entity near : player.getNearbyEntities(2.0D, 2.0D, 2.0D)) {
            if (near instanceof Boat || near instanceof Minecart || near instanceof Shulker
                    || near.getType().name().equals("HAPPY_GHAST")) {
                one.rode = now;
                return true;
            }
        }
        // A boat that broke or left is still there for the client for a moment.
        return now - one.rode < 1_000_000_000L + one.link.roundTripNanos();
    }

    /** Entities standing in each other push apart by at most 0.05 a tick each; the client saw them a while ago. */
    private static double crowd(Player player, Followed one, Step step) {
        // A fast player may have passed others between two server ticks.
        int most = step.moved ? close(player, player.getWorld().getNearbyEntities(
                new Location(player.getWorld(), step.x, step.y + 0.9D, step.z), 1.8D, 2.4D, 1.8D)) : 0;
        for (int i = 0; i < Math.min(127, one.link.lagTicks() + 10); i++) {
            most = Math.max(most, one.close[one.age - i & 127]);
        }
        return Math.min(0.4D, most * 0.08D);
    }

    private static boolean others(Player player) {
        Location at = player.getLocation();
        for (Player other : player.getWorld().getPlayers()) {
            if (other != player && other.getLocation().distanceSquared(at) < 64.0D) {
                return true;
            }
        }
        return false;
    }

    private static int close(Player player) {
        return close(player, player.getNearbyEntities(1.5D, 1.0D, 1.5D));
    }

    private static int close(Player player, Collection<Entity> around) {
        int count = 0;
        for (Entity near : around) {
            if (near == player) {
                continue;
            }
            if (near instanceof LivingEntity && !(near instanceof ArmorStand) || near instanceof Vehicle) {
                count++;
            }
        }
        return Math.min(100, count);
    }

    /** Remembers which blocks the client may see differently from the world. */
    private void absorbChanges(Player player, Followed one, long now) {
        World world = player.getWorld();
        Link.Change change;
        while ((change = one.link.changes().poll()) != null) {
            if (change.digStart() && world.isChunkLoaded(change.x() >> 4, change.z() >> 4)) {
                var block = world.getBlockAt(change.x(), change.y(), change.z());
                if (!block.getType().isAir() && block.getBreakSpeed(player) < 1.0F) {
                    // Still standing for the client too: it only began to break it.
                    continue;
                }
            }
            long place = WorldTerrain.key(change.x(), change.y(), change.z());
            if (change.state() == null) {
                // The server repeats every clicked block and its neighbours, changed or not.
                for (int[] by : AROUND) {
                    one.clicked.put(WorldTerrain.key(change.x() + by[0], change.y() + by[1], change.z() + by[2]),
                            change.atNanos());
                }
            } else {
                Long own = one.clicked.get(place);
                if (own == null || change.atNanos() - own > 500_000_000L) {
                    one.foreign.put(place, change.atNanos());
                }
            }
            for (int dy = change.state() == null ? -1 : 0; dy <= (change.state() == null ? 1 : 0); dy++) {
                one.changed.put(WorldTerrain.key(change.x(), change.y() + dy, change.z()), change.atNanos());
            }
            if (change.state() == null) {
                for (int[] side : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    one.changed.put(WorldTerrain.key(change.x() + side[0], change.y(), change.z() + side[1]),
                            change.atNanos());
                }
            } else {
                one.toConfirm.addLast(change);
            }
        }
        // A block sent to this player alone never shows up in the world.
        for (int i = 0; i < 256 && !one.toConfirm.isEmpty()
                && now - one.toConfirm.peekFirst().atNanos() > 200_000_000L; i++) {
            Link.Change sent = one.toConfirm.pollFirst();
            long key = WorldTerrain.key(sent.x(), sent.y(), sent.z());
            if (world.isChunkLoaded(sent.x() >> 4, sent.z() >> 4)
                    && !same(sent.state(), world.getBlockData(sent.x(), sent.y(), sent.z()))) {
                if (one.pretend.size() < 20_000) {
                    one.pretend.add(key);
                }
            } else {
                one.pretend.remove(key);
            }
        }
        if (one.age % 40 == 0) {
            long grace = CHANGE_GRACE + one.link.roundTripNanos();
            one.changed.values().removeIf(at -> now - at > grace);
            one.foreign.values().removeIf(at -> now - at > grace);
            one.clicked.values().removeIf(at -> now - at > grace);
        }
    }

    private boolean same(Object state, BlockData real) {
        try {
            if (toBukkit == null) {
                toBukkit = state.getClass().getMethod("createCraftBlockData");
            }
            return real.equals(toBukkit.invoke(state));
        } catch (ReflectiveOperationException unknown) {
            return true;
        }
    }

    // ── What shapes the player's movement ────────────────────────────────────

    private static Traits traits(Player player) {
        ItemStack boots = player.getInventory().getBoots();
        return new Traits(speed(player), value(player, Attribute.JUMP_STRENGTH, 0.42F),
                value(player, Attribute.GRAVITY, 0.08D), value(player, Attribute.STEP_HEIGHT, 0.6D),
                value(player, Attribute.SNEAKING_SPEED, 0.3D), value(player, Attribute.WATER_MOVEMENT_EFFICIENCY, 0.0D),
                value(player, Attribute.MOVEMENT_EFFICIENCY, 0.0D), value(player, Attribute.SCALE, 1.0D),
                level(player, PotionEffectType.JUMP_BOOST), level(player, PotionEffectType.LEVITATION),
                player.hasPotionEffect(PotionEffectType.SLOW_FALLING),
                player.hasPotionEffect(PotionEffectType.DOLPHINS_GRACE),
                player.hasPotionEffect(PotionEffectType.WEAVING),
                boots != null && boots.getType() == Material.LEATHER_BOOTS);
    }

    private static double value(Player player, Attribute attribute, double fallback) {
        AttributeInstance instance = player.getAttribute(attribute);
        return instance == null ? fallback : instance.getValue();
    }

    /** Walking speed without the sprint bonus, which the client adds by itself. */
    private static double speed(Player player) {
        AttributeInstance instance = player.getAttribute(Attribute.MOVEMENT_SPEED);
        if (instance == null) {
            return 0.1F;
        }
        double base = instance.getBaseValue();
        double share = 0.0D;
        double total = 1.0D;
        for (AttributeModifier modifier : instance.getModifiers()) {
            if (modifier.getKey().getKey().equals("sprinting")) {
                continue;
            }
            switch (modifier.getOperation()) {
                case ADD_NUMBER -> base += modifier.getAmount();
                case ADD_SCALAR -> share += modifier.getAmount();
                case MULTIPLY_SCALAR_1 -> total *= 1.0D + modifier.getAmount();
            }
        }
        return Math.max(0.0D, Math.min(1024.0D, (base + base * share) * total));
    }

    private static int level(Player player, PotionEffectType type) {
        PotionEffect effect = player.getPotionEffect(type);
        return effect == null ? 0 : effect.getAmplifier() + 1;
    }

    /** Spears slow by their own amount and are left out. */
    private static boolean slowedByItem(Player player) {
        return player.isHandRaised() && !player.getActiveItem().getType().name().endsWith("_SPEAR");
    }
}
