package me.everyone.oculusai.movement;

import java.util.Locale;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.Boat;
import org.bukkit.entity.Camel;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Shulker;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.BoundingBox;

/** Follows one ridden boat or horse and holds each of its moves against the most the game allows. */
public final class Riding {

    /** How far beyond the possible a move went. */
    public record Fault(double offset, String detail) {
    }

    private static final double SLACK = 0.01D;
    /** Moves after mounting during which the client still slides to its seat. */
    private static final int MOUNTING = 20;

    private final Entity vehicle;
    private double x;
    private double y;
    private double z;
    private double rise;
    private double speed;
    private int moves;
    private double[] safe;
    /** What the server threw it with, and for how many moves that may still show. */
    private double thrown;
    private double thrownUp;
    private int throwing;
    /** The last move ended on the ground, or did before it slid off the edge. */
    private boolean landed;
    /** The last move began on the ground. */
    private boolean rolling;
    private int sinceWet = 100;

    public Riding(Entity vehicle) {
        this.vehicle = vehicle;
        Location at = vehicle.getLocation();
        from(at.getX(), at.getY(), at.getZ());
    }

    /** The server gave it a velocity. */
    public void thrown(double vx, double vy, double vz) {
        thrown = Math.max(throwing > 0 ? thrown : 0.0D, Math.hypot(vx, vz));
        thrownUp = Math.max(throwing > 0 ? thrownUp : 0.0D, vy);
        throwing = 60;
    }

    public Entity vehicle() {
        return vehicle;
    }

    /** Where it last stood or swam by the rules, or null. */
    public double[] safe() {
        return safe;
    }

    /** The server put it back; the client goes on from there with the speed it had. */
    public void from(double atX, double atY, double atZ) {
        x = atX;
        y = atY;
        z = atZ;
    }

    /** The next reported position; null when it was possible or cannot be judged. */
    public Fault move(double toX, double toY, double toZ) {
        if (toY < vehicle.getWorld().getMinHeight()) {
            from(toX, toY, toZ);
            return null;
        }
        double up = toY - y;
        double far = Math.hypot(toX - x, toZ - z);
        Fault fault = null;
        // The game settles the height first, so what is under the old place still counts.
        boolean stood = landed || stands(x, y, z);
        boolean stands = stands(toX, toY, toZ) || stands(x, toY, z);
        boolean wet = wet(x, y, z) || wet(toX, toY, toZ);
        sinceWet = wet ? 0 : sinceWet + 1;
        if (vehicle instanceof Boat) {
            fault = boat(toX, toY, toZ, up, far, stood, stands, wet);
        } else if (vehicle instanceof AbstractHorse horse) {
            fault = horse(horse, toX, toY, toZ, up, far, stood, stands, wet);
        }
        if (fault != null && throwing > 0 && far <= speed + thrown + 0.3D
                && up <= Math.max(thrownUp, rise) + SLACK) {
            fault = null;
        }
        throwing--;
        if (moves++ < MOUNTING) {
            // A boat it climbs into may already be sliding.
            fault = far > 2.0D || up > 1.5D ? fault : null;
            far = Math.min(far, 1.0D);
        }
        x = toX;
        y = toY;
        z = toZ;
        landed = stands;
        rolling = stood;
        // After an impossible move only what was possible counts for the next one.
        rise = fault == null ? up : Math.min(up, 0.0D);
        speed = fault == null ? far : Math.min(far, speed);
        if (fault == null && (safe == null || stands(toX, toY, toZ))) {
            safe = new double[] {toX, toY, toZ};
        }
        return fault;
    }

    private Fault boat(double toX, double toY, double toZ, double up, double far, boolean stood, boolean stands,
            boolean wet) {
        boolean crowded = crowded();
        // The tick in which it drops into water has no friction at all.
        double grip = wet && rise < 0.0D ? 1.0D : Math.max(0.9D, Math.max(slip(x, y, z), slip(toX, toY, toZ)));
        double fastest = speed * grip + 0.046D + (wet ? 0.04D : 0.0D) + (crowded ? 0.15D : 0.0D);
        if (far > fastest + 0.03D) {
            return new Fault(far - fastest, String.format(Locale.ROOT, "boat moves %.3f, at most %.3f", far, fastest));
        }
        if (wet) {
            // Surfacing lifts a boat, but never by more than its own height.
            return up > 0.8D + SLACK ? new Fault(up, String.format(Locale.ROOT, "boat rises %.3f in water", up)) : null;
        }
        if (crowded || bouncy(toX, toY, toZ) || bouncy(x, y, z)) {
            return null;
        }
        double highest = stood || stands ? Math.max(0.0D, rise - 0.04D) : rise - 0.04D;
        return up > highest + SLACK ? new Fault(up - highest, String.format(Locale.ROOT,
                "boat flies, %.3f instead of %.3f", up, highest)) : null;
    }

    private Fault horse(AbstractHorse horse, double toX, double toY, double toZ, double up, double far,
            boolean stood, boolean stands, boolean wet) {
        if (horse.hasPotionEffect(PotionEffectType.LEVITATION) || !horse.hasGravity() || crowded()
                || bouncy(x, y, z) || bouncy(toX, toY, toZ)) {
            return null;
        }
        PotionEffect boost = horse.getPotionEffect(PotionEffectType.JUMP_BOOST);
        double jump = value(horse, "jump_strength", "horse.jump_strength", 0.7D)
                + (boost == null ? 0.0D : 0.1D * (boost.getAmplifier() + 1));
        double step = Math.max(1.0D, value(horse, "step_height", "generic.step_height", 1.0D));
        double pull = horse.hasPotionEffect(PotionEffectType.SLOW_FALLING) ? 0.01D
                : value(horse, "gravity", "generic.gravity", 0.08D);

        double pace = value(horse, "movement_speed", "generic.movement_speed", 0.2D);
        // What is left of the last move, by what it began on, and the push the horse gives itself now.
        double kept = rolling ? Math.max(slip(x, y, z), slip(toX, toY, toZ)) * 0.91D : 0.91D;
        double fastest = speed * kept + (stood ? Math.max(0.02D, pace) : Math.max(0.02D, pace * 0.1D));
        // A jump throws a horse forward; a camel dashes much further.
        fastest += stood && up > 0.05D ? horse instanceof Camel ? 3.0D : 0.5D : 0.0D;
        if (far > fastest + SLACK + (wet ? 0.1D : 0.0D)) {
            return new Fault(far - fastest, String.format(Locale.ROOT, "horse moves %.3f, at most %.3f", far, fastest));
        }
        if (wet) {
            return up > step + SLACK ? new Fault(up, String.format(Locale.ROOT, "horse rises %.3f in water", up)) : null;
        }
        double falling = (rise - pull) * 0.98D;
        double highest = stood ? Math.max(jump, stands ? step : 0.0D) : stands ? Math.max(step, falling) : falling;
        if (sinceWet <= 3) {
            // It leaps out of the water at a bank.
            highest = Math.max(highest, 0.32D);
        }
        return up > highest + SLACK ? new Fault(up - highest, String.format(Locale.ROOT,
                stood ? "horse jumps %.3f, at most %.3f" : "horse flies, %.3f instead of %.3f", up, highest)) : null;
    }

    private BoundingBox box(double atX, double atY, double atZ, double wider) {
        double half = vehicle.getWidth() / 2.0D + wider;
        return new BoundingBox(atX - half, atY, atZ - half, atX + half, atY + vehicle.getHeight(), atZ + half);
    }


    private boolean stands(double atX, double atY, double atZ) {
        double half = vehicle.getWidth() / 2.0D + 0.05D;
        return vehicle.getWorld().hasCollisionsIn(new BoundingBox(atX - half, atY - 0.1D, atZ - half,
                atX + half, atY + 0.01D, atZ + half));
    }

    private boolean wet(double atX, double atY, double atZ) {
        return any(box(atX, atY, atZ, 0.05D).expand(0.0D, 0.3D, 0.0D), block -> block.isLiquid()
                || block.getType() == Material.BUBBLE_COLUMN
                || block.getBlockData() instanceof Waterlogged data && data.isWaterlogged()
                || block.getType() == Material.KELP || block.getType() == Material.KELP_PLANT
                || block.getType() == Material.SEAGRASS || block.getType() == Material.TALL_SEAGRASS);
    }

    private boolean bouncy(double atX, double atY, double atZ) {
        BoundingBox under = box(atX, atY, atZ, 0.05D);
        return any(new BoundingBox(under.getMinX(), atY - 0.6D, under.getMinZ(), under.getMaxX(), atY + 0.2D,
                under.getMaxZ()), block -> {
                    String type = block.getType().name();
                    return type.equals("SLIME_BLOCK") || type.endsWith("_BED") || type.contains("PISTON")
                            || type.equals("HONEY_BLOCK");
                });
    }

    private double slip(double atX, double atY, double atZ) {
        double[] most = {0.6D};
        BoundingBox under = box(atX, atY, atZ, 0.0D);
        any(new BoundingBox(under.getMinX(), atY - 0.55D, under.getMinZ(), under.getMaxX(), atY - 0.001D,
                under.getMaxZ()), block -> {
                    if (block.getType().isBlock() && !block.getType().isAir()) {
                        most[0] = Math.max(most[0], block.getType().getSlipperiness());
                    }
                    return false;
                });
        return most[0];
    }

    private boolean crowded() {
        for (Entity near : vehicle.getNearbyEntities(1.0D, 1.0D, 1.0D)) {
            if (!near.equals(vehicle) && !vehicle.getPassengers().contains(near)
                    && (near instanceof LivingEntity || near instanceof Boat || near instanceof Shulker)) {
                return true;
            }
        }
        return false;
    }

    private boolean any(BoundingBox box, java.util.function.Predicate<Block> wanted) {
        World world = vehicle.getWorld();
        for (int bx = floor(box.getMinX()); bx <= floor(box.getMaxX()); bx++) {
            for (int by = floor(box.getMinY()); by <= floor(box.getMaxY()); by++) {
                for (int bz = floor(box.getMinZ()); bz <= floor(box.getMaxZ()); bz++) {
                    if (wanted.test(world.getBlockAt(bx, by, bz))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static int floor(double value) {
        return (int) Math.floor(value);
    }

    private static double value(LivingEntity of, String key, String older, double fallback) {
        Attribute attribute = Registry.ATTRIBUTE.get(NamespacedKey.minecraft(key));
        if (attribute == null) {
            attribute = Registry.ATTRIBUTE.get(NamespacedKey.minecraft(older));
        }
        AttributeInstance instance = attribute == null ? null : of.getAttribute(attribute);
        return instance == null ? fallback : instance.getValue();
    }
}
