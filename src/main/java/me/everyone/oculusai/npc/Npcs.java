package me.everyone.oculusai.npc;


import me.everyone.oculusai.core.Service;
import me.everyone.oculusai.core.TickLoop;
import com.comphenix.protocol.PacketType;
import com.comphenix.protocol.ProtocolLibrary;
import com.comphenix.protocol.ProtocolManager;
import com.comphenix.protocol.events.ListenerPriority;
import com.comphenix.protocol.events.PacketAdapter;
import com.comphenix.protocol.events.PacketEvent;
import com.comphenix.protocol.events.PacketListener;
import com.comphenix.protocol.wrappers.WrappedGameProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.ui.menu.DummyMenu;
import me.everyone.oculusai.npc.NpcOptions;
import me.everyone.oculusai.npc.Npc;
import me.everyone.oculusai.npc.NpcPackets;
import me.everyone.oculusai.npc.NpcProtocol;
import me.everyone.oculusai.packet.UseActions;
import me.everyone.oculusai.player.EntityTracker;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.Tag;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

public final class Npcs implements Service, Listener {

    private static final int MAX_NPCS = 5;
    private static final int VIEW_DISTANCE_SQUARED = 64 * 64;
    private static final int TARGET_RANGE_SQUARED = 48 * 48;

    private static final int ENTITY_ID_BASE = Integer.MAX_VALUE - 4096;

    private static final double WALK_SPEED = 0.21D;
    private static final double PRESS_SPEED = 0.28D;
    private static final double REACH = 3.2D;
    private static final long ATTACK_COOLDOWN_TICKS = 12L;
    private static final double ATTACK_DAMAGE = 2.0D;
    private static final double HIT_DAMAGE = 6.0D;
    private static final double KNOCKBACK = 0.29D;
    private static final long DEATH_LINGER_TICKS = 20L;
    private static final double EYE_HEIGHT = 1.62D;
    /** How old a position sample may be before its player is ignored. The
     *  tracker takes one every tick, so this only ever excludes somebody on
     *  their way out. */
    private static final long SAMPLE_MAX_AGE_MS = 1_000L;

    private final OculusAI plugin;
    private final Map<UUID, Npc> npcs = new ConcurrentHashMap<>();
    private final AtomicInteger ids = new AtomicInteger(ENTITY_ID_BASE);
    private final AtomicInteger names = new AtomicInteger();

    private NpcProtocol protocol;
    private ProtocolManager protocolManager;
    private PacketListener listener;
    private TickLoop.Handle task;
    private long ticks;

    public Npcs(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        protocol = new NpcPackets();
        protocolManager = ProtocolLibrary.getProtocolManager();
        plugin.getServer().getPluginManager().registerEvents(this, plugin);

        listener = new PacketAdapter(plugin, ListenerPriority.HIGHEST,
                PacketType.Play.Client.USE_ENTITY) {
            @Override
            public void onPacketReceiving(PacketEvent event) {
                try {
                    handleUse(event);
                } catch (Throwable throwable) {
                    plugin.getLogger().log(Level.SEVERE,
                            "Error reading an NPC interaction", throwable);
                }
            }
        };
        protocolManager.addPacketListener(listener);

        task = plugin.ticks().every(1L, this::tick);
    }

    /** Whether this server can run a manikin at all.
     *
     *  <p>True on both now. It used to be false on Folia, because the tick
     *  chased a player and hit them, and both of those read an entity owned by
     *  whatever region it had walked into. The manikin itself is not an entity
     *  - it is a few packets and a position this class keeps - so what it
     *  needed was to stop reading players: it takes their positions from the
     *  tracker's samples, and hands the one thing it does to a player, damage,
     *  to that player's own thread. */
    public boolean supported() {
        return true;
    }

    /** Where a player is, read from wherever that is legal.
     *
     *  <p>On Paper, from the player. On Folia, from the sample their own
     *  region thread took - the manikin's tick runs on the global region,
     *  which owns nobody. Null when nobody has sampled them recently, which
     *  means the manikin ignores them: a target it cannot locate is a target
     *  it cannot chase. */
    private Location positionOf(Player player) {
        if (player == null || !player.isOnline()) {
            return null;
        }
        if (!plugin.platform().folia()) {
            return player.getLocation();
        }
        EntityTracker.Tracked sample = plugin.tracker().get(player.getEntityId());
        if (sample == null || System.currentTimeMillis() - sample.at() > SAMPLE_MAX_AGE_MS) {
            return null;
        }
        org.bukkit.World world = plugin.getServer().getWorld(sample.worldId());
        return world == null ? null
                : new Location(world, sample.x(), sample.y(), sample.z());
    }

    @Override
    public void disable() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        if (listener != null && protocolManager != null) {
            protocolManager.removePacketListener(listener);
            listener = null;
        }
        clearAll();
    }

    public int spawn(Player owner, int count, NpcOptions options) {
        if (!supported()) {
            return 0;
        }
        long active = npcs.values().stream().filter(npc -> npc.owner() != null).count();
        int allowed = Math.min(Math.max(1, count), MAX_NPCS - (int) active);
        if (allowed <= 0) {
            return 0;
        }

        for (int i = 0; i < allowed; i++) {
            Location spot = owner.getLocation().clone()
                    .add(owner.getLocation().getDirection().setY(0).normalize().multiply(2.5D));
            spot.setYaw(owner.getLocation().getYaw() + 180.0F);
            spot.setPitch(0.0F);

            UUID uuid = UUID.randomUUID();
            String name = "Dummy" + names.incrementAndGet();
            Npc npc = new Npc(ids.decrementAndGet(), uuid, name,
                    profileFor(owner, uuid, name), owner.getUniqueId(), spot, options);
            npcs.put(uuid, npc);
            refreshViewers(npc);
        }
        return allowed;
    }

    public void spawnStation(Location location, String name) {
        UUID uuid = UUID.randomUUID();
        Npc npc = new Npc(ids.decrementAndGet(), uuid, name,
                new WrappedGameProfile(uuid, name), null, location,
                new NpcOptions(-1, true, true));
        npcs.put(uuid, npc);
    }

    public void clearOwned(UUID owner) {
        plugin.platform().onGlobal(() -> {
            for (Npc npc : npcs.values()) {
                if (owner.equals(npc.owner())) {
                    remove(npc.uuid());
                }
            }
        });
    }

    private WrappedGameProfile profileFor(Player owner, UUID uuid, String name) {
        WrappedGameProfile profile = new WrappedGameProfile(uuid, name);
        try {
            WrappedGameProfile source = WrappedGameProfile.fromPlayer(owner);
            profile.getProperties().putAll(source.getProperties());
        } catch (Throwable ignored) {
        }
        return profile;
    }

    public void clearAll() {
        for (Npc npc : new ArrayList<>(npcs.values())) {
            destroy(npc);
        }
        npcs.clear();
    }

    public void remove(UUID id) {
        Npc npc = npcs.remove(id);
        if (npc != null) {
            destroy(npc);
        }
    }

    private void destroy(Npc npc) {
        for (UUID viewerId : new ArrayList<>(npc.viewers())) {
            Player viewer = Bukkit.getPlayer(viewerId);
            if (viewer != null) {
                protocol.despawn(viewer, npc);
            }
        }
        npc.viewers().clear();
        plugin.tracker().forget(npc.entityId());
    }

    public int count() {
        return npcs.size();
    }

    public boolean isNpc(UUID id) {
        return npcs.containsKey(id);
    }

    public NpcOptions optionsOf(UUID id) {
        Npc npc = npcs.get(id);
        return npc == null ? null : npc.options();
    }

    public void updateOptions(UUID id, NpcOptions options) {
        Npc npc = npcs.get(id);
        if (npc != null && npc.owner() != null) {
            npc.applyOptions(options);
        }
    }

    private void tick() {
        ticks++;
        for (Npc npc : npcs.values()) {
            if (npc.dying()) {
                if (ticks - npc.deathTick() >= DEATH_LINGER_TICKS) {
                    remove(npc.uuid());
                }
                continue;
            }
            refreshViewers(npc);
            Player target = npc.options().stationary() ? null : target(npc);
            Location at = target == null ? null : positionOf(target);
            if (target != null && at != null) {
                step(npc, at);
                if (face(npc, at)) {
                    attack(npc, target, at);
                }
            } else if (npc.airborne()) {
                moveSafely(npc, 0, npc.verticalStep(), 0);
            }
            broadcastLook(npc);
            plugin.tracker().track(npc.entityId(), npc.x(), npc.y(), npc.z(),
                    Npc.WIDTH, Npc.HEIGHT, npc.world());
        }
    }

    private Player target(Npc npc) {
        if (npc.owner() == null) {
            return null;
        }
        Player owner = Bukkit.getPlayer(npc.owner());
        Location at = positionOf(owner);
        return at != null && npc.world().equals(at.getWorld())
                && at.distanceSquared(npc.location()) <= TARGET_RANGE_SQUARED ? owner : null;
    }

    private boolean face(Npc npc, Location at) {
        double dx = at.getX() - npc.x();
        double dy = (at.getY() + 1.40D) - (npc.y() + EYE_HEIGHT);
        double dz = at.getZ() - npc.z();
        double flat = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.max(0.01D, flat)));
        float yawStep = (float) Math.IEEEremainder(yaw - npc.yaw(), 360);
        float pitchStep = pitch - npc.pitch();
        npc.rotation(npc.yaw() + bounded(yawStep, 24F), npc.pitch() + bounded(pitchStep, 15F));
        return Math.abs(yawStep) <= 34F && Math.abs(pitchStep) <= 25F;
    }

    private static float bounded(float value, float limit) {
        return Math.max(-limit, Math.min(limit, value));
    }

    private void step(Npc npc, Location at) {
        double dx = at.getX() - npc.x();
        double dz = at.getZ() - npc.z();
        double distance = Math.sqrt(dx * dx + dz * dz);
        if (npc.recovering(ticks) || distance < 0.0001D) {
            npc.steer(0, 0);
            moveSafely(npc, npc.velocityX(), npc.verticalStep(), npc.velocityZ());
            return;
        }

        npc.planMovement(ticks);
        boolean chasing = distance > REACH + 0.35D;
        double spacing = chasing ? 1.0D : (distance - npc.orbitRadius()) * 0.75D;
        double forward = switch (npc.footwork()) {
            case PRESS -> spacing + 0.31D;
            case RETREAT -> spacing - 0.47D;
            case STRAFE -> spacing;
        };
        forward = Math.max(-0.85D, Math.min(1.0D, forward));
        double strafe = npc.strafeDirection() * (chasing ? 0.18D : 0.86D);
        double speed = chasing || npc.footwork() == Npc.Footwork.PRESS ? PRESS_SPEED : WALK_SPEED;

        double nx = dx / distance;
        double nz = dz / distance;
        double moveX = (nx * forward - nz * strafe) * speed;
        double moveZ = (nz * forward + nx * strafe) * speed;
        double length = Math.max(1.0D, Math.hypot(forward, strafe));
        npc.steer(moveX / length, moveZ / length);
        if (distance <= REACH && npc.footwork() != Npc.Footwork.RETREAT
                && Math.abs(at.getY() - npc.groundY()) < 0.6D && ticks + 7 >= npc.nextAttackTick()
                && canOccupy(npc, npc.x(), npc.y() + 1.3D, npc.z())) {
            npc.tryJump(ticks);
        }
        double moveY = npc.verticalStep();
        moveSafely(npc, npc.velocityX(), moveY, npc.velocityZ());
    }

    private void moveSafely(Npc npc, double x, double y, double z) {
        if (!canOccupy(npc, npc.x() + x, npc.y() + y, npc.z() + z)) {
            if (x != 0 && canOccupy(npc, npc.x() + x, npc.y() + y, npc.z())) {
                z = 0;
            } else if (z != 0 && canOccupy(npc, npc.x(), npc.y() + y, npc.z() + z)) {
                x = 0;
            } else {
                x = 0;
                z = 0;
                if (!canOccupy(npc, npc.x(), npc.y() + y, npc.z())) {
                    y = 0;
                }
            }
        }
        move(npc, x, y, z);
    }

    private boolean canOccupy(Npc npc, double x, double y, double z) {
        if (plugin.platform().folia()) {
            // The packet entity is owned by the global tick, which cannot read terrain.
            return true;
        }
        var world = npc.world();
        for (double dx : new double[] {-0.28D, 0.28D}) {
            for (double dz : new double[] {-0.28D, 0.28D}) {
                Location feet = new Location(world, x + dx, y + 0.02D, z + dz);
                if (!world.isChunkLoaded(feet.getBlockX() >> 4, feet.getBlockZ() >> 4)
                        || !feet.getBlock().isPassable()
                        || !feet.add(0, 1.65D, 0).getBlock().isPassable()) {
                    return false;
                }
            }
        }
        return !new Location(world, x, npc.groundY() - 0.12D, z).getBlock().isPassable();
    }

    private void move(Npc npc, double dx, double dy, double dz) {
        double stepX = quantise(dx);
        double stepY = quantise(dy);
        double stepZ = quantise(dz);
        npc.position(npc.x() + stepX, npc.y() + stepY, npc.z() + stepZ);
        if (stepX == 0 && stepY == 0 && stepZ == 0) {
            return;
        }
        for (Player viewer : viewersOf(npc)) {
            protocol.move(viewer, npc, stepX, stepY, stepZ);
        }
    }

    private static double quantise(double blocks) {
        return Math.round(blocks * 4096.0D) / 4096.0D;
    }

    private void attack(Npc npc, Player target, Location at) {
        if (ticks < npc.nextAttackTick() || npc.recovering(ticks)) {
            return;
        }
        if (at.distance(npc.location()) > REACH) {
            return;
        }
        if (npc.airborne() && !npc.falling()) {
            return;
        }
        boolean critical = npc.falling();
        npc.swung(ticks, ATTACK_COOLDOWN_TICKS + ThreadLocalRandom.current().nextInt(7));
        for (Player viewer : viewersOf(npc)) {
            protocol.swing(viewer, npc);
        }
        // The one thing the manikin does to a player, and the only part of
        // this that has to be on the player's own thread.
        Location attackSpot = npc.location();
        plugin.platform().onEntity(target, () -> {
            Location current = target.getLocation();
            if (!npcs.containsKey(npc.uuid()) || target.isDead() || target.getGameMode() == GameMode.CREATIVE
                    || target.getGameMode() == GameMode.SPECTATOR
                    || !attackSpot.getWorld().equals(current.getWorld()) || current.distance(attackSpot) > REACH) {
                return;
            }
            if (!plugin.platform().folia()) {
                Location eye = attackSpot.clone().add(0, EYE_HEIGHT, 0);
                Vector sight = current.clone().add(0, 1.0D, 0).toVector().subtract(eye.toVector());
                if (sight.lengthSquared() > 1.0e-4D
                        && eye.getWorld().rayTraceBlocks(eye, sight, sight.length()) != null) {
                    return;
                }
            }
            if (critical) {
                playCriticalSound(target, attackSpot);
                target.spawnParticle(Particle.CRIT, current.clone().add(0, 1, 0), 8, 0.25D, 0.35D, 0.25D);
            } else {
                target.playSound(attackSpot, Sound.ENTITY_PLAYER_ATTACK_STRONG, SoundCategory.PLAYERS, 1.0F, 1.0F);
            }
            double health = target.getHealth() + target.getAbsorptionAmount();
            target.damage(critical ? ATTACK_DAMAGE * 1.5D : ATTACK_DAMAGE);
            if (!target.isDead() && target.getHealth() + target.getAbsorptionAmount() < health) {
                Vector push = current.toVector().subtract(attackSpot.toVector()).setY(0);
                if (push.lengthSquared() > 1.0e-4D) {
                    target.setVelocity(target.getVelocity().multiply(0.5D)
                            .add(push.normalize().multiply(0.28D)).setY(0.26D));
                }
            }
        });
    }

    private static void playCriticalSound(Player listener, Location source) {
        listener.playSound(source, Sound.ENTITY_PLAYER_ATTACK_CRIT, SoundCategory.PLAYERS, 1.0F, 1.0F);
    }

    private void broadcastLook(Npc npc) {
        for (Player viewer : viewersOf(npc)) {
            protocol.look(viewer, npc);
        }
    }

    private List<Player> viewersOf(Npc npc) {
        List<Player> players = new ArrayList<>(npc.viewers().size());
        for (UUID id : npc.viewers()) {
            Player viewer = Bukkit.getPlayer(id);
            if (viewer != null && viewer.isOnline()) {
                players.add(viewer);
            }
        }
        return players;
    }

    private void refreshViewers(Npc npc) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            Location at = positionOf(player);
            boolean shouldSee = at != null && npc.world().equals(at.getWorld())
                    && at.distanceSquared(npc.location()) <= VIEW_DISTANCE_SQUARED;
            boolean sees = npc.viewers().contains(player.getUniqueId());
            if (shouldSee && !sees) {
                npc.viewers().add(player.getUniqueId());
                protocol.spawn(player, npc, tabName(player, npc));
                protocol.equip(player, npc);
                protocol.look(player, npc);
            } else if (!shouldSee && sees) {
                npc.viewers().remove(player.getUniqueId());
                protocol.despawn(player, npc);
            }
        }
        npc.viewers().removeIf(id -> Bukkit.getPlayer(id) == null);
    }

    private String tabName(Player player, Npc npc) {
        return plugin.resourcePack().botPrefix(player) + npc.name();
    }

    public void refreshTab(Player player) {
        plugin.platform().onGlobal(() -> {
            for (Npc npc : npcs.values()) {
                if (npc.viewers().contains(player.getUniqueId())) {
                    protocol.tabName(player, npc, tabName(player, npc));
                }
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        clearOwned(id);
        for (Npc npc : npcs.values()) {
            npc.viewers().remove(id);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorldChange(PlayerChangedWorldEvent event) {
        clearOwned(event.getPlayer().getUniqueId());
        forget(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        clearOwned(event.getEntity().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        forget(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        forget(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Location to = event.getTo();
        if (to == null || to.getWorld() == null) {
            return;
        }
        if (!to.getWorld().equals(event.getFrom().getWorld())
                || event.getFrom().distanceSquared(to) > 16.0D) {
            if (!to.getWorld().equals(event.getFrom().getWorld())
                    || event.getFrom().distanceSquared(to) > TARGET_RANGE_SQUARED) {
                clearOwned(event.getPlayer().getUniqueId());
            }
            forget(event.getPlayer());
        }
    }

    private void forget(Player player) {
        UUID id = player.getUniqueId();
        for (Npc npc : npcs.values()) {
            npc.viewers().remove(id);
        }
    }

    private void handleUse(PacketEvent event) {
        if (event.isCancelled()) {
            return;
        }
        int entityId = event.getPacket().getIntegers().read(0);
        Npc npc = byEntityId(entityId);
        if (npc == null) {
            return;
        }

        String action = UseActions.of(event.getPacket());
        Player player = event.getPlayer();
        if (npc.owner() != null && !npc.owner().equals(player.getUniqueId())) {
            event.setCancelled(true);
            return;
        }

        // Onto the attacker's own thread, not the main one: everything either
        // branch touches is this player - a sound, their position, their
        // inventory screen - and on Folia the global region may touch none of
        // it.
        if ("ATTACK".equals(action)) {
            // Save the player's combat state with the attack packet. The
            // scheduled callback can run after the next movement packet
            // lands the player or changes their sprint state.
            Location from = player.getLocation();
            float charge = player.getAttackCooldown();
            boolean fallingAttack = charge > 0.9F && player.getFallDistance() > 0
                    && !player.isOnGround() && !player.isSprinting() && !player.isInWater()
                    && !player.isInsideVehicle() && !player.hasPotionEffect(PotionEffectType.BLINDNESS);
            plugin.platform().onEntity(player, () -> {
                if (!player.isOnline() || !player.getWorld().equals(from.getWorld())
                        || !plugin.platform().owns(from.getWorld(), from.getBlockX() >> 4, from.getBlockZ() >> 4)) {
                    return;
                }
                boolean critical = fallingAttack && !Tag.CLIMBABLE.isTagged(from.getBlock().getType());
                plugin.platform().onGlobal(() -> hit(npc, player, from, charge, critical));
            });
            return;
        }
        if (npc.owner() != null && player.isSneaking() && player.hasPermission("oculusai.npc")) {
            event.setCancelled(true);
            plugin.platform().onEntity(player, () -> new DummyMenu(plugin, player, npc.uuid()).open());
        }
    }

    private static Sound hitSound() {
        for (String name : new String[] {"ENTITY_PLAYER_HURT", "ENTITY_PLAYER_ATTACK_STRONG"}) {
            try {
                return Sound.valueOf(name);
            } catch (IllegalArgumentException ignored) {
            }
        }
        return Sound.values()[0];
    }

    private Npc byEntityId(int entityId) {
        for (Npc npc : npcs.values()) {
            if (npc.entityId() == entityId) {
                return npc;
            }
        }
        return null;
    }

    /** A blow landing on the manikin, from an attacker standing at
     *  {@code from}. Runs where the manikin is ticked. */
    private void hit(Npc npc, Player attacker, Location from, float charge, boolean critical) {
        if (npc.dying() || !npcs.containsKey(npc.uuid()) || !npc.world().equals(from.getWorld())
                || npc.location().distanceSquared(from) > 16.0D) {
            return;
        }
        Location impact = npc.location().add(0, 1, 0);
        plugin.platform().onEntity(attacker, () -> {
            if (critical) {
                // Vanilla locates the attack sound at the attacker. Keep the
                // critical particles on the dummy's hitbox.
                playCriticalSound(attacker, attacker.getLocation());
                attacker.spawnParticle(Particle.CRIT, impact, 12, 0.3D, 0.35D, 0.3D);
            } else {
                attacker.playSound(impact, hitSound(), 1.0F, 1.0F);
            }
        });
        for (Player viewer : viewersOf(npc)) {
            // Older clients can play a hurt sound from the hurt packet.
            // The attacker already gets the critical sound and particles.
            if (critical && viewer.getUniqueId().equals(attacker.getUniqueId())) {
                continue;
            }
            protocol.hurt(viewer, npc);
        }

        double dx = npc.x() - from.getX();
        double dz = npc.z() - from.getZ();
        double flat = Math.sqrt(dx * dx + dz * dz);
        if (npc.owner() != null && !npc.options().stationary() && flat > 0.0001D) {
            npc.knockBack(dx / flat * KNOCKBACK, dz / flat * KNOCKBACK, ticks);
        }

        if (npc.options().invulnerable()) {
            return;
        }
        double multiplier = (0.2D + charge * charge * 0.8D) * (critical ? 1.5D : 1.0D);
        npc.health(npc.health() - HIT_DAMAGE * multiplier);
        if (npc.health() > 0) {
            return;
        }
        npc.deathTick(ticks);
        for (Player viewer : viewersOf(npc)) {
            protocol.death(viewer, npc);
        }
        attacker.sendMessage(plugin.config().prefix()
                + plugin.lang().text("npc.killed", Map.of("value", npc.name())));
    }
}
