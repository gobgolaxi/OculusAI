package me.everyone.oculusai.check.engine.physics;

import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Vehicle;
import org.bukkit.util.Vector;

/**
 * Simulates Boat, Raft, and Rideable Vehicle physics (BoatSpeed, IceBoat cap, BoatFly / Air Hover).
 * Cross-version safe across 1.16.5 - 26.3 (uses Material/EntityType name checks).
 */
public final class VehicleSimulator {

    private static final class VehicleTrack {
        int airTicks;
        int iceTicks;
        int waterTicks;
        double lastDy;
        double fallPullDy = -0.08D;
        Location lastSafe;
    }

    public record VehicleResult(
            boolean flagged,
            boolean airFly,
            String detail,
            Location setbackTarget,
            double pullDy
    ) {
        public static final VehicleResult OK = new VehicleResult(false, false, "", null, 0.0D);
    }

    private final Map<UUID, VehicleTrack> tracks = new ConcurrentHashMap<>();

    public void forget(UUID playerId) {
        tracks.remove(playerId);
    }

    public void clear() {
        tracks.clear();
    }

    public VehicleResult evaluate(Player driver, Vehicle vehicle, Location from, Location to) {
        if (driver == null || vehicle == null || from == null || to == null) {
            return VehicleResult.OK;
        }
        GameMode mode = driver.getGameMode();
        if (mode == GameMode.CREATIVE || mode == GameMode.SPECTATOR || driver.isFlying()) {
            return VehicleResult.OK;
        }
        World world = to.getWorld();
        if (world == null || !world.equals(from.getWorld())) {
            return VehicleResult.OK;
        }

        String typeName = vehicle.getType().name();
        boolean isBoat = typeName.contains("BOAT") || typeName.contains("RAFT");
        boolean isMinecart = typeName.contains("MINECART");
        if (isMinecart) {
            // Minecarts on rails are server-driven
            return VehicleResult.OK;
        }

        VehicleTrack track = tracks.computeIfAbsent(driver.getUniqueId(), ignored -> new VehicleTrack());
        if (track.lastSafe == null) {
            track.lastSafe = from.clone();
        }

        double dx = to.getX() - from.getX();
        double dy = to.getY() - from.getY();
        double dz = to.getZ() - from.getZ();
        double horiz = Math.hypot(dx, dz);

        // Probe environment directly under/around the vehicle
        double vx = to.getX();
        double vy = to.getY();
        double vz = to.getZ();
        Material below = blockType(world, vx, vy - 0.35D, vz);
        Material belowDeep = blockType(world, vx, vy - 0.85D, vz);
        Material atFeet = blockType(world, vx, vy + 0.15D, vz);

        boolean inWater = isWater(atFeet) || isWater(below);
        boolean inBubble = atFeet.name().equals("BUBBLE_COLUMN") || below.name().equals("BUBBLE_COLUMN");
        boolean onBlueIce = below.name().equals("BLUE_ICE") || belowDeep.name().equals("BLUE_ICE");
        boolean onIce = onBlueIce || below.name().endsWith("_ICE") || below.name().equals("ICE")
                || belowDeep.name().endsWith("_ICE") || belowDeep.name().equals("ICE");
        boolean onSlime = below.name().equals("SLIME_BLOCK") || belowDeep.name().equals("SLIME_BLOCK");
        boolean onGround = !inWater && (below.isSolid() || belowDeep.isSolid() || vehicle.isOnGround());

        if (onIce) {
            track.iceTicks = 15;
        } else if (track.iceTicks > 0) {
            track.iceTicks--;
        }
        if (inWater) {
            track.waterTicks = 8;
        } else if (track.waterTicks > 0) {
            track.waterTicks--;
        }

        if (onGround || inWater) {
            track.airTicks = 0;
            track.fallPullDy = -0.08D;
        } else {
            track.airTicks++;
        }

        // 1. BoatFly / Boat Air Hover check
        if (isBoat && !inBubble && !onSlime) {
            boolean ascendingMidAir = !inWater && dy > 0.12D;
            boolean hoveringMidAir = !inWater && !onGround && track.airTicks >= 4 && dy > -0.025D;
            if (ascendingMidAir || hoveringMidAir) {
                track.fallPullDy = Math.max(-2.5D, (track.fallPullDy - 0.04D) * 0.98D);
                double nextY = from.getY() + track.fallPullDy;
                Material targetBlock = blockType(world, from.getX(), nextY, from.getZ());
                Location target = targetBlock.isSolid()
                        ? new Location(world, from.getX(), Math.floor(nextY) + 1.0D, from.getZ(), to.getYaw(), to.getPitch())
                        : new Location(world, from.getX(), nextY, from.getZ(), to.getYaw(), to.getPitch());
                track.lastDy = track.fallPullDy;
                return new VehicleResult(
                        true,
                        true,
                        String.format(Locale.US, "ctx=boat_fly dy=%.3f air=%d", dy, track.airTicks),
                        target,
                        track.fallPullDy
                );
            }
        }

        // 2. Boat / Vehicle horizontal speed check
        double maxHoriz;
        String ctx;
        if (isBoat) {
            if (onBlueIce) {
                maxHoriz = 3.85D;
                ctx = "boat_blue_ice";
            } else if (onIce || track.iceTicks > 0) {
                maxHoriz = 2.35D;
                ctx = "boat_ice";
            } else if (inWater || track.waterTicks > 0) {
                maxHoriz = 0.54D;
                ctx = "boat_water";
            } else {
                maxHoriz = 0.34D;
                ctx = "boat_land";
            }
        } else {
            // Horses / Pigs / Striders / Camels
            maxHoriz = 0.88D;
            ctx = "vehicle_speed";
        }

        if (horiz > maxHoriz) {
            Location safe = from.clone();
            safe.setYaw(to.getYaw());
            safe.setPitch(to.getPitch());
            track.lastDy = dy;
            return new VehicleResult(
                    true,
                    false,
                    String.format(Locale.US, "ctx=%s act=%.3f max=%.3f (+%.3f)", ctx, horiz, maxHoriz, horiz - maxHoriz),
                    safe,
                    0.0D
            );
        }

        track.lastDy = dy;
        if (onGround || inWater) {
            track.lastSafe = to.clone();
        }
        return VehicleResult.OK;
    }

    public void applySetback(Vehicle vehicle, VehicleResult result) {
        if (vehicle == null || !vehicle.isValid() || result == null || !result.flagged() || result.setbackTarget() == null) {
            return;
        }
        vehicle.teleport(result.setbackTarget());
        if (result.airFly()) {
            vehicle.setVelocity(new Vector(0.0D, result.pullDy(), 0.0D));
        } else {
            vehicle.setVelocity(new Vector(0.0D, Math.min(vehicle.getVelocity().getY(), 0.0D), 0.0D));
        }
    }

    public static Player driverOf(Vehicle vehicle) {
        for (Entity passenger : vehicle.getPassengers()) {
            if (passenger instanceof Player p) {
                return p;
            }
        }
        return null;
    }

    private static Material blockType(World world, double x, double y, double z) {
        int bx = (int) Math.floor(x);
        int by = (int) Math.floor(y);
        int bz = (int) Math.floor(z);
        if (!world.isChunkLoaded(bx >> 4, bz >> 4)) {
            return Material.AIR;
        }
        return world.getBlockAt(bx, by, bz).getType();
    }

    private static boolean isWater(Material mat) {
        String n = mat.name();
        return n.equals("WATER") || n.equals("BUBBLE_COLUMN")
                || n.equals("KELP") || n.equals("KELP_PLANT")
                || n.equals("SEAGRASS") || n.equals("TALL_SEAGRASS");
    }
}
