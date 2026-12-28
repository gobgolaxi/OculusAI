package me.everyone.oculusai.check.punishment;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

final class FpvDroneAnimation {

    static final int DURATION = 64;
    static final int IMPACT_TICK = 38;
    static final int SPILL_START = 38;
    static final int SPILL_END = 46;

    private static final double START_DIST = 22.0D;
    private static final double START_HEIGHT = 9.0D;

    private static final Particle DUST = particle("DUST", "REDSTONE");
    private static final Particle SMOKE = particle("CAMPFIRE_COSY_SMOKE", "SMOKE_LARGE", "SMOKE");
    private static final Particle FLAME = particle("FLAME", "SMALL_FLAME", "SMOKE");
    private static final Particle EXPLOSION = particle("EXPLOSION_EMITTER", "EXPLOSION_HUGE", "EXPLOSION_LARGE");
    private static final Particle LAVA = particle("LAVA", "FLAME");
    private static final Particle CLOUD = particle("CLOUD", "SMOKE");

    private static final Color FIRE_ORANGE = Color.fromRGB(0xF97316);
    private static final Color FIRE_YELLOW = Color.fromRGB(0xFACC15);
    private static final Color BLAST_DARK = Color.fromRGB(0x27272A);

    private static final Map<UUID, DroneInstance> ACTIVE = new ConcurrentHashMap<>();
    private static final EntityType BLOCK_DISPLAY_TYPE = resolveBlockDisplayType();

    private FpvDroneAnimation() {
    }

    private static EntityType resolveBlockDisplayType() {
        try {
            return EntityType.valueOf("BLOCK_DISPLAY");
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
            look = new Vector(1.0D, 0.0D, 0.0D);
        } else {
            look.normalize();
        }
        Vector right = new Vector(-look.getZ(), 0.0D, look.getX()).normalize();

        Location targetPos = origin.clone().add(0.0D, 1.15D, 0.0D);
        Location startPos = origin.clone()
                .add(look.clone().multiply(START_DIST))
                .add(right.clone().multiply(3.5D))
                .add(0.0D, START_HEIGHT, 0.0D);

        DroneInstance drone = new DroneInstance(world, origin, startPos, targetPos, right);
        drone.spawn();
        ACTIVE.put(player.getUniqueId(), drone);

        play(world, origin, 0.8F, 1.35F, "ENTITY_BEE_LOOP", "ENTITY_BAT_TAKEOFF", "BLOCK_NOTE_BLOCK_HARP");
    }

    static void frame(Player player, int tick) {
        DroneInstance drone = ACTIVE.get(player.getUniqueId());
        if (drone == null || !player.isOnline()) {
            return;
        }
        World world = drone.world;

        if (tick < IMPACT_TICK) {
            double t = (double) tick / IMPACT_TICK;
            // Accelerating FPV dive with slight banking curve
            double ease = 0.25D * t + 0.75D * (t * t);
            double bank = Math.sin(t * Math.PI) * 2.4D * (1.0D - t);
            double arcY = Math.sin(t * Math.PI) * 1.4D * (1.0D - t);

            Location pos = lerp(drone.startPos, drone.targetPos, ease)
                    .add(drone.right.clone().multiply(bank))
                    .add(0.0D, arcY, 0.0D);

            Vector velDir = drone.targetPos.toVector().subtract(pos.toVector());
            if (velDir.lengthSquared() < 1.0E-4D) {
                velDir = drone.targetPos.toVector().subtract(drone.startPos.toVector());
            }
            velDir.normalize();
            float droneYaw = yawFromVector(velDir);

            drone.updateFlight(pos, velDir, droneYaw, tick);

            // Freeze player on the ground watching the incoming FPV drone
            player.setVelocity(new Vector(0.0D, 0.0D, 0.0D));
            Location watch = drone.playerOrigin.clone();
            Vector toDrone = pos.toVector().subtract(watch.toVector().add(new Vector(0.0D, 1.55D, 0.0D)));
            watch.setYaw(yawFromVector(toDrone));
            watch.setPitch(pitchFromVector(toDrone));
            player.teleport(watch);

            // Rising rotor buzz (Doppler-style pitch climb)
            if (tick % 3 == 0) {
                float pitch = Math.min(2.0F, 1.15F + (float) (0.85D * t));
                float vol = Math.min(1.0F, 0.45F + (float) (0.55D * t));
                play(world, pos, vol, pitch, "ENTITY_BEE_LOOP_AGGRESSIVE", "ENTITY_BEE_LOOP", "ENTITY_BAT_TAKEOFF");
            }
            if (tick % 2 == 0) {
                spawn(world, pos, 2, 0.08D, CLOUD);
            }
        } else if (tick == IMPACT_TICK) {
            drone.detonate();
            player.setVelocity(new Vector(0.0D, 0.55D, 0.0D));
        } else {
            player.setVelocity(new Vector(0.0D, 0.04D, 0.0D));
            drone.updateDebris(tick - IMPACT_TICK);
        }
    }

    static Vector spillVelocity() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        double angle = random.nextDouble(0.0D, Math.PI * 2.0D);
        double speed = random.nextDouble(0.45D, 0.95D);
        return new Vector(
                Math.cos(angle) * speed,
                random.nextDouble(0.42D, 0.85D),
                Math.sin(angle) * speed);
    }

    static void finish(World world, Location where, UUID uuid) {
        DroneInstance drone = ACTIVE.remove(uuid);
        if (drone != null) {
            spawn(drone.world, drone.targetPos, 16, 0.8D, SMOKE);
            drone.remove();
        } else if (world != null && where != null) {
            spawn(world, where.clone().add(0.0D, 1.0D, 0.0D), 12, 0.6D, SMOKE);
        }
    }

    static void cleanup(UUID uuid) {
        DroneInstance drone = ACTIVE.remove(uuid);
        if (drone != null) {
            drone.remove();
        }
    }

    private static Location lerp(Location a, Location b, double t) {
        double c = Math.max(0.0D, Math.min(1.0D, t));
        return new Location(
                a.getWorld(),
                a.getX() + (b.getX() - a.getX()) * c,
                a.getY() + (b.getY() - a.getY()) * c,
                a.getZ() + (b.getZ() - a.getZ()) * c);
    }

    private static float yawFromVector(Vector v) {
        return (float) Math.toDegrees(Math.atan2(-v.getX(), v.getZ()));
    }

    private static float pitchFromVector(Vector v) {
        double horiz = Math.sqrt(v.getX() * v.getX() + v.getZ() * v.getZ());
        return (float) -Math.toDegrees(Math.atan2(v.getY(), Math.max(1.0E-4D, horiz)));
    }

    static void spawn(World world, Location where, int count, double spread, Particle particle) {
        if (particle != null) {
            world.spawnParticle(particle, where, count, spread, spread * 0.7D, spread, 0.03D);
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

    private static Entity spawnDisplayBlock(World world, Location loc, Material mat,
                                            float sx, float sy, float sz) {
        if (BLOCK_DISPLAY_TYPE == null) {
            return null;
        }
        try {
            Entity entity = world.spawnEntity(loc, BLOCK_DISPLAY_TYPE);
            entity.setPersistent(false);
            entity.setInvulnerable(true);

            BlockData data = Bukkit.createBlockData(mat);
            Method setBlock = entity.getClass().getMethod("setBlock", BlockData.class);
            setBlock.invoke(entity, data);

            Class<?> vec3f = Class.forName("org.joml.Vector3f");
            Class<?> quatf = Class.forName("org.joml.Quaternionf");
            Class<?> transClass = Class.forName("org.bukkit.util.Transformation");

            Object translation = vec3f.getConstructor(float.class, float.class, float.class)
                    .newInstance(-sx * 0.5F, -sy * 0.5F, -sz * 0.5F);
            Object scale = vec3f.getConstructor(float.class, float.class, float.class)
                    .newInstance(sx, sy, sz);
            Object identity1 = quatf.getConstructor().newInstance();
            Object identity2 = quatf.getConstructor().newInstance();

            Constructor<?> transCtor = transClass.getConstructor(vec3f, quatf, vec3f, quatf);
            Object transformation = transCtor.newInstance(translation, identity1, scale, identity2);
            entity.getClass().getMethod("setTransformation", transClass).invoke(entity, transformation);

            Class<?> brightnessClass = Class.forName("org.bukkit.entity.Display$Brightness");
            Object fullBright = brightnessClass.getConstructor(int.class, int.class).newInstance(15, 15);
            entity.getClass().getMethod("setBrightness", brightnessClass).invoke(entity, fullBright);

            try {
                entity.getClass().getMethod("setTeleportDuration", int.class).invoke(entity, 1);
            } catch (NoSuchMethodException ignored) {
            }
            try {
                entity.getClass().getMethod("setViewRange", float.class).invoke(entity, 64.0F);
            } catch (NoSuchMethodException ignored) {
            }
            return entity;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static final class DronePart {
        final Entity entity;
        final double localF;
        final double localR;
        final double localY;
        final boolean rotor;
        // Debris physics after explosion
        Location debrisPos;
        Vector debrisVel;
        float debrisYaw;
        float spinRate;

        DronePart(Entity entity, double localF, double localR, double localY, boolean rotor) {
            this.entity = entity;
            this.localF = localF;
            this.localR = localR;
            this.localY = localY;
            this.rotor = rotor;
        }
    }

    private static final class DroneInstance {
        final World world;
        final Location playerOrigin;
        final Location startPos;
        final Location targetPos;
        final Vector right;
        final List<DronePart> parts = new ArrayList<>();
        ArmorStand labelStand;

        DroneInstance(World world, Location playerOrigin, Location startPos,
                      Location targetPos, Vector right) {
            this.world = world;
            this.playerOrigin = playerOrigin;
            this.startPos = startPos;
            this.targetPos = targetPos;
            this.right = right;
        }

        void spawn() {
            if (BLOCK_DISPLAY_TYPE != null) {
                spawn3DDrone();
            } else {
                spawnLegacyDrone();
            }

            labelStand = (ArmorStand) world.spawnEntity(startPos.clone().add(0.0D, 0.55D, 0.0D), EntityType.ARMOR_STAND);
            labelStand.setVisible(false);
            labelStand.setGravity(false);
            labelStand.setMarker(true);
            labelStand.setInvulnerable(true);
            labelStand.setSilent(true);
            labelStand.setPersistent(false);
            labelStand.setCustomName("\u00A7c\u00A7lFPV \u00A7f\u00A7l\u0414\u0420\u041E\u041D");
            labelStand.setCustomNameVisible(true);
        }

        private void spawn3DDrone() {
            // Central carbon frame + top yellow LiPo battery
            addBox(0.0D, 0.0D, 0.0D, 0.44F, 0.14F, 0.68F, Material.BLACK_CONCRETE, false);
            addBox(-0.04D, 0.0D, 0.14D, 0.28F, 0.14F, 0.38F, Material.YELLOW_CONCRETE, false);
            // Front FPV camera lens
            addBox(0.36D, 0.0D, 0.04D, 0.18F, 0.16F, 0.14F, Material.LIGHT_BLUE_CONCRETE, false);
            // Underslung payload + red nose fuse
            addBox(0.02D, 0.0D, -0.18D, 0.22F, 0.22F, 0.56F, Material.GREEN_TERRACOTTA, false);
            addBox(0.34D, 0.0D, -0.18D, 0.16F, 0.16F, 0.14F, Material.REDSTONE_BLOCK, false);

            // 4 X-frame arms, motor pods, and rapidly spinning rotor blades
            double[][] corners = {
                    {0.44D, 0.48D},
                    {0.44D, -0.48D},
                    {-0.44D, 0.48D},
                    {-0.44D, -0.48D}
            };
            for (double[] c : corners) {
                double f = c[0];
                double r = c[1];
                // Arm strut
                addBox(f * 0.55D, r * 0.55D, 0.0D, 0.10F, 0.08F, 0.48F, Material.GRAY_CONCRETE, false);
                // Motor pod
                addBox(f, r, 0.06D, 0.14F, 0.14F, 0.14F, Material.IRON_BLOCK, false);
                // Spinning rotor blade
                addBox(f, r, 0.15D, 0.52F, 0.04F, 0.10F, Material.WHITE_STAINED_GLASS, true);
            }
        }

        private void spawnLegacyDrone() {
            addStand(0.0D, 0.0D, 0.0D, Material.BLACK_CONCRETE, false);
            addStand(0.4D, 0.4D, 0.0D, Material.IRON_BLOCK, true);
            addStand(0.4D, -0.4D, 0.0D, Material.IRON_BLOCK, true);
            addStand(-0.4D, 0.4D, 0.0D, Material.IRON_BLOCK, true);
            addStand(-0.4D, -0.4D, 0.0D, Material.IRON_BLOCK, true);
            addStand(0.0D, 0.0D, -0.2D, Material.TNT, false);
        }

        private void addBox(double lf, double lr, double ly,
                            float sx, float sy, float sz, Material mat, boolean rotor) {
            Entity e = spawnDisplayBlock(world, startPos, mat, sx, sy, sz);
            if (e != null) {
                parts.add(new DronePart(e, lf, lr, ly, rotor));
            }
        }

        private void addStand(double lf, double lr, double ly, Material mat, boolean rotor) {
            ArmorStand stand = (ArmorStand) world.spawnEntity(startPos, EntityType.ARMOR_STAND);
            stand.setVisible(false);
            stand.setGravity(false);
            stand.setMarker(false);
            stand.setSmall(true);
            stand.setInvulnerable(true);
            stand.setSilent(true);
            stand.setPersistent(false);
            EntityEquipment eq = stand.getEquipment();
            if (eq != null) {
                eq.setHelmet(new ItemStack(mat));
            }
            parts.add(new DronePart(stand, lf, lr, ly, rotor));
        }

        void updateFlight(Location center, Vector forward, float yaw, int tick) {
            Vector flatFwd = new Vector(forward.getX(), 0.0D, forward.getZ());
            if (flatFwd.lengthSquared() < 1.0E-4D) {
                flatFwd = new Vector(1.0D, 0.0D, 0.0D);
            } else {
                flatFwd.normalize();
            }
            Vector localRight = new Vector(-flatFwd.getZ(), 0.0D, flatFwd.getX()).normalize();

            for (DronePart p : parts) {
                if (!p.entity.isValid()) {
                    continue;
                }
                Location loc = center.clone()
                        .add(flatFwd.clone().multiply(p.localF))
                        .add(localRight.clone().multiply(p.localR))
                        .add(0.0D, p.localY, 0.0D);
                float partYaw = p.rotor ? (yaw + tick * 58.0F) % 360.0F : yaw;
                loc.setYaw(partYaw);
                loc.setPitch(0.0F);
                p.entity.teleport(loc);
            }
            if (labelStand != null && labelStand.isValid()) {
                labelStand.teleport(center.clone().add(0.0D, 0.55D, 0.0D));
            }
        }

        void detonate() {
            if (labelStand != null && labelStand.isValid()) {
                labelStand.remove();
            }

            // Massive explosion visuals & layered blast sound
            FpvDroneAnimation.spawn(world, targetPos, 2, 0.35D, EXPLOSION);
            FpvDroneAnimation.spawn(world, targetPos, 48, 0.85D, FLAME);
            FpvDroneAnimation.spawn(world, targetPos, 28, 0.75D, LAVA);
            FpvDroneAnimation.spawn(world, targetPos, 32, 0.95D, SMOKE);
            FpvDroneAnimation.spawn(world, targetPos, 24, 0.70D, CLOUD);

            play(world, targetPos, 1.3F, 0.75F, "ENTITY_GENERIC_EXPLODE", "ENTITY_DRAGON_FIREBALL_EXPLODE");
            play(world, targetPos, 1.0F, 1.15F, "ENTITY_FIREWORK_ROCKET_LARGE_BLAST", "ENTITY_LIGHTNING_BOLT_IMPACT");

            // Fiery shockwave ring
            if (DUST != null) {
                for (int i = 0; i < 32; i++) {
                    double a = (2.0D * Math.PI * i) / 32.0D;
                    Location pt = targetPos.clone().add(Math.cos(a) * 1.9D, 0.0D, Math.sin(a) * 1.9D);
                    world.spawnParticle(DUST, pt, 1, 0.05D, 0.05D, 0.05D, 0.0D,
                            new Particle.DustOptions(i % 2 == 0 ? FIRE_ORANGE : FIRE_YELLOW, 1.8F));
                }
            }

            // Shatter every drone component outward with random radial + upward explosion velocity!
            ThreadLocalRandom rnd = ThreadLocalRandom.current();
            for (DronePart p : parts) {
                if (!p.entity.isValid()) {
                    continue;
                }
                double angle = rnd.nextDouble(0.0D, Math.PI * 2.0D);
                double horiz = rnd.nextDouble(0.28D, 0.72D);
                double up = rnd.nextDouble(0.32D, 0.78D);
                p.debrisPos = targetPos.clone().add(
                        rnd.nextDouble(-0.25D, 0.25D),
                        rnd.nextDouble(-0.15D, 0.25D),
                        rnd.nextDouble(-0.25D, 0.25D));
                p.debrisVel = new Vector(Math.cos(angle) * horiz, up, Math.sin(angle) * horiz);
                p.debrisYaw = rnd.nextFloat() * 360.0F;
                p.spinRate = (rnd.nextBoolean() ? 1.0F : -1.0F) * (18.0F + rnd.nextFloat() * 28.0F);
            }
        }

        void updateDebris(int sinceImpact) {
            double groundY = playerOrigin.getY() + 0.08D;
            for (DronePart p : parts) {
                if (!p.entity.isValid() || p.debrisPos == null || p.debrisVel == null) {
                    continue;
                }
                p.debrisVel.setY(p.debrisVel.getY() - 0.055D);
                p.debrisPos.add(p.debrisVel);

                if (p.debrisPos.getY() <= groundY) {
                    p.debrisPos.setY(groundY);
                    if (Math.abs(p.debrisVel.getY()) > 0.08D) {
                        p.debrisVel.setY(-p.debrisVel.getY() * 0.42D);
                    } else {
                        p.debrisVel.setY(0.0D);
                    }
                    p.debrisVel.setX(p.debrisVel.getX() * 0.72D);
                    p.debrisVel.setZ(p.debrisVel.getZ() * 0.72D);
                    p.spinRate *= 0.75F;
                } else {
                    p.debrisVel.multiply(0.97D);
                }

                p.debrisYaw = (p.debrisYaw + p.spinRate) % 360.0F;
                p.debrisPos.setYaw(p.debrisYaw);
                p.debrisPos.setPitch(0.0F);
                p.entity.teleport(p.debrisPos);

                // Burning debris trails while flying
                if (sinceImpact <= 16 && sinceImpact % 2 == 0) {
                    FpvDroneAnimation.spawn(world, p.debrisPos, 1, 0.06D,
                            sinceImpact <= 8 ? FLAME : SMOKE);
                }
            }

            // Expanding shockwave + rising dark smoke plume at crater
            if (sinceImpact <= 12 && DUST != null) {
                double radius = 1.9D + sinceImpact * 0.35D;
                for (int i = 0; i < 16; i++) {
                    double a = (2.0D * Math.PI * i) / 16.0D + sinceImpact * 0.15D;
                    Location pt = targetPos.clone().add(Math.cos(a) * radius, -0.7D, Math.sin(a) * radius);
                    world.spawnParticle(DUST, pt, 1, 0.0D, 0.0D, 0.0D, 0.0D,
                            new Particle.DustOptions(sinceImpact < 5 ? FIRE_ORANGE : BLAST_DARK, 1.5F));
                }
            }
            if (sinceImpact % 3 == 0) {
                FpvDroneAnimation.spawn(world, targetPos.clone().add(0.0D, sinceImpact * 0.08D, 0.0D),
                        4, 0.45D, SMOKE);
            }
        }

        void remove() {
            for (DronePart p : parts) {
                if (p.entity.isValid()) {
                    p.entity.remove();
                }
            }
            parts.clear();
            if (labelStand != null && labelStand.isValid()) {
                labelStand.remove();
            }
        }
    }
}
