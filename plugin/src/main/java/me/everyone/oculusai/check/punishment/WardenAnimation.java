package me.everyone.oculusai.check.punishment;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import me.everyone.packetapi.PacketAPI;
import me.everyone.packetapi.PacketManager;
import me.everyone.packetapi.packet.PacketContainer;
import me.everyone.packetapi.wrapper.EntityDataEntry;
import me.everyone.packetapi.wrapper.EntityPose;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

final class WardenAnimation {

    private static final int EMERGE_END = 55;
    private static final int HIT_TICK = 64;
    private static final int DIG_TICK = HIT_TICK + 4;
    static final int DURATION = HIT_TICK + 12;
    private static final byte WARDEN_ATTACK_EVENT = 4;
    static final int SPILL_START = HIT_TICK;
    static final int SPILL_END = DURATION;

    private static final double FRONT_DIST = 2.1D;
    private static final double VIEW_RANGE_SQ = 64.0D * 64.0D;
    private static final AtomicInteger NEXT_ID = new AtomicInteger(1_850_000_000);

    private static final Particle DUST = particle("DUST", "REDSTONE");
    private static final Particle SCULK_SOUL = particle("SCULK_SOUL", "SOUL_FIRE_FLAME", "SOUL", "SMOKE");
    private static final Particle SCULK_POP = particle("SCULK_CHARGE_POP", "SOUL", "CRIT_MAGIC", "CRIT");
    private static final Particle CLOUD = particle("CLOUD", "SMOKE");
    private static final Particle PORTAL = particle("REVERSE_PORTAL", "PORTAL", "SMOKE");

    private static final Color SCULK_TEAL = Color.fromRGB(0x0D9488);
    private static final Color SCULK_CYAN = Color.fromRGB(0x22D3EE);
    private static final Color SCULK_DARK = Color.fromRGB(0x0B132B);

    private static final EntityType WARDEN_TYPE = resolveType("WARDEN");
    private static final Map<UUID, WardenInstance> ACTIVE = new ConcurrentHashMap<>();

    private WardenAnimation() {
    }

    private static EntityType resolveType(String name) {
        try {
            return EntityType.valueOf(name);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    static void start(Player player) {
        cleanup(player.getUniqueId());
        Location origin = player.getLocation().clone();
        World world = origin.getWorld();
        if (world == null) {
            return;
        }

        Vector look = origin.getDirection().setY(0.0D);
        if (look.lengthSquared() < 1.0E-4D) {
            look = new Vector(0.0D, 0.0D, 1.0D);
        } else {
            look.normalize();
        }

        Location pitCenter = origin.clone().add(look.clone().multiply(FRONT_DIST));
        pitCenter.setY(origin.getY());
        float wardenYaw = yawFromVector(look.clone().multiply(-1.0D));
        pitCenter.setYaw(wardenYaw);
        pitCenter.setPitch(0.0F);

        int entityId = NEXT_ID.incrementAndGet();
        List<Player> viewers = collectViewers(world, pitCenter, player);
        WardenInstance inst = new WardenInstance(world, origin, pitCenter, look, wardenYaw, entityId, viewers);
        inst.spawnPacketWarden();
        ACTIVE.put(player.getUniqueId(), inst);

        play(world, pitCenter, 1.2F, 0.9F, "ENTITY_WARDEN_EMERGE", "ENTITY_WITHER_SPAWN");
        play(world, pitCenter, 0.95F, 0.8F, "BLOCK_SCULK_SHRIEKER_SHRIEK", "BLOCK_END_PORTAL_SPAWN");
        sculkRing(world, pitCenter.clone().add(0.0D, 0.12D, 0.0D), 1.8D, 0.0D, 24, SCULK_CYAN, 1.3F);
    }

    static void frame(Player player, int tick) {
        WardenInstance inst = ACTIVE.get(player.getUniqueId());
        if (inst == null || !player.isOnline() || !inst.world.equals(player.getWorld())) {
            return;
        }
        World world = inst.world;
        if (tick < HIT_TICK) {
            player.setVelocity(new Vector());
            double progress = Math.min(1.0D, (double) tick / EMERGE_END);
            Location watch = inst.playerOrigin.clone();
            Vector toWarden = inst.pitCenter.clone().add(0.0D, 0.6D + 1.6D * progress, 0.0D).toVector()
                    .subtract(watch.toVector().add(new Vector(0.0D, 1.55D, 0.0D)));
            watch.setYaw(yawFromVector(toWarden));
            watch.setPitch(pitchFromVector(toWarden));
            player.teleport(watch);
        }

        if (tick <= EMERGE_END) {
            double turn = tick * 0.25D;
            sculkRing(world, inst.pitCenter.clone().add(0.0D, 0.12D, 0.0D), 1.5D, turn, 16, SCULK_TEAL, 1.2F);
            if (tick % 3 == 0) {
                spawn(world, inst.pitCenter.clone().add(0.0D, 0.3D, 0.0D), 6, 0.6D, SCULK_SOUL);
                spawn(world, inst.pitCenter.clone().add(0.0D, 0.2D, 0.0D), 5, 0.5D, CLOUD);
            }
            if (tick % 10 == 0) {
                play(world, inst.pitCenter, 0.85F, 0.75F, "BLOCK_SCULK_BREAK", "BLOCK_GRAVEL_BREAK");
            }
        } else {
            if (tick == EMERGE_END + 1) {
                inst.sendPose(EntityPose.ROARING);
                play(world, inst.pitCenter, 1.3F, 0.9F, "ENTITY_WARDEN_ROAR", "ENTITY_RAVAGER_ROAR");
            } else if (tick >= HIT_TICK) {
                if (tick == HIT_TICK) {
                    inst.sendPose(EntityPose.STANDING);
                    inst.sendAttack();
                    Location impact = player.getLocation().add(0.0D, 1.0D, 0.0D);
                    sculkRing(world, impact, 1.15D, 0.0D, 18, SCULK_CYAN, 1.2F);
                    spawn(world, impact, 10, 0.45D, SCULK_POP);
                    spawn(world, impact, 6, 0.35D, PORTAL);
                    play(world, impact, 1.3F, 0.85F, "ENTITY_WARDEN_ATTACK_IMPACT", "ENTITY_PLAYER_ATTACK_KNOCKBACK");
                } else if (tick == DIG_TICK) {
                    inst.sendPose(EntityPose.DIGGING);
                    play(world, inst.pitCenter, 1.25F, 0.85F, "ENTITY_WARDEN_DIG", "ENTITY_WITHER_DEATH");
                }
                double progress = Math.min(1.0D, (double) (tick - HIT_TICK) / (DURATION - HIT_TICK));
                double eased = progress * progress;
                Location dragged = inst.playerOrigin.clone();
                dragged.setX(inst.playerOrigin.getX() + (inst.pitCenter.getX() - inst.playerOrigin.getX()) * 0.55D * progress);
                dragged.setZ(inst.playerOrigin.getZ() + (inst.pitCenter.getZ() - inst.playerOrigin.getZ()) * 0.55D * progress);
                dragged.setY(inst.playerOrigin.getY() - 2.8D * eased);
                Vector toWarden = inst.pitCenter.clone().add(0.0D, Math.max(0.2D, 1.8D * (1.0D - progress)), 0.0D).toVector()
                        .subtract(dragged.toVector().add(new Vector(0.0D, 1.4D, 0.0D)));
                dragged.setYaw(yawFromVector(toWarden));
                dragged.setPitch(pitchFromVector(toWarden));
                player.setVelocity(new Vector());
                player.setFallDistance(0.0F);
                player.teleport(dragged);

                double radius = Math.max(0.35D, 1.65D * (1.0D - eased * 0.7D));
                sculkRing(world, inst.pitCenter.clone().add(0.0D, 0.15D, 0.0D), radius, -tick * 0.45D, 16, SCULK_DARK, 1.35F);
                if (tick % 2 == 0) {
                    spawn(world, inst.pitCenter.clone().add(0.0D, 0.25D, 0.0D), 8, 0.55D, SCULK_SOUL);
                    spawn(world, inst.pitCenter.clone().add(0.0D, 0.2D, 0.0D), 5, 0.45D, CLOUD);
                }
            }
        }
    }

    static Vector spillVelocity() {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        double a = rnd.nextDouble(0.0D, Math.PI * 2.0D);
        double spd = rnd.nextDouble(0.35D, 0.68D);
        return new Vector(Math.cos(a) * spd, rnd.nextDouble(0.38D, 0.75D), Math.sin(a) * spd);
    }

    static void finish(World world, Location where, UUID uuid) {
        WardenInstance inst = ACTIVE.remove(uuid);
        Location burst = inst != null ? inst.pitCenter.clone().add(0.0D, 0.4D, 0.0D)
                : (where != null ? where.clone().add(0.0D, 0.6D, 0.0D) : null);
        World w = inst != null ? inst.world : world;
        if (w != null && burst != null) {
            spawn(w, burst, 28, 0.8D, SCULK_SOUL);
            spawn(w, burst, 18, 0.65D, CLOUD);
            sculkRing(w, burst, 2.2D, 0.0D, 28, SCULK_CYAN, 1.35F);
            play(w, burst, 1.0F, 0.65F, "ENTITY_WARDEN_SONIC_BOOM", "BLOCK_SCULK_SHRIEKER_SHRIEK");
        }
        if (inst != null) {
            inst.destroy();
        }
    }

    static void cleanup(UUID uuid) {
        WardenInstance inst = ACTIVE.remove(uuid);
        if (inst != null) {
            inst.destroy();
        }
    }

    private static List<Player> collectViewers(World world, Location center, Player target) {
        List<Player> list = new ArrayList<>();
        for (Player p : world.getPlayers()) {
            if (p.isOnline() && p.getLocation().distanceSquared(center) <= VIEW_RANGE_SQ) {
                list.add(p);
            }
        }
        if (target.isOnline() && !list.contains(target)) {
            list.add(target);
        }
        return list;
    }

    private static float yawFromVector(Vector v) {
        return (float) Math.toDegrees(Math.atan2(-v.getX(), v.getZ()));
    }

    private static float pitchFromVector(Vector v) {
        double horiz = Math.sqrt(v.getX() * v.getX() + v.getZ() * v.getZ());
        return (float) -Math.toDegrees(Math.atan2(v.getY(), Math.max(1.0E-4D, horiz)));
    }

    private static void sculkRing(World world, Location center, double radius, double turn,
                                  int points, Color color, float size) {
        if (DUST == null) {
            return;
        }
        double step = 2.0D * Math.PI / points;
        Particle.DustOptions opts = new Particle.DustOptions(color, size);
        for (int i = 0; i < points; i++) {
            double a = turn + i * step;
            world.spawnParticle(DUST,
                    center.getX() + Math.cos(a) * radius,
                    center.getY(),
                    center.getZ() + Math.sin(a) * radius,
                    1, 0.0D, 0.0D, 0.0D, 0.0D, opts);
        }
    }

    private static void spawn(World world, Location where, int count, double spread, Particle particle) {
        if (particle != null) {
            world.spawnParticle(particle, where, count, spread, spread * 0.6D, spread, 0.03D);
        }
    }

    private static void play(World world, Location where, float volume, float pitch, String... names) {
        for (String name : names) {
            try {
                world.playSound(where, Sound.valueOf(name), volume, pitch);
                return;
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    private static Particle particle(String... names) {
        for (String name : names) {
            try {
                return Particle.valueOf(name);
            } catch (IllegalArgumentException ignored) {
            }
        }
        return null;
    }

    private static final class WardenInstance {
        final World world;
        final Location playerOrigin;
        final Location pitCenter;
        final Vector look;
        final float wardenYaw;
        final int entityId;
        final List<Player> viewers;
        boolean spawned;
        boolean packetFailureLogged;

        WardenInstance(World world, Location playerOrigin, Location pitCenter,
                       Vector look, float wardenYaw, int entityId, List<Player> viewers) {
            this.world = world;
            this.playerOrigin = playerOrigin;
            this.pitCenter = pitCenter;
            this.look = look;
            this.wardenYaw = wardenYaw;
            this.entityId = entityId;
            this.viewers = viewers;
        }

        void spawnPacketWarden() {
            if (WARDEN_TYPE == null || !PacketAPI.isInitialized()) {
                return;
            }
            try {
                PacketManager api = PacketAPI.get();
                PacketContainer spawnPkt = api.packets().spawnEntity(entityId, UUID.randomUUID(), WARDEN_TYPE, pitCenter);
                spawned = true;
                broadcast(api, spawnPkt);
                broadcast(api, api.packets().entityMetadata(entityId, EntityDataEntry.ofPose(6, EntityPose.EMERGING)));
                broadcast(api, api.packets().entityHeadRotation(entityId, wardenYaw));
            } catch (Throwable failure) {
                logPacketFailure(failure);
            }
        }

        void sendPose(EntityPose pose) {
            if (!spawned || !PacketAPI.isInitialized()) {
                return;
            }
            try {
                PacketManager api = PacketAPI.get();
                broadcast(api, api.packets().entityMetadata(entityId, EntityDataEntry.ofPose(6, pose)));
            } catch (Throwable ignored) {
            }
        }

        void sendAttack() {
            if (!spawned || !PacketAPI.isInitialized()) {
                return;
            }
            try {
                PacketManager api = PacketAPI.get();
                broadcast(api, api.packets().entityStatus(entityId, WARDEN_ATTACK_EVENT));
            } catch (Throwable ignored) {
            }
        }

        void destroy() {
            if (!spawned || !PacketAPI.isInitialized()) {
                return;
            }
            spawned = false;
            try {
                PacketManager api = PacketAPI.get();
                broadcast(api, api.packets().destroyEntities(entityId));
            } catch (Throwable ignored) {
            }
        }

        private void broadcast(PacketManager api, PacketContainer packet) {
            for (Player viewer : viewers) {
                if (!viewer.isOnline()) {
                    continue;
                }
                try {
                    api.sendPacketSilently(viewer, packet);
                } catch (Throwable failure) {
                    logPacketFailure(failure);
                }
            }
        }

        private void logPacketFailure(Throwable failure) {
            if (!packetFailureLogged) {
                packetFailureLogged = true;
                Bukkit.getLogger().log(Level.WARNING, "[OculusAI] Warden animation packet failed", failure);
            }
        }
    }
}
