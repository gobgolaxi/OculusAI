package me.everyone.oculusai.npc;

import me.everyone.oculusai.core.Service;
import me.everyone.oculusai.core.threading.TickLoop;
import me.everyone.packetapi.PacketAPI;
import me.everyone.packetapi.event.ListenerPriority;
import me.everyone.packetapi.event.PacketEvent;
import me.everyone.packetapi.event.PacketListener;
import me.everyone.packetapi.event.PacketListenerAbstract;
import me.everyone.packetapi.protocol.InboundPacketDecoder;
import me.everyone.packetapi.protocol.PacketType;
import me.everyone.packetapi.wrapper.GameModeType;
import me.everyone.packetapi.wrapper.PlayerInfoPackets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.ui.menu.tools.DummyMenu;
import me.everyone.oculusai.player.combat.EntityTracker;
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

    private static final int MAX_NPCS = 24;
    private static final int MAX_PER_OWNER = 3;
    private static final int VIEW_DISTANCE_SQUARED = 64 * 64;
    private static final int TARGET_RANGE_SQUARED = 48 * 48;

    private static final int ENTITY_ID_BASE = Integer.MAX_VALUE - 4096;

    private static final double WALK_SPEED = 0.22D;
    private static final double PRESS_SPEED = 0.275D;
    private static final double REACH = 3.05D;
    private static final long ATTACK_COOLDOWN_TICKS = 11L;
    private static final long HURT_COOLDOWN_TICKS = 10L;
    private static final double ATTACK_DAMAGE = 0.0D;
    private static final double HIT_DAMAGE = 6.0D;
    private static final double KNOCKBACK = 0.36D;
    private static final double STEP_HEIGHT = 1.05D;
    private static final long DEATH_LINGER_TICKS = 20L;
    private static final double EYE_HEIGHT = 1.62D;
    private static final long SAMPLE_MAX_AGE_MS = 1_000L;

    private final OculusAI plugin;
    private final Map<UUID, Npc> npcs = new ConcurrentHashMap<>();
    private final Map<UUID, NpcHologram> holograms = new ConcurrentHashMap<>();
    private final java.util.Set<UUID> zeroDamageTargets = ConcurrentHashMap.newKeySet();
    private static final String HIDE_NAMETAG_TEAM = "oculus_npc_nt";
    private final AtomicInteger ids = new AtomicInteger(ENTITY_ID_BASE);
    private final AtomicInteger names = new AtomicInteger();

    private NpcProtocol protocol;
    private PacketListener listener;
    private TickLoop.Handle task;
    private long ticks;

    public Npcs(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        protocol = new NpcPackets();
        plugin.getServer().getPluginManager().registerEvents(this, plugin);

        listener = new PacketListenerAbstract(
                ListenerPriority.HIGHEST,
                PacketType.PLAY_CLIENT_USE_ENTITY,
                PacketType.PLAY_CLIENT_ATTACK
        ) {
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
        PacketAPI.get().addListener(listener);

        task = plugin.ticks().every(1L, this::tick);
    }

    public boolean supported() {
        return true;
    }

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
        if (listener != null && PacketAPI.isInitialized()) {
            PacketAPI.get().removeListener(listener);
            listener = null;
        }
        clearAll();
    }

    public int spawn(Player owner, int count, NpcOptions options) {
        if (!supported() || owner == null || !owner.isOnline()) {
            return 0;
        }
        int active = sparringCount();
        int owned = ownedCount(owner.getUniqueId());
        int allowed = Math.min(Math.max(1, count),
                Math.min(MAX_NPCS - active, MAX_PER_OWNER - owned));
        if (allowed <= 0) {
            return 0;
        }

        for (int i = 0; i < allowed; i++) {
            Location ownerLoc = owner.getLocation();
            Vector forward = ownerLoc.getDirection().setY(0);
            if (forward.lengthSquared() < 1.0e-4D) {
                double rad = Math.toRadians(ownerLoc.getYaw());
                forward = new Vector(-Math.sin(rad), 0.0D, Math.cos(rad));
            } else {
                forward.normalize();
            }
            Location spot = ownerLoc.clone().add(forward.multiply(1.5D));
            double floor = findFloorY(spot.getWorld(), spot.getX(), spot.getY() + 1.0D, spot.getZ(), spot.getY());
            if (Double.isFinite(floor) && Math.abs(floor - ownerLoc.getY()) <= 3.0D) {
                spot.setY(floor);
            }
            spot.setYaw(ownerLoc.getYaw() + 180.0F);
            spot.setPitch(0.0F);

            UUID uuid = UUID.randomUUID();
            String name = "Dummy" + names.incrementAndGet();
            Npc npc = new Npc(ids.decrementAndGet(), uuid, name,
                    profileFor(owner, uuid, name), owner.getUniqueId(), spot, options);
            npcs.put(uuid, npc);
            ensureHologram(npc);
            refreshViewers(npc);
        }
        return allowed;
    }

    public void spawnStation(Location location, String name) {
        UUID uuid = UUID.randomUUID();
        Npc npc = new Npc(ids.decrementAndGet(), uuid, name,
                new PlayerInfoPackets.ProfileEntry(uuid, name), null, location,
                new NpcOptions(-1, true, true));
        npcs.put(uuid, npc);
        ensureHologram(npc);
    }

    public boolean hasOwned(UUID owner) {
        return ownedCount(owner) > 0;
    }

    public int ownedCount(UUID owner) {
        if (owner == null) {
            return 0;
        }
        int total = 0;
        for (Npc npc : npcs.values()) {
            if (owner.equals(npc.owner())) {
                total++;
            }
        }
        return total;
    }

    public void clearOwned(UUID owner) {
        clearOwned(owner, () -> {});
    }

    public void clearOwned(UUID owner, Runnable afterClear) {
        Runnable task = () -> {
            for (Npc npc : new ArrayList<>(npcs.values())) {
                if (owner.equals(npc.owner())) {
                    remove(npc.uuid());
                }
            }
            afterClear.run();
        };
        if (plugin.platform().folia()) {
            plugin.platform().onGlobal(task);
        } else {
            task.run();
        }
    }

    private PlayerInfoPackets.ProfileEntry profileFor(Player owner, UUID uuid, String name) {
        String texture = null;
        String signature = null;
        try {
            var playerProfile = owner.getPlayerProfile();
            for (var prop : playerProfile.getProperties()) {
                if ("textures".equals(prop.getName())) {
                    texture = prop.getValue();
                    signature = prop.getSignature();
                    break;
                }
            }
        } catch (Throwable ignored) {
        }
        return new PlayerInfoPackets.ProfileEntry(
                uuid, name, texture, signature, GameModeType.SURVIVAL, 0, true, name, -1);
    }

    public void clearAll() {
        for (Npc npc : new ArrayList<>(npcs.values())) {
            destroy(npc);
        }
        npcs.clear();
    }

    public void clearSparringNpcs() {
        for (Npc npc : npcs.values()) {
            if (npc.owner() != null) {
                remove(npc.uuid());
            }
        }
    }

    public void remove(UUID id) {
        Npc npc = npcs.remove(id);
        if (npc != null) {
            destroy(npc);
        }
    }

    private void destroy(Npc npc) {
        NpcHologram holo = holograms.remove(npc.uuid());
        if (holo != null) {
            holo.remove();
        }
        unhideNametag(npc);
        for (UUID viewerId : new ArrayList<>(npc.viewers())) {
            Player viewer = Bukkit.getPlayer(viewerId);
            if (viewer != null) {
                protocol.despawn(viewer, npc);
            }
        }
        npc.viewers().clear();
        plugin.tracker().forget(npc.entityId());
    }

    private String hologramText(Npc npc) {
        var theme = plugin.theme() == null ? null : plugin.theme().current();
        String from = theme == null ? "#3983FF" : theme.primary();
        String to = theme == null ? "#45DAFF" : theme.secondary();
        boolean moving = !npc.options().stationary() && npc.isMoving();
        String state = moving ? "Двигается" : "Стоит";
        return me.everyone.oculusai.core.text.Msg.parse(
                "<bold><gradient:" + from + ":" + to + ">OculusBot</gradient></bold> <gray>(" + state + ")</gray>");
    }

    private void ensureHologram(Npc npc) {
        if (plugin.platform().folia()) {
            return;
        }
        NpcHologram existing = holograms.get(npc.uuid());
        if (existing != null && existing.isValid()) {
            existing.updateText(hologramText(npc));
            existing.moveTo(npc.x(), npc.y(), npc.z());
            return;
        }
        NpcHologram created = NpcHologram.spawn(npc.location(), hologramText(npc));
        if (created != null) {
            holograms.put(npc.uuid(), created);
        }
    }

    private void hideNametag(Player viewer, Npc npc) {
        if (plugin.platform().folia() || viewer == null || npc == null) {
            return;
        }
        try {
            org.bukkit.scoreboard.Scoreboard board = viewer.getScoreboard();
            if (board == null) {
                var mgr = Bukkit.getScoreboardManager();
                if (mgr == null) return;
                board = mgr.getMainScoreboard();
            }
            org.bukkit.scoreboard.Team team = board.getTeam(HIDE_NAMETAG_TEAM);
            if (team == null) {
                team = board.registerNewTeam(HIDE_NAMETAG_TEAM);
            }
            team.setOption(org.bukkit.scoreboard.Team.Option.NAME_TAG_VISIBILITY,
                    org.bukkit.scoreboard.Team.OptionStatus.NEVER);
            team.setOption(org.bukkit.scoreboard.Team.Option.COLLISION_RULE,
                    org.bukkit.scoreboard.Team.OptionStatus.NEVER);
            if (!team.hasEntry(npc.name())) {
                team.addEntry(npc.name());
            }
        } catch (Throwable ignored) {
        }
    }

    private void unhideNametag(Npc npc) {
        if (plugin.platform().folia() || npc == null) {
            return;
        }
        try {
            var mgr = Bukkit.getScoreboardManager();
            if (mgr != null) {
                org.bukkit.scoreboard.Team mainTeam = mgr.getMainScoreboard().getTeam(HIDE_NAMETAG_TEAM);
                if (mainTeam != null) {
                    mainTeam.removeEntry(npc.name());
                }
            }
            for (UUID viewerId : npc.viewers()) {
                Player viewer = Bukkit.getPlayer(viewerId);
                if (viewer != null && viewer.getScoreboard() != null) {
                    org.bukkit.scoreboard.Team t = viewer.getScoreboard().getTeam(HIDE_NAMETAG_TEAM);
                    if (t != null) {
                        t.removeEntry(npc.name());
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    public int count() {
        return npcs.size();
    }

    public int sparringCount() {
        return (int) npcs.values().stream().filter(npc -> npc.owner() != null).count();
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
            ensureHologram(npc);
        }
    }

    public UUID firstOwned(UUID owner) {
        if (owner == null) {
            return null;
        }
        for (Npc npc : npcs.values()) {
            if (owner.equals(npc.owner())) {
                return npc.uuid();
            }
        }
        return null;
    }

    public int setOwnedStationary(UUID owner, boolean stationary) {
        if (owner == null) {
            return 0;
        }
        int updated = 0;
        for (Npc npc : npcs.values()) {
            if (owner.equals(npc.owner())) {
                npc.applyOptions(npc.options().withStationary(stationary));
                if (stationary) {
                    npc.stopHorizontal();
                }
                ensureHologram(npc);
                updated++;
            }
        }
        return updated;
    }

    public int teleportOwned(UUID owner, Location to) {
        if (owner == null || to == null || to.getWorld() == null) {
            return 0;
        }
        int moved = 0;
        for (Npc npc : npcs.values()) {
            if (owner.equals(npc.owner()) && npc.world().equals(to.getWorld())) {
                double dx = to.getX() - npc.x();
                double dy = to.getY() - npc.y();
                double dz = to.getZ() - npc.z();
                npc.groundY(to.getY());
                npc.onGround(true);
                move(npc, dx, dy, dz);
                moved++;
            }
        }
        return moved;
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
            } else {
                if (npc.options().knockback()
                        && (npc.recovering(ticks) || !npc.onGround()
                                || Math.hypot(npc.velocityX(), npc.velocityZ()) > 0.003D)) {
                    moveWithPhysics(npc, npc.velocityX(), npc.velocityZ());
                    npc.applyDrag();
                } else {
                    if (npc.options().stationary()) {
                        npc.stopHorizontal();
                    }
                    double floor = findFloorY(npc.world(), npc.x(), npc.y(), npc.z(), npc.groundY());
                    double dy = npc.nextVerticalStep(floor);
                    if (Math.abs(dy) > 1.0e-4D) {
                        move(npc, 0.0D, dy, 0.0D);
                    }
                }
            }
            ensureHologram(npc);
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
        npc.rotation(npc.yaw() + bounded(yawStep * 0.65F, 22F),
                npc.pitch() + bounded(pitchStep * 0.65F, 14F));
        return Math.abs(yawStep) <= 32F && Math.abs(pitchStep) <= 25F;
    }

    private static float bounded(float value, float limit) {
        return Math.max(-limit, Math.min(limit, value));
    }

    private void step(Npc npc, Location at) {
        double dx = at.getX() - npc.x();
        double dz = at.getZ() - npc.z();
        double distance = Math.sqrt(dx * dx + dz * dz);
        if (npc.recovering(ticks) || distance < 0.0001D) {
            moveWithPhysics(npc, npc.velocityX(), npc.velocityZ());
            npc.applyDrag();
            return;
        }

        npc.planMovement(ticks);
        double preferredDistance = npc.options().distance();
        boolean chasing = distance > npc.orbitRadius() + 0.45D;
        double spacing = chasing ? 1.0D : (distance - npc.orbitRadius()) * 0.8D;
        double forward = switch (npc.footwork()) {
            case PRESS -> spacing + 0.30D;
            case RETREAT -> spacing - 0.42D;
            case STRAFE -> spacing;
        };
        forward = Math.max(-0.80D, Math.min(1.0D, forward));
        double strafe = npc.strafeDirection() * (chasing ? 0.14D : 0.78D);
        double baseSpeed = chasing || npc.footwork() == Npc.Footwork.PRESS ? PRESS_SPEED : WALK_SPEED;
        double speed = baseSpeed * npc.options().speed();

        double nx = dx / distance;
        double nz = dz / distance;
        double length = Math.max(1.0D, Math.hypot(forward, strafe));
        double targetVx = ((nx * forward - nz * strafe) / length) * speed;
        double targetVz = ((nz * forward + nx * strafe) / length) * speed;
        npc.steer(targetVx, targetVz);

        if (npc.options().jumping() && distance <= Math.max(REACH, preferredDistance) + 0.3D
                && npc.footwork() != Npc.Footwork.RETREAT
                && Math.abs(at.getY() - npc.y()) < 0.8D && ticks + 6 >= npc.nextAttackTick()
                && hasHeadroom(npc, npc.x(), npc.y() + 1.25D, npc.z())) {
            npc.tryJump(ticks);
        }
        moveWithPhysics(npc, npc.velocityX(), npc.velocityZ());
    }

    private void moveWithPhysics(Npc npc, double vx, double vz) {
        double curY = npc.y();

        double embeddedTop = embeddedFloorTop(npc.world(), npc.x(), curY, npc.z());
        double liftY = 0.0D;
        if (embeddedTop > curY + 0.01D && embeddedTop - curY <= STEP_HEIGHT
                && hasHeadroom(npc, npc.x(), embeddedTop, npc.z())) {
            liftY = embeddedTop - curY;
            curY = embeddedTop;
            npc.groundY(embeddedTop);
            npc.onGround(true);
        }

        double nx = npc.x() + vx;
        double nz = npc.z() + vz;
        double stepUp = 0.0D;

        boolean allowDrop = npc.recovering(ticks) || !npc.onGround();
        boolean blocked = false;
        if (canStandAt(npc, nx, curY, nz, allowDrop)) {

        } else if (canStandAt(npc, nx, curY + STEP_HEIGHT, nz, allowDrop)) {
            double newFloor = findFloorY(npc.world(), nx, curY + STEP_HEIGHT, nz, curY);
            if (newFloor - curY > 0.01D && newFloor - curY <= STEP_HEIGHT) {
                stepUp = newFloor - curY;
            } else {
                blocked = true;
            }
        } else if (Math.abs(vx) > 1.0e-4D && canStandAt(npc, npc.x() + vx, curY, npc.z(), allowDrop)) {
            vz = 0.0D;
            npc.velocityZ(0.0D);
            nx = npc.x() + vx;
            nz = npc.z();
            blocked = true;
        } else if (Math.abs(vz) > 1.0e-4D && canStandAt(npc, npc.x(), curY, npc.z() + vz, allowDrop)) {
            vx = 0.0D;
            npc.velocityX(0.0D);
            nx = npc.x();
            nz = npc.z() + vz;
            blocked = true;
        } else {
            vx = 0.0D;
            vz = 0.0D;
            npc.velocityX(0.0D);
            npc.velocityZ(0.0D);
            nx = npc.x();
            nz = npc.z();
            blocked = true;
        }

        if (blocked) {
            npc.flipStrafe(ticks);
        }

        double floor = findFloorY(npc.world(), nx, curY + stepUp, nz, npc.groundY());
        double dy;
        if (stepUp > 0.0D) {
            dy = liftY + stepUp;
            npc.groundY(floor);
            npc.onGround(true);
        } else if (liftY > 0.0D) {
            dy = liftY;
            npc.groundY(floor);
            npc.onGround(true);
        } else {
            dy = npc.nextVerticalStep(floor);
            if (dy > 0.0D && !hasHeadroom(npc, nx, curY + dy, nz)) {
                dy = 0.0D;
                npc.velocityY(0.0D);
            }
        }
        move(npc, nx - npc.x(), dy, nz - npc.z());
    }

    private double embeddedFloorTop(org.bukkit.World world, double x, double y, double z) {
        if (plugin.platform().folia() || world == null) {
            return y;
        }
        double highest = y;
        int by = (int) Math.floor(y + 0.05D);
        for (double dx : new double[] {-0.24D, 0.24D}) {
            for (double dz : new double[] {-0.24D, 0.24D}) {
                int bx = (int) Math.floor(x + dx);
                int bz = (int) Math.floor(z + dz);
                if (!world.isChunkLoaded(bx >> 4, bz >> 4)) {
                    continue;
                }
                var block = world.getBlockAt(bx, by, bz);
                if (!block.isPassable()) {
                    double top = block.getBoundingBox().getMaxY();
                    if (top > highest && top - y <= STEP_HEIGHT) {
                        highest = top;
                    }
                }
            }
        }
        return highest;
    }

    private boolean canStandAt(Npc npc, double x, double y, double z, boolean allowDrop) {
        if (plugin.platform().folia()) {
            return true;
        }
        var world = npc.world();
        for (double dx : new double[] {-0.28D, 0.28D}) {
            for (double dz : new double[] {-0.28D, 0.28D}) {
                int bx = (int) Math.floor(x + dx);
                int bz = (int) Math.floor(z + dz);
                if (!world.isChunkLoaded(bx >> 4, bz >> 4)) {
                    return false;
                }
                if (!isSpaceClear(world, x + dx, y + 0.05D, z + dz)
                        || !isSpaceClear(world, x + dx, y + 1.05D, z + dz)
                        || !isSpaceClear(world, x + dx, y + 1.72D, z + dz)) {
                    return false;
                }
            }
        }
        if (allowDrop) {
            return true;
        }
        double below = findFloorY(world, x, y, z, Double.NaN);
        return !Double.isNaN(below) && (y - below) <= 3.5D;
    }

    private boolean hasHeadroom(Npc npc, double x, double y, double z) {
        if (plugin.platform().folia()) {
            return true;
        }
        var world = npc.world();
        for (double dx : new double[] {-0.25D, 0.25D}) {
            for (double dz : new double[] {-0.25D, 0.25D}) {
                if (!isSpaceClear(world, x + dx, y + 1.75D, z + dz)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean isSpaceClear(org.bukkit.World world, double x, double y, double z) {
        var block = world.getBlockAt((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
        if (block.isPassable()) {
            return true;
        }
        var box = block.getBoundingBox();
        return y >= box.getMaxY() - 0.01D || y <= box.getMinY() + 0.01D;
    }

    private double findFloorY(org.bukkit.World world, double x, double y, double z, double fallback) {
        if (plugin.platform().folia() || world == null) {
            return fallback;
        }
        int startY = (int) Math.floor(y + 0.05D);
        double highest = Double.NEGATIVE_INFINITY;
        for (double dx : new double[] {-0.24D, 0.24D}) {
            for (double dz : new double[] {-0.24D, 0.24D}) {
                int bx = (int) Math.floor(x + dx);
                int bz = (int) Math.floor(z + dz);
                if (!world.isChunkLoaded(bx >> 4, bz >> 4)) {
                    continue;
                }
                for (int by = startY; by >= startY - 6; by--) {
                    var block = world.getBlockAt(bx, by, bz);
                    if (!block.isPassable()) {
                        double top = block.getBoundingBox().getMaxY();
                        if (top <= y + 0.55D && top > highest) {
                            highest = top;
                        }
                        break;
                    }
                }
            }
        }
        return highest > Double.NEGATIVE_INFINITY ? highest : fallback;
    }

    private void move(Npc npc, double dx, double dy, double dz) {
        double stepX = quantise(dx);
        double stepY = quantise(dy);
        double stepZ = quantise(dz);
        npc.position(npc.x() + stepX, npc.y() + stepY, npc.z() + stepZ);
        if (stepX == 0 && stepY == 0 && stepZ == 0) {
            return;
        }
        boolean useTeleport = Math.abs(stepX) >= 7.5D || Math.abs(stepY) >= 7.5D || Math.abs(stepZ) >= 7.5D
                || (ticks % 40L == 0L);
        for (Player viewer : viewersOf(npc)) {
            if (useTeleport) {
                protocol.teleport(viewer, npc);
            } else {
                protocol.move(viewer, npc, stepX, stepY, stepZ);
            }
        }
        NpcHologram holo = holograms.get(npc.uuid());
        if (holo != null) {
            holo.moveTo(npc.x(), npc.y(), npc.z());
        }
    }

    private static double quantise(double blocks) {
        return Math.round(blocks * 4096.0D) / 4096.0D;
    }

    private void attack(Npc npc, Player target, Location at) {
        if (!npc.options().attacking() || ticks < npc.nextAttackTick() || npc.recovering(ticks)) {
            return;
        }
        Location npcEye = npc.location().add(0.0D, EYE_HEIGHT, 0.0D);
        org.bukkit.util.BoundingBox targetBox = new org.bukkit.util.BoundingBox(
                at.getX() - 0.3D, at.getY(), at.getZ() - 0.3D,
                at.getX() + 0.3D, at.getY() + 1.8D, at.getZ() + 0.3D);
        if (!me.everyone.oculusai.player.combat.MeleeReach.withinReach(npcEye, targetBox)) {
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
            zeroDamageTargets.add(target.getUniqueId());
            try {
                target.damage(0.01D);
            } finally {
                zeroDamageTargets.remove(target.getUniqueId());
            }
            if (!target.isDead()) {
                Vector push = current.toVector().subtract(attackSpot.toVector()).setY(0);
                if (push.lengthSquared() > 1.0e-4D) {
                    double horiz = (critical || npc.footwork() == Npc.Footwork.PRESS) ? 0.46D : 0.38D;
                    double vert = target.isOnGround() ? 0.36D : Math.max(0.20D, target.getVelocity().getY() * 0.5D + 0.22D);
                    target.setVelocity(target.getVelocity().multiply(0.5D)
                            .add(push.normalize().multiply(horiz)).setY(vert));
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
                hideNametag(player, npc);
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

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onNpcZeroDamage(org.bukkit.event.entity.EntityDamageEvent event) {
        if (zeroDamageTargets.contains(event.getEntity().getUniqueId())) {
            event.setDamage(0.0D);
        }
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
        int entityId = InboundPacketDecoder.decodeEntityId(event.packet());
        Npc npc = byEntityId(entityId);
        if (npc == null) {
            return;
        }

        InboundPacketDecoder.InteractAction action = InboundPacketDecoder.decodeInteractAction(event.packet());
        Player player = event.player();
        if (player == null) {
            return;
        }
        if (npc.owner() != null && !npc.owner().equals(player.getUniqueId())) {
            event.setCancelled(true);
            return;
        }

        if (action == InboundPacketDecoder.InteractAction.ATTACK) {
            Location from = player.getLocation();
            float charge = player.getAttackCooldown();
            boolean sprinting = player.isSprinting();
            boolean fallingAttack = charge > 0.9F && player.getFallDistance() > 0
                    && !player.isOnGround() && !player.isInWater()
                    && !player.isInsideVehicle() && !player.hasPotionEffect(PotionEffectType.BLINDNESS);
            plugin.platform().onEntity(player, () -> {
                if (!player.isOnline() || !player.getWorld().equals(from.getWorld())
                        || !plugin.platform().owns(from.getWorld(), from.getBlockX() >> 4, from.getBlockZ() >> 4)) {
                    return;
                }
                boolean critical = fallingAttack && !Tag.CLIMBABLE.isTagged(from.getBlock().getType());
                boolean creative = player.getGameMode() == GameMode.CREATIVE;
                Location eye = player.getEyeLocation();
                plugin.platform().onGlobal(() -> hit(npc, player, from, eye, charge, critical, sprinting, creative));
            });
            return;
        }
        if (npc.owner() != null && player.isSneaking()
                && (player.isOp() || player.hasPermission("oculusai.npc") || player.hasPermission("oculusai.admin"))) {
            event.setCancelled(true);
            plugin.platform().onEntity(player, () -> new DummyMenu(plugin, player, npc.uuid()).open());
        }
    }

    private static Sound hitSound() {
        return me.everyone.oculusai.core.text.Sounds.firstOf(
                Sound.ENTITY_PLAYER_ATTACK_STRONG,
                "ENTITY_PLAYER_HURT", "ENTITY_PLAYER_ATTACK_STRONG");
    }

    private Npc byEntityId(int entityId) {
        for (Npc npc : npcs.values()) {
            if (npc.entityId() == entityId) {
                return npc;
            }
        }
        return null;
    }

    private void hit(Npc npc, Player attacker, Location from, Location eye, float charge,
                     boolean critical, boolean sprinting, boolean creative) {
        if (npc.dying() || !npcs.containsKey(npc.uuid()) || !npc.world().equals(from.getWorld())
                || !npc.world().equals(eye.getWorld()) || !npc.withinAttackReach(eye, creative)) {
            return;
        }
        if (!npc.canBeHurt(ticks, HURT_COOLDOWN_TICKS)) {
            return;
        }
        npc.markHurt(ticks);

        Location impact = npc.location().add(0, 1, 0);
        plugin.platform().onEntity(attacker, () -> {
            if (critical) {
                playCriticalSound(attacker, attacker.getLocation());
                attacker.spawnParticle(Particle.CRIT, impact, 12, 0.3D, 0.35D, 0.3D);
            } else {
                attacker.playSound(impact, hitSound(), 1.0F, 1.0F);
            }
        });
        for (Player viewer : viewersOf(npc)) {
            protocol.hurt(viewer, npc);
        }

        double dx = npc.x() - from.getX();
        double dz = npc.z() - from.getZ();
        double flat = Math.sqrt(dx * dx + dz * dz);
        if (npc.owner() != null && npc.options().knockback() && flat > 0.0001D) {
            double kb = sprinting ? KNOCKBACK * 1.35D : KNOCKBACK;
            npc.knockBack(dx / flat * kb, dz / flat * kb, ticks);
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
