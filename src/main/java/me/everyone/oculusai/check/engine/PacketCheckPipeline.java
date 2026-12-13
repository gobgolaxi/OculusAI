package me.everyone.oculusai.check.engine;

import com.comphenix.protocol.PacketType;
import com.comphenix.protocol.ProtocolLibrary;
import com.comphenix.protocol.ProtocolManager;
import com.comphenix.protocol.events.ListenerPriority;
import com.comphenix.protocol.events.PacketAdapter;
import com.comphenix.protocol.events.PacketContainer;
import com.comphenix.protocol.events.PacketEvent;
import com.comphenix.protocol.events.PacketListener;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.CheckResult;
import me.everyone.oculusai.check.impl.badpackets.BadPacketsA;
import me.everyone.oculusai.check.impl.badpackets.BadPacketsB;
import me.everyone.oculusai.check.impl.badpackets.BadPacketsC;
import me.everyone.oculusai.check.impl.badpackets.BadPacketsD;
import me.everyone.oculusai.check.impl.badpackets.BadPacketsE;
import me.everyone.oculusai.check.impl.badpackets.BadPacketsF;
import me.everyone.oculusai.check.impl.combat.CombatAngleA;
import me.everyone.oculusai.check.impl.combat.CombatCriticalsA;
import me.everyone.oculusai.check.impl.combat.CombatReachA;
import me.everyone.oculusai.check.impl.combat.CombatHitboxA;
import me.everyone.oculusai.check.impl.combat.CombatWallA;
import me.everyone.oculusai.check.impl.packetorder.PacketLagA;
import me.everyone.oculusai.check.impl.packetorder.PacketOrderA;
import me.everyone.oculusai.check.impl.packetorder.PacketOrderB;
import me.everyone.oculusai.check.impl.packetorder.PacketOrderC;
import me.everyone.oculusai.check.impl.player.AutoTotemA;
import me.everyone.oculusai.check.impl.player.InventoryMoveA;
import me.everyone.oculusai.check.impl.player.InventorySwapA;
import me.everyone.oculusai.check.impl.player.ItemDelayA;
import me.everyone.oculusai.check.impl.simulation.SimulationA;
import me.everyone.oculusai.util.core.Service;
import me.everyone.oculusai.util.core.TickLoop;
import me.everyone.oculusai.packet.UseActions;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Vehicle;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerVelocityEvent;
import org.bukkit.event.vehicle.VehicleMoveEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;
import org.bukkit.util.BoundingBox;

public final class PacketCheckPipeline implements Service, Listener {

    private static final long VL_DECAY_IDLE_MS = 60_000L;

    private final OculusAI plugin;
    private PacketListener elytraPacketListener;
    private final java.util.concurrent.ConcurrentMap<UUID, Long> lastGlideStop =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentMap<UUID, FlightPackets> flightPackets =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static final class FlightPackets {
        private final java.util.Map<String, Integer> counts = new java.util.TreeMap<>();

        synchronized void add(String packet) {
            counts.merge(packet, 1, Integer::sum);
        }

        synchronized String drain() {
            if (counts.isEmpty()) return "";
            String summary = counts.entrySet().stream()
                    .map(entry -> entry.getKey() + "×" + entry.getValue())
                    .collect(java.util.stream.Collectors.joining(", "));
            counts.clear();
            return summary;
        }
    }

    private final ProtocolManager protocolManager = ProtocolLibrary.getProtocolManager();
    private final ViolationTracker violations = new ViolationTracker();
    private final SimulationEngine simulation = new SimulationEngine();
    private final VehicleSimulator vehicles = new VehicleSimulator();
    private final SetbackController setbacks;
    private final List<PacketCheck> checks = new CopyOnWriteArrayList<>();
    private final AtomicLong tickCounter = new AtomicLong(0L);

    private PacketListener packetListener;
    private TickLoop.Handle tickTask;
    private BadPacketsE badPacketsE;
    private BadPacketsF badPacketsF;
    private CombatWallA combatWallA;
    private CombatReachA combatReachA;
    private CombatHitboxA combatHitboxA;
    private InventoryMoveA inventoryMoveA;
    private InventorySwapA inventorySwapA;
    private ItemDelayA itemDelayA;
    private AutoTotemA autoTotemA;
    private SimulationA simulationCheck;

    // Pre-split plain arrays for zero-allocation hot-path packet dispatch
    private volatile PacketCheck[] allChecksArr = new PacketCheck[0];
    private volatile PacketCheck[] orderChecksArr = new PacketCheck[0];
    private volatile PacketCheck[] nonOrderChecksArr = new PacketCheck[0];
    private volatile PacketCheck[] badPacketChecksArr = new PacketCheck[0];

    public PacketCheckPipeline(OculusAI plugin) {
        this.plugin = plugin;
        this.setbacks = new SetbackController(plugin);
    }

    @Override
    public void enable() {
        registerDefaultChecks();
        plugin.getServer().getPluginManager().registerEvents(this, plugin);

        tickTask = plugin.ticks().every(1L, () -> {
            long tick = tickCounter.incrementAndGet();
            if (plugin.config().analysisEnabled() && plugin.config().checksEnabled()) {
                sampleEnvironments();
            }
            tickActiveLocks();
            if (tick % 20L == 0L) flushFlightPackets();
            if (tick % 200L == 0L) {
                violations.decayIdle(VL_DECAY_IDLE_MS);
            }
        });

        List<PacketType> types = new ArrayList<>();
        addIfSupported(types, PacketType.Play.Client.POSITION);
        addIfSupported(types, PacketType.Play.Client.POSITION_LOOK);
        addIfSupported(types, PacketType.Play.Client.LOOK);
        addIfSupported(types, PacketType.Play.Client.GROUND);
        addIfSupported(types, PacketType.Play.Client.FLYING);
        addIfSupported(types, PacketType.Play.Client.ARM_ANIMATION);
        addIfSupported(types, PacketType.Play.Client.HELD_ITEM_SLOT);
        addIfSupported(types, PacketType.Play.Client.ENTITY_ACTION);
        addIfSupported(types, PacketType.Play.Client.TELEPORT_ACCEPT);
        addIfSupported(types, PacketType.Play.Client.USE_ITEM);
        addIfSupported(types, PacketType.Play.Client.BLOCK_PLACE);
        addIfSupported(types, PacketType.Play.Client.KEEP_ALIVE);
        addIfSupported(types, PacketType.Play.Server.ENTITY_VELOCITY);
        for (PacketType useType : UseActions.types()) {
            addIfSupported(types, useType);
        }

        packetListener = new PacketAdapter(plugin, ListenerPriority.HIGH, types.toArray(PacketType[]::new)) {
            @Override
            public void onPacketReceiving(PacketEvent event) {
                try {
                    handlePacket(event);
                } catch (Throwable failure) {
                    plugin.getLogger().log(Level.WARNING,
                            "PacketCheckPipeline error on " + event.getPacketType(), failure);
                }
            }

            @Override
            public void onPacketSending(PacketEvent event) {
                try {
                    if (event.isCancelled() || event.getPacketType() != PacketType.Play.Server.ENTITY_VELOCITY) {
                        return;
                    }
                    Player player = event.getPlayer();
                    if (player == null) {
                        return;
                    }
                    Integer entityId = event.getPacket().getIntegers().readSafely(0);
                    if (entityId == null || entityId != player.getEntityId()) {
                        return;
                    }
                    PlayerData data = PacketCheckPipeline.this.plugin.data().get(player);
                    if (data == null) {
                        return;
                    }
                    CheckState state = data.checkState();
                    long now = System.currentTimeMillis();
                    if (state.isSetbackLocked(now) || state.isSelfVelocityWindow(now)) {
                        return;
                    }
                    // Any server/plugin outbound ENTITY_VELOCITY (dash, grapple, freeze, launchpad) exempts simulation
                    state.markPluginMotion(18);
                } catch (Throwable ignored) {
                }
            }
        };
        protocolManager.addPacketListener(packetListener);
        startFlightPacketMonitor();
    }

    private void startFlightPacketMonitor() {
        List<PacketType> types = new ArrayList<>();
        for (PacketType type : PacketType.values()) {
            if (type.getProtocol() == PacketType.Protocol.PLAY && type.isClient()) {
                addIfSupported(types, type);
            }
        }
        addIfSupported(types, PacketType.Play.Server.POSITION);
        elytraPacketListener = new PacketAdapter(plugin, ListenerPriority.MONITOR, types.toArray(PacketType[]::new)) {
            @Override
            public void onPacketReceiving(PacketEvent event) {
                if (!PacketCheckPipeline.this.plugin.alerts().hasElytraDebugViewers()) return;
                Player player = event.getPlayer();
                if (player == null || !PacketCheckPipeline.this.plugin.alerts().tracesElytra(player.getUniqueId())) return;
                PlayerData data = PacketCheckPipeline.this.plugin.data().get(player);
                if (data == null || !traceFlightContext(player, data.checkState())) return;
                String name = event.getPacketType().name();
                flightPackets.computeIfAbsent(player.getUniqueId(), id -> new FlightPackets())
                        .add(event.isCancelled() ? name + "[cancelled]" : name);
            }
            @Override
            public void onPacketSending(PacketEvent event) {
                Player player = event.getPlayer();
                if (player == null || !PacketCheckPipeline.this.plugin.alerts().tracesElytra(player.getUniqueId())) return;
                PlayerData data = PacketCheckPipeline.this.plugin.data().get(player);
                if (data == null || !traceFlightContext(player, data.checkState())) return;
                PacketCheckPipeline.this.plugin.alerts().elytraTrace(player,
                        "S→C: POSITION " + (event.isCancelled() ? "blocked" : "outgoing")
                                + " ┃ t=" + System.currentTimeMillis());
            }
        };
        protocolManager.addPacketListener(elytraPacketListener);
    }

    private static boolean flightContext(Player player, CheckState state) {
        return state.isElytraTransition(System.nanoTime()) || player.isGliding();
    }

    private boolean traceFlightContext(Player player, CheckState state) {
        Long stop = lastGlideStop.get(player.getUniqueId());
        return flightContext(player, state)
                || (stop != null && System.nanoTime() - stop < 3_000_000_000L);
    }

    private void flushFlightPackets() {
        long now = System.nanoTime();
        lastGlideStop.values().removeIf(stop -> now - stop >= 3_000_000_000L);
        if (!plugin.alerts().hasElytraDebugViewers()) {
            flightPackets.clear();
            return;
        }
        flightPackets.forEach((id, packets) -> {
            String summary = packets.drain();
            Player player = plugin.getServer().getPlayer(id);
            if (player != null && !summary.isEmpty()) plugin.alerts().elytraTrace(player, "C→S: " + summary);
        });
    }

    @Override
    public void disable() {
        lastGlideStop.clear();
        if (elytraPacketListener != null) {
            protocolManager.removePacketListener(elytraPacketListener);
            elytraPacketListener = null;
        }
        flightPackets.clear();
        if (packetListener != null) {
            protocolManager.removePacketListener(packetListener);
            packetListener = null;
        }
        if (tickTask != null) {
            tickTask.cancel();
            tickTask = null;
        }
        HandlerList.unregisterAll(this);
        checks.clear();
        violations.clear();
        vehicles.clear();
    }

    @Override
    public void reload() {
        violations.clear();
        registerDefaultChecks();
    }

    private void registerDefaultChecks() {
        checks.clear();
        // BadPackets
        checks.add(new BadPacketsA(plugin));
        checks.add(new BadPacketsB(plugin));
        checks.add(new BadPacketsC(plugin));
        checks.add(new BadPacketsD(plugin));
        badPacketsE = new BadPacketsE(plugin);
        checks.add(badPacketsE);
        badPacketsF = new BadPacketsF(plugin);
        checks.add(badPacketsF);
        // PacketOrder
        checks.add(new PacketOrderA(plugin));
        checks.add(new PacketOrderB(plugin));
        checks.add(new PacketOrderC(plugin));
        checks.add(new PacketLagA(plugin));
        // Combat
        checks.add(new CombatAngleA(plugin));
        checks.add(new CombatCriticalsA(plugin));
        combatReachA = new CombatReachA(plugin);
        checks.add(combatReachA);
        combatHitboxA = new CombatHitboxA(plugin);
        checks.add(combatHitboxA);
        combatWallA = new CombatWallA(plugin);
        checks.add(combatWallA);
        // Player
        inventoryMoveA = new InventoryMoveA(plugin);
        checks.add(inventoryMoveA);
        inventorySwapA = new InventorySwapA(plugin);
        checks.add(inventorySwapA);
        itemDelayA = new ItemDelayA(plugin);
        checks.add(itemDelayA);
        autoTotemA = new AutoTotemA(plugin);
        checks.add(autoTotemA);
        // Simulation (single unified strict movement/gravity simulation check)
        simulationCheck = new SimulationA(plugin, simulation);
        checks.add(simulationCheck);

        // Build pre-split arrays for zero-allocation hot-path dispatch
        List<PacketCheck> orderList = new ArrayList<>();
        List<PacketCheck> nonOrderList = new ArrayList<>();
        List<PacketCheck> badList = new ArrayList<>();
        for (PacketCheck c : checks) {
            if (c.category() == CheckCategory.PACKET_ORDER) {
                orderList.add(c);
            } else {
                nonOrderList.add(c);
            }
            if (c.category() == CheckCategory.BAD_PACKETS) {
                badList.add(c);
            }
        }
        allChecksArr = checks.toArray(PacketCheck[]::new);
        orderChecksArr = orderList.toArray(PacketCheck[]::new);
        nonOrderChecksArr = nonOrderList.toArray(PacketCheck[]::new);
        badPacketChecksArr = badList.toArray(PacketCheck[]::new);
    }

    private void sampleEnvironments() {
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            PlayerData data = plugin.data().get(player);
            if (data == null || plugin.bypass().isBypassed(player)) {
                continue;
            }
            if (plugin.platform().folia()) {
                plugin.platform().onEntity(player, () -> {
                    if (player.isOnline()) {
                        sampleEnvironment(player, data.checkState(), true);
                        data.checkState().tickUsingItem(safeHandRaised(player));
                    }
                });
            } else {
                sampleEnvironment(player, data.checkState(), true);
                data.checkState().tickUsingItem(safeHandRaised(player));
            }
        }
    }

    private void sampleEnvironment(Player player, CheckState state, boolean advanceTick) {
        Location position = state.movementPosition(player.getWorld());
        if (position == null) return;
        long tick = tickCounter.get();
        EnvironmentSnapshot cached = state.environmentAt(position, tick);
        if (cached != null) {
            if (advanceTick) state.updateEnvironment(cached);
            return;
        }
        // Folia may only inspect chunks owned by this thread. Never load a chunk
        // merely because an untrusted movement packet named its coordinates.
        for (int bx = (int) Math.floor(position.getX() - .55D) >> 4; bx <= (int) Math.floor(position.getX() + .55D) >> 4; bx++)
            for (int bz = (int) Math.floor(position.getZ() - .55D) >> 4; bz <= (int) Math.floor(position.getZ() + .55D) >> 4; bz++) {
            if (!position.getWorld().isChunkLoaded(bx, bz)
                    || !plugin.platform().owns(position.getWorld(), bx, bz)) return;
        }
        EnvironmentSnapshot snapshot = WorldProbe.sample(player, position);
        if (advanceTick) state.updateEnvironment(snapshot);
        state.recordEnvironmentProbe(snapshot, position, System.nanoTime(), tick);
    }

    private void tickActiveLocks() {
        long now = System.currentTimeMillis();
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            PlayerData data = plugin.data().get(player);
            if (data == null) {
                continue;
            }
            CheckState state = data.checkState();
            if (state.isSetbackLocked(now)) {
                setbacks.enforceActiveLock(player, state);
            }
        }
    }

    public List<PacketCheck> checks() {
        return Collections.unmodifiableList(checks);
    }

    public List<PacketCheck> byCategory(CheckCategory category) {
        List<PacketCheck> out = new ArrayList<>();
        for (PacketCheck check : checks) {
            if (check.category() == category) {
                out.add(check);
            }
        }
        return List.copyOf(out);
    }

    public ViolationTracker violations() {
        return violations;
    }

    public boolean allowsHitbox(Location eye, BoundingBox target) {
        return !plugin.config().analysisEnabled() || !plugin.config().checksEnabled()
                || combatHitboxA == null || combatHitboxA.allows(eye, target);
    }

    public SimulationEngine simulation() {
        return simulation;
    }

    public void forget(UUID uuid) {
        violations.forget(uuid);
    }

    private static void addIfSupported(List<PacketType> list, PacketType type) {
        if (type != null && type.isSupported() && !list.contains(type)) {
            list.add(type);
        }
    }

    private void handlePacket(PacketEvent event) {
        if (event.isCancelled()) {
            return;
        }
        Player player = event.getPlayer();
        if (player == null) {
            return;
        }
        PlayerData data = plugin.data().get(player);
        if (data == null) {
            return;
        }
        if (!plugin.config().analysisEnabled() || !plugin.config().checksEnabled()
                || plugin.bypass().isBypassed(player)) {
            return;
        }

        CheckState state = data.checkState();
        PacketFrame frame = decode(event.getPacketType(), event.getPacket(), tickCounter.get());
        if (frame == null) {
            return;
        }

        if (frame.kind() == PacketFrame.Kind.ATTACK
                || (frame.kind() == PacketFrame.Kind.ARM_ANIMATION && frame.intValue() == 0)) {
            state.recordProfileCombat(frame);
        }

        if (frame.kind() == PacketFrame.Kind.TELEPORT_ACCEPT) {
            state.consumeTeleportConfirm();
            return;
        }

        if (frame.kind() == PacketFrame.Kind.ENTITY_ACTION) {
            updateEntityAction(event.getPacket(), state);
        }

        if (frame.isMovement()) {
            runCategory(event, player, data, state, frame, true);
            state.updateMovement(frame, player.getLocation());
            if (plugin.platform().owns(player)) sampleEnvironment(player, state, false);
            boolean flaggedSetback = runCategory(event, player, data, state, frame, false);
            long nowMs = System.currentTimeMillis();
            if (state.isSetbackLocked(nowMs)) {
                // Cancel ALL position packets while locked for 0.5s and keep snapping back to anchor
                if (frame.hasPosition()) {
                    event.setCancelled(true);
                    org.bukkit.Location anchor = state.lockAnchor();
                    if (anchor != null) {
                        double driftH = Math.hypot(frame.x() - anchor.getX(), frame.z() - anchor.getZ());
                        if (driftH > 0.06D) {
                            // Player is still trying to move away during the 0.5s lock -> extend lock!
                            state.beginOrExtendLock(state.activeLockMode(), anchor, state.lockFallDy());
                        }
                        state.snapCoordinatesToAnchor();
                    }
                }
                setbacks.enforceActiveLock(player, state);
            } else if (!flaggedSetback && frame.hasPosition()) {
                state.markValidLocation(player.getLocation());
            }
            return;
        }

        for (PacketCheck check : allChecksArr) {
            if (check.enabled()) {
                dispatchOne(event, player, data, state, frame, check);
            }
        }
    }

    private boolean runCategory(
            PacketEvent event,
            Player player,
            PlayerData data,
            CheckState state,
            PacketFrame frame,
            boolean packetOrderOnly
    ) {
        boolean setbackTriggered = false;
        PacketCheck[] target = packetOrderOnly ? orderChecksArr : nonOrderChecksArr;
        for (PacketCheck check : target) {
            if (!check.enabled()) {
                continue;
            }
            if (dispatchOne(event, player, data, state, frame, check)) {
                setbackTriggered = true;
            }
        }
        return setbackTriggered;
    }

    private boolean dispatchOne(
            PacketEvent event,
            Player player,
            PlayerData data,
            CheckState state,
            PacketFrame frame,
            PacketCheck check
    ) {
        FlagContext flag;
        try {
            flag = check.onPacket(player, data, state, frame, violations);
        } catch (Throwable failure) {
            plugin.getLogger().log(Level.WARNING,
                    "Check " + check.id() + " threw an exception", failure);
            return false;
        }
        if (flag == null) {
            return false;
        }

        boolean testMode = flag.experimental() && plugin.config().checkTestMode();
        String detail = flag.detail() + " [VL " + flag.vl() + "/" + flag.maxVl() + "]";
        CheckResult result = flag.cancel() ? CheckResult.cancel(detail) : CheckResult.fail(detail);
        if (plugin.sentinel() != null) {
            plugin.sentinel().recordFlag(data.uuid(), flag.checkId(), flag.category().key(), flag.vl(), flag.buffer());
        }
        plugin.alerts().sendVerbose(data, check, detail);
        plugin.alerts().raise(data, check, result, testMode, !testMode && (flag.cancel() || flag.setback()));

        if (!testMode && (flag.cancel() || flag.setback())
                && plugin.alerts().hasElytraDebugViewers() && flightContext(player, state)) {
            plugin.alerts().elytraTrace(player, "OculusAI / " + check.id()
                    + " ┃ " + event.getPacketType().name()
                    + (flag.setback() ? " setback" : " cancelled"));
        }
        if (!testMode && flag.cancel()) {
            event.setCancelled(true);
        }
        if (!testMode && flag.setback()) {
            if (frame.hasPosition()) {
                event.setCancelled(true);
            }
            setbacks.onFlag(player, state, flag);
            return true;
        }
        return false;
    }

    private PacketFrame decode(PacketType type, PacketContainer packet, long tick) {
        if (type == PacketType.Play.Client.POSITION) {
            double x = packet.getDoubles().read(0);
            double y = packet.getDoubles().read(1);
            double z = packet.getDoubles().read(2);
            boolean onGround = readOnGround(packet);
            return PacketFrame.movement(PacketFrame.Kind.POSITION, x, y, z, 0.0F, 0.0F, onGround, true, false, tick);
        }
        if (type == PacketType.Play.Client.POSITION_LOOK) {
            double x = packet.getDoubles().read(0);
            double y = packet.getDoubles().read(1);
            double z = packet.getDoubles().read(2);
            float yaw = packet.getFloat().read(0);
            float pitch = packet.getFloat().read(1);
            boolean onGround = readOnGround(packet);
            return PacketFrame.movement(PacketFrame.Kind.POSITION_LOOK, x, y, z, yaw, pitch, onGround, true, true, tick);
        }
        if (type == PacketType.Play.Client.LOOK) {
            float yaw = packet.getFloat().read(0);
            float pitch = packet.getFloat().read(1);
            boolean onGround = readOnGround(packet);
            return PacketFrame.movement(PacketFrame.Kind.LOOK, 0.0D, 0.0D, 0.0D, yaw, pitch, onGround, false, true, tick);
        }
        if (type == PacketType.Play.Client.GROUND || type == PacketType.Play.Client.FLYING) {
            boolean onGround = readOnGround(packet);
            return PacketFrame.movement(PacketFrame.Kind.FLYING, 0.0D, 0.0D, 0.0D, 0.0F, 0.0F, onGround, false, false, tick);
        }
        if (type == PacketType.Play.Client.ARM_ANIMATION) {
            var hand = packet.getHands().readSafely(0);
            int offHand = hand == com.comphenix.protocol.wrappers.EnumWrappers.Hand.OFF_HAND ? 1 : 0;
            return PacketFrame.simple(PacketFrame.Kind.ARM_ANIMATION, offHand, tick);
        }
        if (type == PacketType.Play.Client.HELD_ITEM_SLOT) {
            int slot = packet.getIntegers().read(0);
            return PacketFrame.simple(PacketFrame.Kind.HELD_ITEM_SLOT, slot, tick);
        }
        if (type == PacketType.Play.Client.ENTITY_ACTION) {
            return PacketFrame.simple(PacketFrame.Kind.ENTITY_ACTION, 0, tick);
        }
        if (type == PacketType.Play.Client.TELEPORT_ACCEPT) {
            return PacketFrame.simple(PacketFrame.Kind.TELEPORT_ACCEPT, 0, tick);
        }
        if (type == PacketType.Play.Client.USE_ITEM) {
            return PacketFrame.simple(PacketFrame.Kind.USE_ITEM, 0, tick);
        }
        if (type == PacketType.Play.Client.BLOCK_PLACE) {
            return PacketFrame.simple(PacketFrame.Kind.BLOCK_PLACE, 0, tick);
        }
        if (type == PacketType.Play.Client.KEEP_ALIVE) {
            return PacketFrame.simple(PacketFrame.Kind.KEEP_ALIVE, 0, tick);
        }
        if (isUseActionType(type)) {
            int entityId = packet.getIntegers().read(0);
            String action = UseActions.of(packet);
            PacketFrame.Kind kind = "ATTACK".equals(action)
                    ? PacketFrame.Kind.ATTACK
                    : PacketFrame.Kind.INTERACT;
            return PacketFrame.simple(kind, entityId, tick);
        }
        return null;
    }

    private static boolean isUseActionType(PacketType type) {
        for (PacketType candidate : UseActions.types()) {
            if (candidate == type) {
                return true;
            }
        }
        return false;
    }

    private static boolean readOnGround(PacketContainer packet) {
        if (packet.getBooleans().size() > 0) {
            return Boolean.TRUE.equals(packet.getBooleans().read(0));
        }
        return false;
    }

    private static void updateEntityAction(PacketContainer packet, CheckState state) {
        if (packet.getPlayerActions().size() == 0) {
            return;
        }
        String actionName = String.valueOf(packet.getPlayerActions().read(0));
        switch (actionName) {
            case "START_SPRINTING" -> state.sprinting(true);
            case "STOP_SPRINTING" -> state.sprinting(false);
            case "PRESS_SHIFT_KEY", "START_SNEAKING" -> state.sneaking(true);
            case "RELEASE_SHIFT_KEY", "STOP_SNEAKING" -> state.sneaking(false);
            default -> {
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (player == null || !plugin.config().analysisEnabled() || !plugin.config().checksEnabled()
                || plugin.bypass().isBypassed(player)) {
            return;
        }
        PlayerData data = plugin.data().get(player);
        if (data == null) {
            return;
        }
        CheckState state = data.checkState();
        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null || from.getWorld() == null || !from.getWorld().equals(to.getWorld())) {
            return;
        }

        if (state.isElytraTransition(System.nanoTime())) {
            state.clearLock();
            return;
        }

        long now = System.currentTimeMillis();
        if (state.isSetbackLocked(now)) {
            Location anchor = state.lockAnchor();
            if (anchor == null || anchor.getWorld() == null) {
                anchor = from;
            }
            if (state.activeLockMode() == FlagContext.SetbackMode.HORIZONTAL) {
                double driftH = Math.hypot(to.getX() - anchor.getX(), to.getZ() - anchor.getZ());
                if (driftH > 0.06D) {
                    state.beginOrExtendLock(FlagContext.SetbackMode.HORIZONTAL, anchor, 0.0D);
                }
                Location locked = anchor.clone();
                locked.setYaw(to.getYaw());
                locked.setPitch(to.getPitch());
                event.setTo(locked);
                state.markSelfVelocity();
                player.setVelocity(new Vector(0.0D, Math.min(player.getVelocity().getY(), 0.0D), 0.0D));
                return;
            }
            if (state.activeLockMode() == FlagContext.SetbackMode.AIR_GRAVITY) {
                World world = anchor.getWorld();
                double nextFall = Math.max(-3.5D, (state.lockFallDy() - PhysicsConstants.GRAVITY) * PhysicsConstants.VERTICAL_DRAG);
                double nextY = anchor.getY() + nextFall;
                Block feet = world.getBlockAt((int) Math.floor(anchor.getX()), (int) Math.floor(nextY), (int) Math.floor(anchor.getZ()));
                Location target;
                state.markSelfVelocity();
                if (feet.getType().isSolid()) {
                    target = new Location(world, anchor.getX(), Math.floor(nextY) + 1.0D, anchor.getZ(), to.getYaw(), to.getPitch());
                    state.updateLockAnchor(target, 0.0D);
                    state.clearLock();
                    player.setVelocity(new Vector(0.0D, 0.0D, 0.0D));
                } else {
                    target = new Location(world, anchor.getX(), nextY, anchor.getZ(), to.getYaw(), to.getPitch());
                    state.updateLockAnchor(target, nextFall);
                    player.setVelocity(new Vector(0.0D, nextFall, 0.0D));
                }
                event.setTo(target);
                return;
            }
        }

        // Synchronous hard-stop for blatant Speed bursts (> 0.68 blocks/tick) before Paper can advance the player
        if (!state.isExemptMovement()
                && player.hasGravity()
                && player.getGameMode() != GameMode.CREATIVE
                && player.getGameMode() != GameMode.SPECTATOR
                && !player.isFlying() && !player.getAllowFlight()
                && !player.isGliding() && !player.isInsideVehicle() && !player.isRiptiding()) {
            double hDist = Math.hypot(to.getX() - from.getX(), to.getZ() - from.getZ());
            double hardCap = (state.environment().onIce() || state.iceTicks() > 0) ? 1.15D : 0.68D;
            if (hDist > hardCap) {
                if (plugin.alerts().tracesElytra(player.getUniqueId())) {
                    plugin.alerts().elytraTrace(player, "OculusAI / Simulation ┃ hard cap setback");
                }
                state.beginOrExtendLock(FlagContext.SetbackMode.HORIZONTAL, from, 0.0D);
                Location locked = from.clone();
                locked.setYaw(to.getYaw());
                locked.setPitch(to.getPitch());
                event.setTo(locked);
                state.markSelfVelocity();
                player.setVelocity(new Vector(0.0D, Math.min(player.getVelocity().getY(), 0.0D), 0.0D));
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerMoveMonitor(PlayerMoveEvent event) {
        if (!event.isCancelled()) {
            return;
        }
        Player player = event.getPlayer();
        if (player == null) {
            return;
        }
        PlayerData data = plugin.data().get(player);
        if (data == null) {
            return;
        }
        CheckState state = data.checkState();
        if (!state.isSetbackLocked(System.currentTimeMillis())) {
            // Another plugin cancelled movement (e.g. freeze/auth/region plugin) -> exempt simulation
            state.markPluginMotion(12);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onGlideToggle(org.bukkit.event.entity.EntityToggleGlideEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        PlayerData data = plugin.data().get(player);
        if (plugin.alerts().tracesElytra(player.getUniqueId())) {
            if (!event.isGliding() && !event.isCancelled()) {
                lastGlideStop.put(player.getUniqueId(), System.nanoTime());
            }
            ItemStack chest = player.getInventory().getChestplate();
            String chestType = chest == null ? "AIR" : chest.getType().name();
            String caller = directEventCaller();
            boolean transition = data != null && data.checkState().isElytraTransition(System.nanoTime());
            plugin.alerts().elytraTrace(player, "EntityToggleGlideEvent ┃ "
                    + (event.isGliding() ? "start" : "stop")
                    + (event.isCancelled() ? " blocked" : " accepted")
                    + " ┃ chest=" + chestType + " ground=" + player.isOnGround()
                    + (transition ? " transition" : "")
                    + (caller == null ? " ┃ no direct plugin caller" : " ┃ caller=" + caller)
                    + (event.isCancelled() ? " ┃ canceller not exposed" : ""));
        }
        if (data != null && !event.isCancelled()) data.checkState().updateGliding(event.isGliding());
    }

    private static final StackWalker GLIDE_CALL_STACK =
            StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);

    private String directEventCaller() {
        var installed = plugin.getServer().getPluginManager().getPlugins();
        return GLIDE_CALL_STACK.walk(frames -> frames
                .dropWhile(frame -> !frame.getMethodName().equals("callEvent")
                        || !(frame.getClassName().startsWith("org.bukkit.")
                             || frame.getClassName().startsWith("io.papermc.")))
                .skip(1)
                .map(frame -> frame.getDeclaringClass().getClassLoader())
                .flatMap(loader -> java.util.Arrays.stream(installed)
                        .filter(candidate -> candidate.getClass().getClassLoader() == loader))
                .map(org.bukkit.plugin.Plugin::getName)
                .findFirst().orElse(null));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        if (player == null) {
            return;
        }
        PlayerData data = plugin.data().get(player);
        if (data == null) {
            return;
        }
        if (player.isGliding() && event.getItem() != null && event.getItem().getType() == Material.FIREWORK_ROCKET) {
            data.checkState().markFireworkBoost();
        }
        if (event.getAction() == Action.RIGHT_CLICK_AIR || event.getAction() == Action.RIGHT_CLICK_BLOCK) {
            if (event.getItem() != null && event.getItem().getType() != Material.AIR) {
                data.checkState().markUseStart(System.currentTimeMillis());
                if (!event.isCancelled() && plugin.config().analysisEnabled() && plugin.config().checksEnabled()
                        && !plugin.bypass().isBypassed(player)
                        && inventorySwapA != null && inventorySwapA.enabled()) {
                    FlagContext swapFlag = inventorySwapA.checkItemUseMatchesSlot(
                            player, data, data.checkState(), event.getHand(), event.getItem(), violations);
                    if (dispatchEventFlag(data, inventorySwapA, swapFlag)) {
                        event.setCancelled(true);
                        return;
                    }
                }
            }
        }
        if (event.isCancelled() || event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null) {
            return;
        }
        if (!plugin.config().analysisEnabled() || !plugin.config().checksEnabled()
                || plugin.bypass().isBypassed(player)) {
            return;
        }
        if (badPacketsE != null && badPacketsE.enabled()) {
            FlagContext flag = badPacketsE.checkBlockInteract(player, data, event.getClickedBlock(), event.getBlockFace(), violations);
            if (dispatchEventFlag(data, badPacketsE, flag)) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onItemConsume(PlayerItemConsumeEvent event) {
        Player player = event.getPlayer();
        if (player == null || !plugin.config().analysisEnabled() || !plugin.config().checksEnabled()
                || plugin.bypass().isBypassed(player)) {
            return;
        }
        PlayerData data = plugin.data().get(player);
        if (data == null || itemDelayA == null || !itemDelayA.enabled()) {
            return;
        }
        FlagContext flag = itemDelayA.checkConsume(player, data, data.checkState(), event.getItem(), violations);
        if (dispatchEventFlag(data, itemDelayA, flag)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onProjectileLaunch(ProjectileLaunchEvent event) {
        Projectile projectile = event.getEntity();
        if (!(projectile.getShooter() instanceof Player player)) {
            return;
        }
        if (!plugin.config().analysisEnabled() || !plugin.config().checksEnabled()
                || plugin.bypass().isBypassed(player)) {
            return;
        }
        PlayerData data = plugin.data().get(player);
        if (data == null || itemDelayA == null || !itemDelayA.enabled()) {
            return;
        }
        FlagContext flag = itemDelayA.checkProjectileLaunch(player, data, data.checkState(), projectile, violations);
        if (dispatchEventFlag(data, itemDelayA, flag)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBowShoot(EntityShootBowEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        if (!plugin.config().analysisEnabled() || !plugin.config().checksEnabled()
                || plugin.bypass().isBypassed(player)) {
            return;
        }
        PlayerData data = plugin.data().get(player);
        if (data == null || itemDelayA == null || !itemDelayA.enabled()) {
            return;
        }
        FlagContext flag = itemDelayA.checkBowShoot(player, data, data.checkState(), event.getBow(), event.getForce(), violations);
        if (dispatchEventFlag(data, itemDelayA, flag)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player player) {
            PlayerData data = plugin.data().get(player);
            if (data != null) {
                InventoryType type = event.getInventory().getType();
                data.checkState().inventoryOpened(type == InventoryType.CRAFTING || type == InventoryType.CREATIVE
                        || type == InventoryType.PLAYER ? 0L : System.nanoTime());
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClose(InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player player) {
            PlayerData data = plugin.data().get(player);
            if (data != null) data.checkState().inventoryOpened(0L);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        if (!plugin.config().analysisEnabled() || !plugin.config().checksEnabled()
                || plugin.bypass().isBypassed(player)) {
            return;
        }
        PlayerData data = plugin.data().get(player);
        if (data == null) {
            return;
        }
        CheckState state = data.checkState();
        if (inventoryMoveA != null && inventoryMoveA.enabled()) {
            FlagContext flag = inventoryMoveA.checkInventoryClick(player, data, state, violations);
            if (dispatchEventFlag(data, inventoryMoveA, flag)) {
                event.setCancelled(true);
            }
        }
        if (autoTotemA != null && autoTotemA.enabled()) {
            ItemStack item = event.getCurrentItem();
            if (item == null || item.getType() != Material.TOTEM_OF_UNDYING) {
                item = event.getCursor();
            }
            FlagContext flag = autoTotemA.checkTotemEquip(data, state, item, violations);
            dispatchEventFlag(data, autoTotemA, flag);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGlidingEquipmentClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player) || !player.isGliding()) return;
        // The chest slot in the player's crafting view is raw slot 6.
        if (event.getView().getType() != org.bukkit.event.inventory.InventoryType.CRAFTING
                || event.getRawSlot() != 6) return;
        ItemStack before = player.getInventory().getChestplate();
        if (before == null || before.getType() != Material.ELYTRA) return;
        ItemStack previous = before.clone();
        plugin.ticks().after(1L, () -> plugin.platform().onEntity(player, () -> {
            PlayerData data = plugin.data().get(player);
            if (data != null && !previous.equals(player.getInventory().getChestplate())) {
                data.checkState().markElytraEquipmentChange(System.nanoTime());
                if (plugin.alerts().hasElytraDebugViewers()) {
                    plugin.alerts().elytraTrace(player, "InventoryClickEvent ┃ chest item changed");
                }
            }
        }));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onResurrect(EntityResurrectEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        PlayerData data = plugin.data().get(player);
        if (data != null) {
            data.checkState().markTotemPop(System.currentTimeMillis());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSwapHand(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (player == null || !plugin.config().analysisEnabled() || !plugin.config().checksEnabled()
                || plugin.bypass().isBypassed(player)) {
            return;
        }
        PlayerData data = plugin.data().get(player);
        if (data == null || autoTotemA == null || !autoTotemA.enabled()) {
            return;
        }
        FlagContext flag = autoTotemA.checkTotemEquip(data, data.checkState(), event.getOffHandItem(), violations);
        dispatchEventFlag(data, autoTotemA, flag);
    }

    private boolean dispatchEventFlag(PlayerData data, PacketCheck check, FlagContext flag) {
        if (flag == null) {
            return false;
        }
        boolean testMode = flag.experimental() && plugin.config().checkTestMode();
        String detail = flag.detail() + " [VL " + flag.vl() + "/" + flag.maxVl() + "]";
        CheckResult result = flag.cancel() ? CheckResult.cancel(detail) : CheckResult.fail(detail);
        if (plugin.sentinel() != null) {
            plugin.sentinel().recordFlag(data.uuid(), flag.checkId(), flag.category().key(), flag.vl(), flag.buffer());
        }
        plugin.alerts().sendVerbose(data, check, detail);
        plugin.alerts().raise(data, check, result, testMode, !testMode && (flag.cancel() || flag.setback()));
        return !testMode && flag.cancel();
    }

    private static boolean safeHandRaised(Player player) {
        try {
            return player.isHandRaised();
        } catch (Throwable ignored) {
            return false;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void traceFlightTeleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        if (!plugin.alerts().tracesElytra(player.getUniqueId())) return;
        PlayerData data = plugin.data().get(player);
        if (data == null || !traceFlightContext(player, data.checkState())) return;
        Location from = event.getFrom();
        Location to = event.getTo();
        String offset = to == null ? "destination unavailable"
                : !java.util.Objects.equals(from.getWorld(), to.getWorld()) ? "world change"
                : String.format(java.util.Locale.ROOT, "dx=%+.3f dy=%+.3f dz=%+.3f",
                        to.getX() - from.getX(), to.getY() - from.getY(), to.getZ() - from.getZ());
        String caller = directEventCaller();
        plugin.alerts().elytraTrace(player, "PlayerTeleportEvent ┃ cause=" + event.getCause()
                + " " + (event.isCancelled() ? "blocked" : "accepted")
                + " ┃ " + offset
                + (caller == null ? " ┃ no direct plugin caller" : " ┃ caller=" + caller)
                + " ┃ t=" + System.currentTimeMillis());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        plugin.tracker().clearHistory(event.getPlayer().getEntityId());
        // Ignore Paper's internal "moved too quickly" rubberband (cause == UNKNOWN) so cheaters cannot farm teleport exemptions
        if (event.getCause() == PlayerTeleportEvent.TeleportCause.UNKNOWN) {
            return;
        }
        PlayerData data = plugin.data().get(event.getPlayer());
        if (data != null) {
            data.checkState().markTeleport(event.getTo());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK
                && event.getCause() != EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK) {
            return;
        }
        if (!(event.getDamager() instanceof Player attacker)) {
            return;
        }
        if (!plugin.config().analysisEnabled() || !plugin.config().checksEnabled()
                || plugin.bypass().isBypassed(attacker)) {
            return;
        }
        PlayerData data = plugin.data().get(attacker);
        if (data == null) {
            return;
        }
        // Sweep victims were not individually targeted by the attack packet.
        if (event.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK
                && combatReachA != null && combatReachA.enabled()) {
            FlagContext reachFlag = combatReachA.checkReach(attacker, data, event.getEntity(), violations);
            if (dispatchEventFlag(data, combatReachA, reachFlag)) {
                event.setCancelled(true);
                return;
            }
        }
        if (event.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK
                && combatHitboxA != null && combatHitboxA.enabled()) {
            FlagContext hitboxFlag = combatHitboxA.checkHitbox(attacker, data, event.getEntity(), violations);
            if (dispatchEventFlag(data, combatHitboxA, hitboxFlag)) {
                event.setCancelled(true);
                return;
            }
        }
        if (combatWallA == null || !combatWallA.enabled()) {
            return;
        }
        FlagContext flag = combatWallA.checkLineOfSight(attacker, data, event.getEntity(), violations);
        if (dispatchEventFlag(data, combatWallA, flag)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        EntityDamageEvent.DamageCause cause = event.getCause();
        if (cause == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION
                || cause == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION) {
            PlayerData data = plugin.data().get(player);
            if (data != null) {
                data.checkState().markExplosionKnockback();
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent event) {
        Location center = event.getLocation();
        World world = center.getWorld();
        if (world == null) {
            return;
        }
        for (Player player : world.getPlayers()) {
            if (player.getLocation().distanceSquared(center) <= 81.0D) {
                PlayerData data = plugin.data().get(player);
                if (data != null) {
                    data.checkState().markExplosionKnockback();
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onVelocity(PlayerVelocityEvent event) {
        PlayerData data = plugin.data().get(event.getPlayer());
        if (data != null) {
            if (data.checkState().consumeSelfVelocity()) {
                return;
            }
            Vector v = event.getVelocity();
            data.checkState().markVelocity(v.getX(), v.getY(), v.getZ());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        Player player = event.getPlayer();
        if (player == null || !plugin.config().analysisEnabled() || !plugin.config().checksEnabled()
                || plugin.bypass().isBypassed(player)) {
            return;
        }
        PlayerData data = plugin.data().get(player);
        if (data == null) {
            return;
        }
        Block placed = event.getBlockPlaced();
        PacketFrame frame = PacketFrame.movement(
                PacketFrame.Kind.BLOCK_PLACE,
                placed.getX() + 0.5D,
                placed.getY() + 0.5D,
                placed.getZ() + 0.5D,
                player.getLocation().getYaw(),
                player.getLocation().getPitch(),
                false, true, true,
                tickCounter.get()
        );
        CheckState state = data.checkState();
        if (badPacketsF != null && badPacketsF.enabled()) {
            FlagContext flag = badPacketsF.checkBlockPlace(data, placed, event.getBlockAgainst(), violations);
            if (dispatchEventFlag(data, badPacketsF, flag)) {
                event.setCancelled(true);
            }
        }

        for (PacketCheck check : badPacketChecksArr) {
            if (!check.enabled()) {
                continue;
            }
            FlagContext flag = check.onPacket(player, data, state, frame, violations);
            if (dispatchEventFlag(data, check, flag)) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onVehicleMove(VehicleMoveEvent event) {
        if (!plugin.config().analysisEnabled() || !plugin.config().checksEnabled()) {
            return;
        }
        Vehicle vehicle = event.getVehicle();
        Player driver = VehicleSimulator.driverOf(vehicle);
        if (driver == null || plugin.bypass().isBypassed(driver)) {
            return;
        }
        PlayerData data = plugin.data().get(driver);
        if (data == null) {
            return;
        }
        VehicleSimulator.VehicleResult res = vehicles.evaluate(driver, vehicle, event.getFrom(), event.getTo());
        if (!res.flagged()) {
            return;
        }
        PacketCheck simCheck = simulationCheck;
        if (simCheck == null || !simCheck.enabled()) {
            return;
        }
        int vl = violations.incrementVl(driver.getUniqueId(), simCheck.id());
        String detail = res.detail() + " [VL " + vl + "/" + simCheck.defaultMaxVl() + "]";
        plugin.alerts().sendVerbose(data, simCheck, detail);
        plugin.alerts().raise(data, simCheck, CheckResult.fail(detail), false);
        vehicles.applySetback(vehicle, res);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        flightPackets.remove(event.getPlayer().getUniqueId());
        lastGlideStop.remove(event.getPlayer().getUniqueId());
        violations.forget(event.getPlayer().getUniqueId());
        vehicles.forget(event.getPlayer().getUniqueId());
    }
}
