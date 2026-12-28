package me.everyone.oculusai.check.engine;

import me.everyone.oculusai.check.engine.physics.PhysicsConstants;
import me.everyone.oculusai.check.engine.physics.SetbackController;
import me.everyone.oculusai.check.engine.physics.SimulationEngine;
import me.everyone.oculusai.check.engine.physics.VehicleSimulator;
import me.everyone.oculusai.check.engine.world.EnvironmentSnapshot;
import me.everyone.oculusai.check.engine.world.WorldProbe;
import me.everyone.packetapi.PacketAPI;
import me.everyone.packetapi.event.ListenerPriority;
import me.everyone.packetapi.event.PacketEvent;
import me.everyone.packetapi.event.PacketListener;
import me.everyone.packetapi.event.PacketListenerAbstract;
import me.everyone.packetapi.packet.PacketContainer;
import me.everyone.packetapi.protocol.InboundPacketDecoder;
import me.everyone.packetapi.protocol.PacketType;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.CheckResult;
import me.everyone.oculusai.check.impl.combat.CombatHitboxA;
import me.everyone.oculusai.core.Service;
import me.everyone.oculusai.core.threading.TickLoop;
import me.everyone.oculusai.player.PlayerData;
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
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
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
    private final ViolationTracker violations = new ViolationTracker();
    private final SimulationEngine simulation = new SimulationEngine();
    private final VehicleSimulator vehicles = new VehicleSimulator();
    private final SetbackController setbacks;
    private final AtomicLong tickCounter = new AtomicLong(0L);

    private PacketListener packetListener;
    private TickLoop.Handle tickTask;
    private volatile CheckRegistry registry = CheckRegistry.EMPTY;

    public PacketCheckPipeline(OculusAI plugin) {
        this.plugin = plugin;
        this.setbacks = new SetbackController(plugin);
    }

    @Override
    public void enable() {
        registry = new CheckRegistry(plugin, simulation);
        plugin.getServer().getPluginManager().registerEvents(this, plugin);

        tickTask = plugin.ticks().every(1L, () -> {
            long tick = tickCounter.incrementAndGet();
            tickPlayers(plugin.config().analysisEnabled() && plugin.config().checksEnabled());
            if (tick % 200L == 0L) {
                violations.decayIdle(VL_DECAY_IDLE_MS);
            }
        });

        packetListener = new PacketListenerAbstract(
                ListenerPriority.HIGH,
                PacketType.PLAY_CLIENT_POSITION,
                PacketType.PLAY_CLIENT_POSITION_LOOK,
                PacketType.PLAY_CLIENT_LOOK,
                PacketType.PLAY_CLIENT_GROUND,
                PacketType.PLAY_CLIENT_ARM_ANIMATION,
                PacketType.PLAY_CLIENT_HELD_ITEM_SLOT,
                PacketType.PLAY_CLIENT_ENTITY_ACTION,
                PacketType.PLAY_CLIENT_TELEPORT_ACCEPT,
                PacketType.PLAY_CLIENT_USE_ITEM,
                PacketType.PLAY_CLIENT_BLOCK_PLACE,
                PacketType.PLAY_CLIENT_KEEP_ALIVE,
                PacketType.PLAY_CLIENT_USE_ENTITY,
                PacketType.PLAY_CLIENT_ATTACK,
                PacketType.PLAY_SERVER_ENTITY_VELOCITY,
                PacketType.PLAY_SERVER_POSITION
        ) {
            @Override
            public void onPacketReceiving(PacketEvent event) {
                try {
                    handlePacket(event);
                } catch (Throwable failure) {
                    plugin.getLogger().log(Level.WARNING,
                            "PacketCheckPipeline error on " + event.type(), failure);
                }
            }

            @Override
            public void onPacketSending(PacketEvent event) {
                try {
                    if (event.isCancelled()) {
                        return;
                    }
                    PacketType type = event.type();
                    if (type == PacketType.PLAY_SERVER_POSITION) {
                        Player player = event.player();
                        if (player == null) {
                            return;
                        }
                        PlayerData data = PacketCheckPipeline.this.plugin.data().get(player);
                        if (data != null) {
                            CheckState.forPlayer(data).markServerTeleport();
                        }
                        return;
                    }
                    if (type != PacketType.PLAY_SERVER_ENTITY_VELOCITY) {
                        return;
                    }
                    Player player = event.player();
                    if (player == null) {
                        return;
                    }
                    Integer entityId = event.packet().ints().readSafely(0);
                    if (entityId == null || entityId != player.getEntityId()) {
                        return;
                    }
                    PlayerData data = PacketCheckPipeline.this.plugin.data().get(player);
                    if (data == null) {
                        return;
                    }
                    CheckState state = CheckState.forPlayer(data);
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
        PacketAPI.get().addListener(packetListener);
    }

    @Override
    public void disable() {
        if (packetListener != null && PacketAPI.isInitialized()) {
            PacketAPI.get().removeListener(packetListener);
            packetListener = null;
        }
        if (tickTask != null) {
            tickTask.cancel();
            tickTask = null;
        }
        HandlerList.unregisterAll(this);
        registry = CheckRegistry.EMPTY;
        violations.clear();
        vehicles.clear();
    }

    @Override
    public void reload() {
        violations.clear();
        registry = new CheckRegistry(plugin, simulation);
    }

    private void tickPlayers(boolean sampleEnvironment) {
        boolean folia = plugin.platform().folia();
        long now = System.currentTimeMillis();
        for (PlayerData data : plugin.data().all()) {
            Player player = data.player();
            if (player == null || !player.isOnline()) continue;
            CheckState state = CheckState.forPlayer(data);
            if (sampleEnvironment && !plugin.bypass().isBypassed(player)) {
                if (folia) {
                    plugin.platform().onEntity(player, () -> {
                        if (player.isOnline()) samplePlayerTick(player, state);
                    });
                } else {
                    samplePlayerTick(player, state);
                }
            }
            if (!plugin.config().motionFlagsEnabled()) {
                state.clearLock();
            } else if (state.isSetbackLocked(now)) {
                setbacks.enforceActiveLock(player, state);
            }
        }
    }

    private void samplePlayerTick(Player player, CheckState state) {
        sampleEnvironment(player, state, true);
        state.tickUsingItem(safeHandRaised(player));
    }

    private void sampleEnvironment(Player player, CheckState state, boolean advanceTick) {
        long tick = tickCounter.get();
        boolean focused = plugin.mod() != null && plugin.mod().isFocused(player.getUniqueId());
        long maxAgeTicks = focused ? 1L : 2L;
        EnvironmentSnapshot cached = state.environmentIfCached(player.getWorld(), tick, maxAgeTicks);
        if (cached != null) {
            if (advanceTick) state.updateEnvironment(cached);
            return;
        }
        Location position = state.movementPosition(player.getWorld());
        if (position == null) return;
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

    public List<PacketCheck> checks() {
        return registry.all;
    }

    public List<PacketCheck> byCategory(CheckCategory category) {
        List<PacketCheck> out = new ArrayList<>();
        for (PacketCheck check : registry.all) {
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
        CheckRegistry current = registry;
        return !plugin.config().analysisEnabled() || !plugin.config().checksEnabled()
                || current.combatHitboxA == null || current.combatHitboxA.allows(eye, target);
    }

    public SimulationEngine simulation() {
        return simulation;
    }

    public void forget(UUID uuid) {
        violations.forget(uuid);
    }

    private void handlePacket(PacketEvent event) {
        CheckRegistry current = registry;
        if (event.isCancelled()) {
            return;
        }
        Player player = event.player();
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

        CheckState state = CheckState.forPlayer(data);
        if (state.isInstantKickPending()) {
            event.setCancelled(true);
            return;
        }
        PacketFrame frame = decode(event.type(), event.packet(), tickCounter.get());
        if (frame == null) {
            return;
        }

        if (frame.kind() == PacketFrame.Kind.ATTACK
                || (frame.kind() == PacketFrame.Kind.ARM_ANIMATION && frame.intValue() == 0)) {
            state.recordProfileCombat(frame);
        }

        if (frame.kind() == PacketFrame.Kind.TELEPORT_ACCEPT) {
            state.consumeTeleportConfirm();
            state.consumeServerTeleport();
            return;
        }

        if (frame.kind() == PacketFrame.Kind.ENTITY_ACTION) {
            updateEntityAction(event.packet(), state);
        }

        if (frame.isMovement()) {
            if (!plugin.config().motionFlagsEnabled()) {
                state.clearLock();
                state.resetVerticalSpike();
                state.resetTimerBalance();
                state.confirmSimulationDeviation(0);
                if (safeToTrack(frame)) {
                    // Combat checks still use the player's last position and rotation.
                    World world = player.getWorld();
                    state.updateMovement(frame, world, state.isInitialized() ? null : player.getLocation());
                    if (frame.hasPosition()) {
                        state.markValidWorld(world);
                    }
                }
                return;
            }
            if (current.badPacketsH != null && current.badPacketsH.enabled()) {
                FlagContext preFlag = current.badPacketsH.checkPreMovement(player, data, state, frame, violations);
                if (preFlag != null) {
                    applyFlag(event, player, data, state, frame, current.badPacketsH, preFlag);
                    return;
                }
            }
            runCategory(current, event, player, data, state, frame, true);
            if (event.isCancelled()) {
                return;
            }
            org.bukkit.World world = player.getWorld();
            state.updateMovement(frame, world, state.isInitialized() ? null : player.getLocation());
            if (plugin.platform().owns(player)) sampleEnvironment(player, state, false);
            boolean flaggedSetback = runCategory(current, event, player, data, state, frame, false);
            if (event.isCancelled()) return;
            long nowMs = System.currentTimeMillis();
            if (state.isSetbackLocked(nowMs)) {
                // Keep enforcing the 1s anchor (position + camera) via teleport resync;
                // lock only extends when SimulationA flags unnatural movement again.
                setbacks.enforceActiveLock(player, state);
            } else if (!flaggedSetback && frame.hasPosition()) {
                state.markValidWorld(world);
            }
            return;
        }

        for (PacketCheck check : current.allChecksArr) {
            if (event.isCancelled()) break;
            if (check.enabled()) {
                dispatchOne(event, player, data, state, frame, check);
            }
        }
    }

    private boolean runCategory(
            CheckRegistry current,
            PacketEvent event,
            Player player,
            PlayerData data,
            CheckState state,
            PacketFrame frame,
            boolean packetOrderOnly
    ) {
        if (player.getGameMode() == GameMode.SPECTATOR) {
            return false;
        }
        boolean setbackTriggered = false;
        PacketCheck[] target = packetOrderOnly ? current.orderChecksArr : current.nonOrderChecksArr;
        for (PacketCheck check : target) {
            if (event.isCancelled()) break;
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
        return applyFlag(event, player, data, state, frame, check, flag);
    }

    private boolean applyFlag(
            PacketEvent event,
            Player player,
            PlayerData data,
            CheckState state,
            PacketFrame frame,
            PacketCheck check,
            FlagContext flag
    ) {
        boolean testMode = flag.experimental() && plugin.config().checkTestMode();
        String detail = flag.detail() + " [VL " + flag.vl() + "/" + flag.maxVl() + "]";
        CheckResult result = flag.cancel() ? CheckResult.cancel(detail) : CheckResult.fail(detail);
        plugin.alerts().raise(data, check, result, testMode,
                !testMode && (flag.cancel() || flag.setback() || flag.instantKick()));

        if (!testMode && (flag.cancel() || flag.instantKick())) {
            event.setCancelled(true);
        }
        if (!testMode && flag.instantKick()) {
            CheckState.forPlayer(data).markInstantKickPending();
            plugin.punishments().instantKick(data, flag.checkId(), flag.detail());
            return false;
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

    private static boolean safeToTrack(PacketFrame frame) {
        return (!frame.hasPosition() || (Math.abs(frame.x()) <= 3.0E7
                && Math.abs(frame.y()) <= 2.0E7 && Math.abs(frame.z()) <= 3.0E7))
                && (!frame.hasRotation() || (Float.isFinite(frame.yaw()) && Float.isFinite(frame.pitch())));
    }

    private PacketFrame decode(PacketType type, PacketContainer packet, long tick) {
        if (type == PacketType.PLAY_CLIENT_POSITION) {
            double x = packet.doubles().read(0);
            double y = packet.doubles().read(1);
            double z = packet.doubles().read(2);
            boolean onGround = readOnGround(packet);
            return PacketFrame.movement(PacketFrame.Kind.POSITION, x, y, z, 0.0F, 0.0F, onGround, true, false, tick);
        }
        if (type == PacketType.PLAY_CLIENT_POSITION_LOOK) {
            double x = packet.doubles().read(0);
            double y = packet.doubles().read(1);
            double z = packet.doubles().read(2);
            float yaw = packet.floats().read(0);
            float pitch = packet.floats().read(1);
            boolean onGround = readOnGround(packet);
            return PacketFrame.movement(PacketFrame.Kind.POSITION_LOOK, x, y, z, yaw, pitch, onGround, true, true, tick);
        }
        if (type == PacketType.PLAY_CLIENT_LOOK) {
            float yaw = packet.floats().read(0);
            float pitch = packet.floats().read(1);
            boolean onGround = readOnGround(packet);
            return PacketFrame.movement(PacketFrame.Kind.LOOK, 0.0D, 0.0D, 0.0D, yaw, pitch, onGround, false, true, tick);
        }
        if (type == PacketType.PLAY_CLIENT_GROUND) {
            boolean onGround = readOnGround(packet);
            return PacketFrame.movement(PacketFrame.Kind.FLYING, 0.0D, 0.0D, 0.0D, 0.0F, 0.0F, onGround, false, false, tick);
        }
        if (type == PacketType.PLAY_CLIENT_ARM_ANIMATION) {
            String handName = firstEnumName(packet);
            int offHand = "OFF_HAND".equalsIgnoreCase(handName) ? 1 : 0;
            return PacketFrame.simple(PacketFrame.Kind.ARM_ANIMATION, offHand, tick);
        }
        if (type == PacketType.PLAY_CLIENT_HELD_ITEM_SLOT) {
            int slot = packet.ints().read(0);
            return PacketFrame.simple(PacketFrame.Kind.HELD_ITEM_SLOT, slot, tick);
        }
        if (type == PacketType.PLAY_CLIENT_ENTITY_ACTION) {
            return PacketFrame.simple(PacketFrame.Kind.ENTITY_ACTION, 0, tick);
        }
        if (type == PacketType.PLAY_CLIENT_TELEPORT_ACCEPT) {
            return PacketFrame.simple(PacketFrame.Kind.TELEPORT_ACCEPT, 0, tick);
        }
        if (type == PacketType.PLAY_CLIENT_USE_ITEM) {
            return PacketFrame.simple(PacketFrame.Kind.USE_ITEM, 0, tick);
        }
        if (type == PacketType.PLAY_CLIENT_BLOCK_PLACE) {
            return PacketFrame.simple(PacketFrame.Kind.BLOCK_PLACE, 0, tick);
        }
        if (type == PacketType.PLAY_CLIENT_KEEP_ALIVE) {
            return PacketFrame.simple(PacketFrame.Kind.KEEP_ALIVE, 0, tick);
        }
        if (type == PacketType.PLAY_CLIENT_USE_ENTITY || type == PacketType.PLAY_CLIENT_ATTACK) {
            int entityId = InboundPacketDecoder.decodeEntityId(packet);
            InboundPacketDecoder.InteractAction action = InboundPacketDecoder.decodeInteractAction(packet);
            PacketFrame.Kind kind = action == InboundPacketDecoder.InteractAction.ATTACK
                    ? PacketFrame.Kind.ATTACK
                    : PacketFrame.Kind.INTERACT;
            return PacketFrame.simple(kind, entityId, tick);
        }
        return null;
    }

    private static String firstEnumName(PacketContainer packet) {
        int count = packet.fields().size();
        for (int i = 0; i < count; i++) {
            Object val = packet.fields().readSafely(i);
            if (val instanceof Enum<?> e) {
                return e.name();
            }
        }
        return "";
    }

    private static boolean readOnGround(PacketContainer packet) {
        return Boolean.TRUE.equals(packet.booleans().readSafely(0));
    }

    private static void updateEntityAction(PacketContainer packet, CheckState state) {
        String actionName = firstEnumName(packet);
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
        CheckRegistry current = registry;
        if (!plugin.config().motionFlagsEnabled()) return;
        Player player = event.getPlayer();
        if (player == null || !plugin.config().analysisEnabled() || !plugin.config().checksEnabled()
                || plugin.bypass().isBypassed(player)) {
            return;
        }
        PlayerData data = plugin.data().get(player);
        if (data == null) {
            return;
        }
        CheckState state = CheckState.forPlayer(data);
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
                // Keep camera locked at anchor's yaw/pitch; do NOT extend lock on normal drift
                event.setTo(anchor.clone());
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
                    target = new Location(world, anchor.getX(), Math.floor(nextY) + 1.0D, anchor.getZ(), anchor.getYaw(), anchor.getPitch());
                    state.updateLockAnchor(target, 0.0D);
                    player.setVelocity(new Vector(0.0D, 0.0D, 0.0D));
                } else {
                    target = new Location(world, anchor.getX(), nextY, anchor.getZ(), anchor.getYaw(), anchor.getPitch());
                    state.updateLockAnchor(target, nextFall);
                    player.setVelocity(new Vector(0.0D, nextFall, 0.0D));
                }
                event.setTo(target);
                return;
            }
        }

        // Synchronous hard-stop for blatant Speed bursts before Paper can advance the player
        if (!state.isExemptMovement()
                && !state.isMovementRecovering()
                && !state.isElytraTransition(System.nanoTime())
                && !state.hasFireworkBoost()
                && !state.environment().onSlime()
                && player.getNoDamageTicks() == 0
                && player.hasGravity()
                && player.getGameMode() != GameMode.CREATIVE
                && player.getGameMode() != GameMode.SPECTATOR
                && !player.isFlying() && !player.getAllowFlight()
                && !player.isGliding() && !player.isInsideVehicle() && !player.isRiptiding()) {
            double hDist = Math.hypot(to.getX() - from.getX(), to.getZ() - from.getZ());
            double baseCap = (state.environment().onIce() || state.iceTicks() > 0) ? 1.65D : 1.15D;
            double speedMult = Math.max(1.0D, player.getWalkSpeed() / 0.2D);
            org.bukkit.potion.PotionEffect speedEffect = player.getPotionEffect(org.bukkit.potion.PotionEffectType.SPEED);
            if (speedEffect != null) {
                speedMult *= 1.0D + 0.2D * (speedEffect.getAmplifier() + 1);
            }
            org.bukkit.potion.PotionEffectType dolphins = org.bukkit.potion.PotionEffectType.getByName("DOLPHINS_GRACE");
            if (dolphins != null && player.hasPotionEffect(dolphins)) {
                speedMult *= 1.8D;
            }
            org.bukkit.inventory.ItemStack boots = player.getInventory().getBoots();
            org.bukkit.enchantments.Enchantment soulSpeed = org.bukkit.enchantments.Enchantment.getByName("SOUL_SPEED");
            if (boots != null && soulSpeed != null) {
                int level = boots.getEnchantmentLevel(soulSpeed);
                if (level > 0) {
                    speedMult *= 1.0D + 0.3D + 0.105D * level;
                }
            }
            if (state.environment().nearStairsOrSlab() || state.environment().underCeiling()) {
                speedMult *= 1.25D;
            }
            double hardCap = baseCap * speedMult;
            if (hDist > hardCap) {
                state.beginOrExtendLock(FlagContext.SetbackMode.HORIZONTAL, from, 0.0D);
                event.setTo(from.clone());
                state.markSelfVelocity();
                player.setVelocity(new Vector(0.0D, Math.min(player.getVelocity().getY(), 0.0D), 0.0D));
                if (current.simulationCheck != null && current.simulationCheck.enabled()) {
                    String detail = String.format(java.util.Locale.US,
                            "ctx=speed_burst dist=%.3f cap=%.3f", hDist, hardCap);
                    FlagContext flag = current.simulationCheck.flag(data, violations, 0.85D, detail, false, false);
                    if (flag != null) {
                        boolean testMode = flag.experimental() && plugin.config().checkTestMode();
                        String fullDetail = flag.detail() + " [VL " + flag.vl() + "/" + flag.maxVl() + "]";
                        plugin.alerts().raise(data, current.simulationCheck, CheckResult.fail(fullDetail), testMode, !testMode);
                    }
                }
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
        CheckState state = CheckState.forPlayer(data);
        if (!state.isSetbackLocked(System.currentTimeMillis())) {
            // Another plugin cancelled movement (e.g. freeze/auth/region plugin) -> exempt simulation
            state.markPluginMotion(12);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onGlideToggle(org.bukkit.event.entity.EntityToggleGlideEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        PlayerData data = plugin.data().get(player);
        if (data != null && !event.isCancelled()) CheckState.forPlayer(data).updateGliding(event.isGliding());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        CheckRegistry current = registry;
        Player player = event.getPlayer();
        if (player == null) {
            return;
        }
        PlayerData data = plugin.data().get(player);
        if (data == null) {
            return;
        }
        if (player.isGliding() && event.getItem() != null && event.getItem().getType() == Material.FIREWORK_ROCKET) {
            CheckState.forPlayer(data).markFireworkBoost();
        }
        if (event.getAction() == Action.RIGHT_CLICK_AIR || event.getAction() == Action.RIGHT_CLICK_BLOCK) {
            if (event.getItem() != null && event.getItem().getType() != Material.AIR) {
                CheckState.forPlayer(data).markUseStart(System.currentTimeMillis());
                if (!event.isCancelled() && plugin.config().analysisEnabled() && plugin.config().checksEnabled()
                        && !plugin.bypass().isBypassed(player)
                        && current.inventorySwapA != null && current.inventorySwapA.enabled()) {
                    FlagContext swapFlag = current.inventorySwapA.checkItemUseMatchesSlot(
                            player, data, CheckState.forPlayer(data), event.getHand(), event.getItem(), violations);
                    if (dispatchEventFlag(data, current.inventorySwapA, swapFlag)) {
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
        if (current.badPacketsE != null && current.badPacketsE.enabled()) {
            FlagContext flag = current.badPacketsE.checkBlockInteract(player, data, event.getClickedBlock(), event.getBlockFace(), violations);
            if (dispatchEventFlag(data, current.badPacketsE, flag)) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onItemConsume(PlayerItemConsumeEvent event) {
        CheckRegistry current = registry;
        Player player = event.getPlayer();
        if (player == null || !plugin.config().analysisEnabled() || !plugin.config().checksEnabled()
                || plugin.bypass().isBypassed(player)) {
            return;
        }
        PlayerData data = plugin.data().get(player);
        if (data == null || current.itemDelayA == null || !current.itemDelayA.enabled()) {
            return;
        }
        FlagContext flag = current.itemDelayA.checkConsume(player, data, CheckState.forPlayer(data), event.getItem(), violations);
        if (dispatchEventFlag(data, current.itemDelayA, flag)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onProjectileLaunch(ProjectileLaunchEvent event) {
        CheckRegistry current = registry;
        Projectile projectile = event.getEntity();
        if (!(projectile.getShooter() instanceof Player player)) {
            return;
        }
        if (!plugin.config().analysisEnabled() || !plugin.config().checksEnabled()
                || plugin.bypass().isBypassed(player)) {
            return;
        }
        PlayerData data = plugin.data().get(player);
        if (data == null || current.itemDelayA == null || !current.itemDelayA.enabled()) {
            return;
        }
        FlagContext flag = current.itemDelayA.checkProjectileLaunch(player, data, CheckState.forPlayer(data), projectile, violations);
        if (dispatchEventFlag(data, current.itemDelayA, flag)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBowShoot(EntityShootBowEvent event) {
        CheckRegistry current = registry;
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        if (!plugin.config().analysisEnabled() || !plugin.config().checksEnabled()
                || plugin.bypass().isBypassed(player)) {
            return;
        }
        PlayerData data = plugin.data().get(player);
        if (data == null || current.itemDelayA == null || !current.itemDelayA.enabled()) {
            return;
        }
        FlagContext flag = current.itemDelayA.checkBowShoot(player, data, CheckState.forPlayer(data), event.getBow(), event.getForce(), violations);
        if (dispatchEventFlag(data, current.itemDelayA, flag)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player player) {
            PlayerData data = plugin.data().get(player);
            if (data != null) {
                InventoryType type = event.getInventory().getType();
                CheckState.forPlayer(data).inventoryOpened(type == InventoryType.CRAFTING || type == InventoryType.CREATIVE
                        || type == InventoryType.PLAYER ? 0L : System.nanoTime());
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClose(InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player player) {
            PlayerData data = plugin.data().get(player);
            if (data != null) CheckState.forPlayer(data).inventoryOpened(0L);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        CheckRegistry current = registry;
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
        CheckState state = CheckState.forPlayer(data);
        if (current.inventoryMoveA != null && current.inventoryMoveA.enabled()) {
            FlagContext flag = current.inventoryMoveA.checkInventoryClick(player, data, state, violations);
            if (dispatchEventFlag(data, current.inventoryMoveA, flag)) {
                event.setCancelled(true);
            }
        }
        if (current.autoTotemA != null && current.autoTotemA.enabled()) {
            ItemStack item = event.getCurrentItem();
            if (item == null || item.getType() != Material.TOTEM_OF_UNDYING) {
                item = event.getCursor();
            }
            FlagContext flag = current.autoTotemA.checkTotemEquip(data, state, item, violations);
            dispatchEventFlag(data, current.autoTotemA, flag);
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
                CheckState.forPlayer(data).markElytraEquipmentChange(System.nanoTime());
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
            CheckState.forPlayer(data).markTotemPop(System.currentTimeMillis());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSwapHand(PlayerSwapHandItemsEvent event) {
        CheckRegistry current = registry;
        Player player = event.getPlayer();
        if (player == null || !plugin.config().analysisEnabled() || !plugin.config().checksEnabled()
                || plugin.bypass().isBypassed(player)) {
            return;
        }
        PlayerData data = plugin.data().get(player);
        if (data == null || current.autoTotemA == null || !current.autoTotemA.enabled()) {
            return;
        }
        FlagContext flag = current.autoTotemA.checkTotemEquip(data, CheckState.forPlayer(data), event.getOffHandItem(), violations);
        dispatchEventFlag(data, current.autoTotemA, flag);
    }

    private boolean dispatchEventFlag(PlayerData data, PacketCheck check, FlagContext flag) {
        if (flag == null) {
            return false;
        }
        boolean testMode = flag.experimental() && plugin.config().checkTestMode();
        String detail = flag.detail() + " [VL " + flag.vl() + "/" + flag.maxVl() + "]";
        CheckResult result = flag.cancel() ? CheckResult.cancel(detail) : CheckResult.fail(detail);
        plugin.alerts().raise(data, check, result, testMode,
                !testMode && (flag.cancel() || flag.setback() || flag.instantKick()));
        if (!testMode && flag.instantKick()) {
            CheckState.forPlayer(data).markInstantKickPending();
            plugin.punishments().instantKick(data, flag.checkId(), flag.detail());
            return true;
        }
        return !testMode && flag.cancel();
    }

    private static final java.lang.reflect.Method GET_ITEM_IN_USE = findItemInUseMethod();

    private static java.lang.reflect.Method findItemInUseMethod() {
        try {
            return Player.class.getMethod("getItemInUse");
        } catch (NoSuchMethodException absent) {
            return null;
        }
    }

    private static boolean safeHandRaised(Player player) {
        try {
            if (player.isHandRaised() || player.isBlocking()) {
                return true;
            }
            return GET_ITEM_IN_USE != null && GET_ITEM_IN_USE.invoke(player) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        PlayerData data = plugin.data().get(event.getPlayer());
        if (data != null && CheckState.forPlayer(data).consumeSetbackTeleport(event.getTo())) {
            return;
        }
        plugin.tracker().clearHistory(event.getPlayer().getEntityId());
        if (data != null) {
            CheckState.forPlayer(data).markServerTeleport();
        }
        // Ignore Paper's internal "moved too quickly" rubberband (cause == UNKNOWN) so cheaters cannot farm teleport exemptions
        if (event.getCause() == PlayerTeleportEvent.TeleportCause.UNKNOWN) {
            return;
        }
        if (data != null) {
            CheckState.forPlayer(data).markTeleport(event.getTo());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        PlayerData data = plugin.data().get(event.getPlayer());
        if (data != null) {
            CheckState.forPlayer(data).markServerTeleport();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        PlayerData data = plugin.data().get(event.getPlayer());
        if (data != null) {
            CheckState.forPlayer(data).markServerTeleport();
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityDamageByEntity(EntityDamageByEntityEvent event) {
        CheckRegistry current = registry;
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
        if (CheckState.forPlayer(data).isInstantKickPending()) {
            event.setCancelled(true);
            return;
        }
        // Sweep victims were not individually targeted by the attack packet.
        if (event.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK
                && current.combatReachA != null && current.combatReachA.enabled()) {
            FlagContext reachFlag = current.combatReachA.checkReach(attacker, data, event.getEntity(), violations);
            if (dispatchEventFlag(data, current.combatReachA, reachFlag)) {
                event.setCancelled(true);
                return;
            }
        }
        if (event.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK
                && current.combatHitboxA != null && current.combatHitboxA.enabled()) {
            CombatHitboxA.CheckOutcome hitboxOutcome = current.combatHitboxA.evaluateHitbox(
                    attacker, data, event.getEntity(), violations);
            boolean flaggedCancel = dispatchEventFlag(data, current.combatHitboxA, hitboxOutcome.flag());
            if (hitboxOutcome.cancelHit() || flaggedCancel) {
                event.setCancelled(true);
                return;
            }
        }
        if (current.combatWallA == null || !current.combatWallA.enabled()) {
            return;
        }
        FlagContext flag = current.combatWallA.checkLineOfSight(attacker, data, event.getEntity(), violations);
        if (dispatchEventFlag(data, current.combatWallA, flag)) {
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
                CheckState.forPlayer(data).markExplosionKnockback();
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
                    CheckState.forPlayer(data).markExplosionKnockback();
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onVelocity(PlayerVelocityEvent event) {
        PlayerData data = plugin.data().get(event.getPlayer());
        if (data != null) {
            if (CheckState.forPlayer(data).consumeSelfVelocity()) {
                return;
            }
            Vector v = event.getVelocity();
            CheckState.forPlayer(data).markVelocity(v.getX(), v.getY(), v.getZ());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        CheckRegistry current = registry;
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
        CheckState state = CheckState.forPlayer(data);
        if (current.badPacketsF != null && current.badPacketsF.enabled()) {
            FlagContext flag = current.badPacketsF.checkBlockPlace(data, placed, event.getBlockAgainst(), violations);
            if (dispatchEventFlag(data, current.badPacketsF, flag)) {
                event.setCancelled(true);
            }
        }

        for (PacketCheck check : current.badPacketChecksArr) {
            if (event.isCancelled()) break;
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
        CheckRegistry current = registry;
        if (!plugin.config().motionFlagsEnabled() || !plugin.config().analysisEnabled()
                || !plugin.config().checksEnabled()) {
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
        PacketCheck simCheck = current.simulationCheck;
        if (simCheck == null || !simCheck.enabled()) {
            return;
        }
        int vl = violations.incrementVl(driver.getUniqueId(), simCheck.id());
        String detail = res.detail() + " [VL " + vl + "/" + simCheck.defaultMaxVl() + "]";
        plugin.alerts().raise(data, simCheck, CheckResult.fail(detail), false);
        vehicles.applySetback(vehicle, res);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        violations.forget(event.getPlayer().getUniqueId());
        vehicles.forget(event.getPlayer().getUniqueId());
    }
}
