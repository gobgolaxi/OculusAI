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

final class TckBusAnimation {

    static final int DURATION = 90;
    static final int ARRIVE_END = 30;
    static final int DOOR_OPEN_END = 35;
    static final int BOARD_END = 40;
    static final int SPILL_START = 40;
    static final int SPILL_END = 52;
    static final int DOOR_CLOSE_END = 56;

    private static final double ARRIVE_DIST = 14.0D;
    private static final double DEPART_DIST = 18.0D;
    private static final double SIDE_OFFSET = 2.4D;

    private static final Particle DUST = particle("DUST", "REDSTONE");
    private static final Particle SMOKE = particle("CAMPFIRE_COSY_SMOKE", "SMOKE_LARGE", "SMOKE");
    private static final Particle CLOUD = particle("CLOUD", "SMOKE");

    private static final Color HEADLIGHT = Color.fromRGB(0xFEF08A);
    private static final Color BEACON_BLUE = Color.fromRGB(0x2563EB);
    private static final Color BEACON_WHITE = Color.fromRGB(0xF8FAFC);

    private static final Map<UUID, BusInstance> ACTIVE = new ConcurrentHashMap<>();

    // Reflective BlockDisplay support (1.19.4+ / 1.21.11 / 26.2) with automatic 1.16.5 fallback
    private static final EntityType BLOCK_DISPLAY_TYPE = resolveBlockDisplayType();

    private TckBusAnimation() {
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
        // Bus drives left-to-right across the player's field of view
        Vector forward = new Vector(-look.getZ(), 0.0D, look.getX()).normalize();
        // Door faces the player (-look)
        Vector doorSide = look.clone().multiply(-1.0D).normalize();

        Location stopCenter = origin.clone().add(look.clone().multiply(SIDE_OFFSET));
        stopCenter.setY(origin.getY());
        float busYaw = yawFromVector(forward);

        BusInstance bus = new BusInstance(world, origin, stopCenter, forward, doorSide, busYaw);
        bus.spawn();
        ACTIVE.put(player.getUniqueId(), bus);

        play(world, stopCenter, 0.95F, 0.75F, "ENTITY_MINECART_RIDING", "BLOCK_PISTON_EXTEND");
    }

    static void frame(Player player, int tick) {
        BusInstance bus = ACTIVE.get(player.getUniqueId());
        if (bus == null || !player.isOnline()) {
            return;
        }
        World world = bus.world;
        player.setVelocity(new Vector(0.0D, 0.0D, 0.0D));

        double along;
        double doorOpen;

        if (tick <= ARRIVE_END) {
            double t = (double) tick / ARRIVE_END;
            double eased = 1.0D - Math.pow(1.0D - t, 3.0D);
            along = -ARRIVE_DIST * (1.0D - eased);
            doorOpen = 0.0D;

            Location watch = bus.playerOrigin.clone();
            Vector toBus = bus.posAt(along).add(0.0D, 1.0D, 0.0D).toVector()
                    .subtract(watch.toVector().add(new Vector(0.0D, 1.5D, 0.0D)));
            watch.setYaw(yawFromVector(toBus));
            watch.setPitch(6.0F);
            player.teleport(watch);

            if (tick % 6 == 0) {
                play(world, bus.posAt(along), 0.8F, 0.85F, "ENTITY_MINECART_RIDING", "BLOCK_PISTON_EXTEND");
            }
            if (tick == ARRIVE_END - 2) {
                play(world, bus.stopCenter, 0.9F, 1.45F, "ENTITY_IRON_GOLEM_HURT", "BLOCK_ANVIL_LAND");
                spawn(world, bus.posAt(along).add(0.0D, 0.15D, 0.0D), 14, 0.6D, CLOUD);
            }
        } else if (tick <= DOOR_OPEN_END) {
            along = 0.0D;
            doorOpen = (double) (tick - ARRIVE_END) / (DOOR_OPEN_END - ARRIVE_END);
            if (tick == ARRIVE_END + 1) {
                play(world, bus.stopCenter, 1.0F, 0.95F, "BLOCK_IRON_DOOR_OPEN", "BLOCK_PISTON_EXTEND");
            }
        } else if (tick <= BOARD_END) {
            along = 0.0D;
            doorOpen = 1.0D;
            double t = (double) (tick - DOOR_OPEN_END) / (BOARD_END - DOOR_OPEN_END);
            Location cabin = bus.stopCenter.clone().add(0.0D, 0.35D, 0.0D);
            Location lerped = lerp(bus.playerOrigin, cabin, t);
            lerped.setYaw(bus.busYaw);
            lerped.setPitch(0.0F);
            player.teleport(lerped);
            if (tick == DOOR_OPEN_END + 1) {
                play(world, bus.stopCenter, 1.0F, 0.85F, "ENTITY_PLAYER_ATTACK_KNOCKBACK", "ENTITY_ENDERMAN_TELEPORT");
                spawn(world, bus.playerOrigin.clone().add(0.0D, 0.9D, 0.0D), 12, 0.35D, CLOUD);
            }
        } else if (tick <= SPILL_END) {
            along = 0.0D;
            doorOpen = 1.0D;
            Location cabin = bus.stopCenter.clone().add(0.0D, 0.35D, 0.0D);
            cabin.setYaw(bus.busYaw);
            cabin.setPitch(0.0F);
            player.teleport(cabin);
        } else if (tick <= DOOR_CLOSE_END) {
            along = 0.0D;
            doorOpen = 1.0D - (double) (tick - SPILL_END) / (DOOR_CLOSE_END - SPILL_END);
            Location cabin = bus.stopCenter.clone().add(0.0D, 0.35D, 0.0D);
            cabin.setYaw(bus.busYaw);
            cabin.setPitch(0.0F);
            player.teleport(cabin);
            if (tick == DOOR_CLOSE_END) {
                play(world, bus.stopCenter, 1.0F, 0.8F, "BLOCK_IRON_DOOR_CLOSE", "ENTITY_ZOMBIE_ATTACK_IRON_DOOR");
            }
        } else {
            double t = (double) (tick - DOOR_CLOSE_END) / Math.max(1, DURATION - DOOR_CLOSE_END);
            double eased = t * t;
            along = DEPART_DIST * eased;
            doorOpen = 0.0D;

            Location cabin = bus.posAt(along).add(0.0D, 0.35D, 0.0D);
            cabin.setYaw(bus.busYaw);
            cabin.setPitch(0.0F);
            player.teleport(cabin);

            if (tick == DOOR_CLOSE_END + 1) {
                play(world, bus.stopCenter, 0.85F, 0.65F, "ENTITY_RAVAGER_ROAR", "ENTITY_MINECART_RIDING");
            } else if (tick % 6 == 0) {
                play(world, bus.posAt(along), 0.75F, 1.05F + (float) (0.35D * t), "ENTITY_MINECART_RIDING");
            }
        }

        bus.updatePose(along, doorOpen, tick);
    }

    static Vector spillVelocity(Player player) {
        BusInstance bus = ACTIVE.get(player.getUniqueId());
        ThreadLocalRandom random = ThreadLocalRandom.current();
        if (bus == null) {
            return new Vector(random.nextDouble(-0.35D, 0.35D), random.nextDouble(0.35D, 0.65D),
                    random.nextDouble(-0.35D, 0.35D));
        }
        Vector out = bus.doorSide.clone().multiply(random.nextDouble(0.45D, 0.82D));
        Vector spread = bus.forward.clone().multiply(random.nextDouble(-0.28D, 0.28D));
        return out.add(spread).add(new Vector(0.0D, random.nextDouble(0.28D, 0.55D), 0.0D));
    }

    static Location spillOrigin(Player player) {
        BusInstance bus = ACTIVE.get(player.getUniqueId());
        if (bus == null) {
            return player.getLocation().clone().add(0.0D, 1.0D, 0.0D);
        }
        return bus.stopCenter.clone()
                .add(bus.doorSide.clone().multiply(1.25D))
                .add(0.0D, 1.0D, 0.0D);
    }

    static void finish(World world, Location where, UUID uuid) {
        BusInstance bus = ACTIVE.remove(uuid);
        if (bus != null) {
            Location tail = bus.posAt(DEPART_DIST).add(0.0D, 0.8D, 0.0D);
            spawn(bus.world, tail, 18, 0.6D, CLOUD);
            spawn(bus.world, tail, 12, 0.4D, SMOKE);
            bus.remove();
        } else if (world != null && where != null) {
            spawn(world, where.clone().add(0.0D, 0.8D, 0.0D), 14, 0.5D, CLOUD);
        }
    }

    static void cleanup(UUID uuid) {
        BusInstance bus = ACTIVE.remove(uuid);
        if (bus != null) {
            bus.remove();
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

    static void spawn(World world, Location where, int count, double spread, Particle particle) {
        if (particle != null) {
            world.spawnParticle(particle, where, count, spread, spread * 0.6D, spread, 0.02D);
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

            // Center X and Z around 0, sit bottom cleanly at Y = 0
            Class<?> vec3f = Class.forName("org.joml.Vector3f");
            Class<?> quatf = Class.forName("org.joml.Quaternionf");
            Class<?> transClass = Class.forName("org.bukkit.util.Transformation");

            Object translation = vec3f.getConstructor(float.class, float.class, float.class)
                    .newInstance(-sx * 0.5F, 0.0F, -sz * 0.5F);
            Object scale = vec3f.getConstructor(float.class, float.class, float.class)
                    .newInstance(sx, sy, sz);
            Object identity1 = quatf.getConstructor().newInstance();
            Object identity2 = quatf.getConstructor().newInstance();

            Constructor<?> transCtor = transClass.getConstructor(vec3f, quatf, vec3f, quatf);
            Object transformation = transCtor.newInstance(translation, identity1, scale, identity2);
            entity.getClass().getMethod("setTransformation", transClass).invoke(entity, transformation);

            // Full brightness so the bus is clearly visible day and night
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

    private static final class Part {
        final Entity entity;
        final double localForward;
        final double localSide;
        final double localY;
        final boolean slidingDoor;

        Part(Entity entity, double localForward, double localSide, double localY, boolean slidingDoor) {
            this.entity = entity;
            this.localForward = localForward;
            this.localSide = localSide;
            this.localY = localY;
            this.slidingDoor = slidingDoor;
        }
    }

    private static final class BusInstance {
        final World world;
        final Location playerOrigin;
        final Location stopCenter;
        final Vector forward;
        final Vector doorSide;
        final float busYaw;
        final List<Part> parts = new ArrayList<>();
        ArmorStand labelStand;

        BusInstance(World world, Location playerOrigin, Location stopCenter,
                    Vector forward, Vector doorSide, float busYaw) {
            this.world = world;
            this.playerOrigin = playerOrigin;
            this.stopCenter = stopCenter;
            this.forward = forward;
            this.doorSide = doorSide;
            this.busYaw = busYaw;
        }

        Location posAt(double along) {
            return stopCenter.clone().add(forward.clone().multiply(along));
        }

        void spawn() {
            if (BLOCK_DISPLAY_TYPE != null) {
                spawn3DModel();
            } else {
                spawnLegacyArmorStandModel();
            }

            // Floating nameplate above roof
            Location labelLoc = posAt(-ARRIVE_DIST).add(0.0D, 2.65D, 0.0D);
            labelStand = (ArmorStand) world.spawnEntity(labelLoc, EntityType.ARMOR_STAND);
            configureStand(labelStand, true);
            labelStand.setCustomName("\u00A72\u00A7l\u0422\u0426\u041A \u00A7f\u00A7l\u0411\u0423\u0421\u0418\u041A");
            labelStand.setCustomNameVisible(true);
        }

        private void spawn3DModel() {
            // Sleek 3D TCK minibus (4.6L x 2.0W x 2.35H) made of scaled BlockDisplay primitives
            // 4 Wheels + silver hubcaps
            double[] wx = {-1.35D, 1.35D};
            double[] ws = {-0.92D, 0.92D};
            for (double f : wx) {
                for (double s : ws) {
                    addBox(f, s, 0.0D, 0.34F, 0.68F, 0.68F, Material.BLACK_CONCRETE, false);
                    addBox(f, s * 1.03D, 0.17D, 0.32F, 0.34F, 0.34F, Material.IRON_BLOCK, false);
                }
            }

            // Undercarriage & floor
            addBox(0.0D, 0.0D, 0.25D, 1.88F, 0.18F, 4.45F, Material.GRAY_CONCRETE, false);

            // Lower military-olive body (front nose, left side, rear, right front/rear leaving door opening)
            addBox(1.85D, 0.0D, 0.38D, 1.94F, 0.78F, 0.90F, Material.GREEN_TERRACOTTA, false); // front hood/bumper
            addBox(-1.85D, 0.0D, 0.38D, 1.94F, 0.78F, 0.90F, Material.GREEN_TERRACOTTA, false); // rear lower
            addBox(0.0D, -0.86D, 0.38D, 0.22F, 0.80F, 3.00F, Material.GREEN_TERRACOTTA, false); // left lower wall
            addBox(1.15D, 0.86D, 0.38D, 0.22F, 0.80F, 0.75F, Material.GREEN_TERRACOTTA, false); // right front lower
            addBox(-1.05D, 0.86D, 0.38D, 0.22F, 0.80F, 0.95F, Material.GREEN_TERRACOTTA, false); // right rear lower

            // Front bumper, dark grille, headlights, taillights
            addBox(2.32D, 0.0D, 0.32D, 1.98F, 0.24F, 0.16F, Material.BLACK_CONCRETE, false); // front bumper
            addBox(2.31D, 0.0D, 0.62D, 1.05F, 0.36F, 0.10F, Material.COAL_BLOCK, false); // front grille
            addBox(2.31D, -0.70D, 0.64D, 0.36F, 0.28F, 0.12F, Material.SEA_LANTERN, false); // left headlight
            addBox(2.31D, 0.70D, 0.64D, 0.36F, 0.28F, 0.12F, Material.SEA_LANTERN, false); // right headlight

            addBox(-2.32D, 0.0D, 0.32D, 1.98F, 0.24F, 0.16F, Material.BLACK_CONCRETE, false); // rear bumper
            addBox(-2.31D, -0.74D, 0.68D, 0.28F, 0.42F, 0.12F, Material.REDSTONE_BLOCK, false); // left taillight
            addBox(-2.31D, 0.74D, 0.68D, 0.28F, 0.42F, 0.12F, Material.REDSTONE_BLOCK, false); // right taillight

            // Upper cabin pillars & tinted windows
            addBox(1.88D, 0.0D, 1.16D, 1.86F, 0.88F, 0.16F, Material.BLACK_STAINED_GLASS, false); // windshield
            addBox(-2.22D, 0.0D, 1.16D, 1.86F, 0.88F, 0.18F, Material.GREEN_CONCRETE, false); // rear upper
            addBox(-2.26D, 0.0D, 1.32D, 1.30F, 0.56F, 0.10F, Material.BLACK_STAINED_GLASS, false); // rear window

            // Left upper wall + tinted windows
            addBox(0.0D, -0.86D, 1.16D, 0.20F, 0.88F, 4.10F, Material.GREEN_CONCRETE, false);
            addBox(0.15D, -0.92D, 1.28D, 0.10F, 0.62F, 2.75F, Material.BLACK_STAINED_GLASS, false);

            // Right upper pillars (leaving sliding door gap at z = -0.55 .. +0.75)
            addBox(1.38D, 0.86D, 1.16D, 0.20F, 0.88F, 1.15F, Material.GREEN_CONCRETE, false);
            addBox(1.35D, 0.92D, 1.28D, 0.10F, 0.62F, 0.80F, Material.BLACK_STAINED_GLASS, false);
            addBox(-1.42D, 0.86D, 1.16D, 0.20F, 0.88F, 1.55F, Material.GREEN_CONCRETE, false);
            addBox(-1.40D, 0.92D, 1.28D, 0.10F, 0.62F, 1.05F, Material.BLACK_STAINED_GLASS, false);

            // Sliding right side door (lower panel + tinted glass window) — slides backward when opening!
            addBox(0.10D, 0.88D, 0.38D, 0.18F, 0.80F, 1.35F, Material.GREEN_CONCRETE, true);
            addBox(0.10D, 0.90D, 1.18D, 0.16F, 0.84F, 1.35F, Material.BLACK_STAINED_GLASS, true);

            // Full olive roof + blue/white police/TCK lightbar
            addBox(0.0D, 0.0D, 2.04D, 1.96F, 0.22F, 4.55F, Material.GREEN_CONCRETE, false);
            addBox(0.85D, -0.28D, 2.26D, 0.50F, 0.18F, 0.28F, Material.BLUE_CONCRETE, false);
            addBox(0.85D, 0.28D, 2.26D, 0.50F, 0.18F, 0.28F, Material.LIGHT_BLUE_CONCRETE, false);
        }

        private void spawnLegacyArmorStandModel() {
            double s = 0.62D;
            // Non-marker ArmorStands keep head at y + 1.43; keep stand feet at y >= 0 so client never culls underground
            double yLower = 0.0D;
            double yUpper = 0.62D;
            double[] zs = {-1.24D, -0.62D, 0.0D, 0.62D, 1.24D};
            for (double z : zs) {
                addStandPart(z, -s, yLower, Material.GREEN_TERRACOTTA, false);
                addStandPart(z, s, yLower, (z == 0.0D || z == 0.62D)
                        ? Material.GREEN_CONCRETE : Material.GREEN_TERRACOTTA, z == 0.0D || z == 0.62D);
                addStandPart(z, -s, yUpper, Material.GREEN_CONCRETE, false);
                addStandPart(z, 0.0D, yUpper, Material.GREEN_CONCRETE, false);
                addStandPart(z, s, yUpper, (z == 0.0D || z == 0.62D)
                        ? Material.BLACK_STAINED_GLASS : Material.GREEN_CONCRETE, z == 0.0D || z == 0.62D);
            }
            addStandPart(1.86D, -s, yLower, Material.SEA_LANTERN, false);
            addStandPart(1.86D, s, yLower, Material.SEA_LANTERN, false);
            addStandPart(-1.86D, -s, yLower, Material.REDSTONE_BLOCK, false);
            addStandPart(-1.86D, s, yLower, Material.REDSTONE_BLOCK, false);
        }

        private void addBox(double localForward, double localSide, double localY,
                            float sx, float sy, float sz, Material mat, boolean slidingDoor) {
            Location loc = worldPos(-ARRIVE_DIST, localForward, localSide, localY);
            Entity e = spawnDisplayBlock(world, loc, mat, sx, sy, sz);
            if (e != null) {
                parts.add(new Part(e, localForward, localSide, localY, slidingDoor));
            }
        }

        private void addStandPart(double localForward, double localSide, double localY,
                                  Material mat, boolean slidingDoor) {
            Location loc = worldPos(-ARRIVE_DIST, localForward, localSide, localY);
            ArmorStand stand = (ArmorStand) world.spawnEntity(loc, EntityType.ARMOR_STAND);
            configureStand(stand, false);
            EntityEquipment eq = stand.getEquipment();
            if (eq != null) {
                eq.setHelmet(new ItemStack(mat));
            }
            parts.add(new Part(stand, localForward, localSide, localY, slidingDoor));
        }

        private void configureStand(ArmorStand stand, boolean marker) {
            stand.setVisible(false);
            stand.setGravity(false);
            stand.setMarker(marker);
            stand.setInvulnerable(true);
            stand.setSilent(true);
            stand.setPersistent(false);
            stand.setBasePlate(false);
            stand.setArms(false);
        }

        private Location worldPos(double along, double localForward, double localSide, double localY) {
            Location base = stopCenter.clone()
                    .add(forward.clone().multiply(along + localForward))
                    .add(doorSide.clone().multiply(localSide));
            base.setY(stopCenter.getY() + localY);
            base.setYaw(busYaw);
            base.setPitch(0.0F);
            return base;
        }

        void updatePose(double along, double doorOpen, int tick) {
            for (Part p : parts) {
                if (!p.entity.isValid()) {
                    continue;
                }
                double fwd = p.localForward - (p.slidingDoor ? doorOpen * 1.25D : 0.0D);
                double side = p.localSide + (p.slidingDoor ? doorOpen * 0.16D : 0.0D);
                p.entity.teleport(worldPos(along, fwd, side, p.localY));
            }
            if (labelStand != null && labelStand.isValid()) {
                Location l = posAt(along).add(0.0D, 2.65D, 0.0D);
                l.setYaw(busYaw);
                labelStand.teleport(l);
            }

            if (tick % 2 == 0) {
                Location exhaust = worldPos(along, -2.55D, -0.55D, 0.35D);
                TckBusAnimation.spawn(world, exhaust, 2, 0.12D, SMOKE);
            }
            if (DUST != null) {
                Location hlLeft = worldPos(along, 2.65D, -0.70D, 0.72D);
                Location hlRight = worldPos(along, 2.65D, 0.70D, 0.72D);
                Particle.DustOptions warm = new Particle.DustOptions(HEADLIGHT, 1.2F);
                world.spawnParticle(DUST, hlLeft, 1, 0.08D, 0.08D, 0.08D, 0.0D, warm);
                world.spawnParticle(DUST, hlRight, 1, 0.08D, 0.08D, 0.08D, 0.0D, warm);

                Location beacon = worldPos(along, 0.85D, 0.0D, 2.52D);
                Color beaconCol = (tick / 4) % 2 == 0 ? BEACON_BLUE : BEACON_WHITE;
                world.spawnParticle(DUST, beacon, 4, 0.25D, 0.08D, 0.25D, 0.0D,
                        new Particle.DustOptions(beaconCol, 1.4F));
            }
        }

        void remove() {
            for (Part p : parts) {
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
