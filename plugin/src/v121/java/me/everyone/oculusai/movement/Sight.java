package me.everyone.oculusai.movement;

import java.util.List;
import java.util.Locale;
import java.util.function.LongPredicate;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

/** Decides whether a client could have hit or clicked what it says, from where it stood and looked. */
final class Sight {

    record Fault(Flags.Kind kind, String detail) {
    }

    /** The client does not report moves shorter than this, and the two histories of a target may both be a bit off. */
    private static final double EYE = 5.0E-4D;
    private static final double MARGIN = 0.005D;
    /** A miss by more than this is no enlarged hitbox but no aiming at all. */
    private static final double ENLARGED = 1.0D;
    private static final double[][] NUDGES = {{0, 0, 0}, {0.002D, 0, 0.002D}, {-0.002D, 0, -0.002D},
            {0.002D, 0.002D, -0.002D}, {-0.002D, -0.002D, 0.002D}};

    private Sight() {
    }

    /** Null when the attack was possible. {@code eyes} are the heights the attacker's eyes may have had. */
    static Fault attack(Player player, Act act, List<Double> eyes, double width, double height, LongPredicate uncertain) {
        double[] at = act.region;
        if (at == null) {
            return null;
        }
        // Between the two histories lies more than a straight line once the target turns.
        double spread = Math.max(at[3] - at[0], Math.max(at[4] - at[1], at[5] - at[2]));
        double grow = MARGIN + EYE + Math.min(0.1D, spread * 0.15D);
        double half = width / 2.0D;
        double[] box = {at[0] - half, at[1], at[2] - half, at[3] + half, at[4] + height, at[5] + half};
        double range = value(player, Attribute.ENTITY_INTERACTION_RANGE, 3.0D);
        double closest = Double.NaN;
        double miss = Double.MAX_VALUE;
        boolean walled = true;
        for (double eye : eyes) {
            Ray ray = Ray.of(act.x, act.y + eye, act.z, act.yaw, act.pitch);
            double distance = ray.enter(box, grow);
            if (Double.isNaN(distance)) {
                miss = Math.min(miss, ray.miss(box, 4.0D));
                continue;
            }
            closest = Double.isNaN(closest) ? distance : Math.min(closest, distance);
            if (distance <= range + 1.0E-3D && walled) {
                walled = walled(player.getWorld(), ray, distance, uncertain);
            }
        }
        if (Double.isNaN(closest)) {
            return new Fault(Flags.Kind.HITBOX, miss > ENLARGED ? "attacks without aiming at the target"
                    : String.format(Locale.ROOT, "hits %.3f beside the target", miss));
        }
        if (closest > range + 1.0E-3D) {
            return new Fault(Flags.Kind.REACH, String.format(Locale.ROOT, "reach %.3f of %.2f", closest, range));
        }
        return walled ? new Fault(Flags.Kind.WALL, String.format(Locale.ROOT, "hits through a block, distance %.2f",
                closest)) : null;
    }

    private static boolean walled(World world, Ray ray, double distance, LongPredicate uncertain) {
        if (distance < 0.05D) {
            return false;
        }
        for (double[] nudge : NUDGES) {
            RayTraceResult hit = trace(world, ray.moved(nudge[0], nudge[1], nudge[2]), distance - 0.01D);
            if (hit == null || uncertain(hit.getHitBlock(), uncertain)) {
                return false;
            }
        }
        return true;
    }

    /** Null when the client could click this block. */
    static Fault block(Player player, Act act, List<Double> eyes, LongPredicate uncertain) {
        World world = player.getWorld();
        Block block = world.getBlockAt(act.blockX, act.blockY, act.blockZ);
        if (uncertain(block, uncertain)) {
            return null;
        }
        String doing = act.kind == Act.Kind.DIG ? "breaks" : "places";
        if (block.getType().isAir()) {
            return act.kind == Act.Kind.DIG ? null : new Fault(Flags.Kind.BLOCKS, "places against air");
        }
        double range = value(player, Attribute.BLOCK_INTERACTION_RANGE, 4.5D);
        double farthest = Double.NaN;
        Block front = null;
        for (double eye : eyes) {
            Ray straight = Ray.of(act.x, act.y + eye, act.z, act.yaw, act.pitch);
            for (double[] nudge : NUDGES) {
                Ray ray = straight.moved(nudge[0], nudge[1], nudge[2]);
                RayTraceResult hit = trace(world, ray, range + 0.01D);
                if (hit != null && (block.equals(hit.getHitBlock()) || uncertain(hit.getHitBlock(), uncertain))) {
                    return null;
                }
                front = hit == null ? front : hit.getHitBlock();
                RayTraceResult alone = block.rayTrace(start(world, ray), way(ray), 12.0D, FluidCollisionMode.NEVER);
                if (alone != null) {
                    farthest = alone.getHitPosition().distance(new Vector(ray.x(), ray.y(), ray.z()));
                }
            }
        }
        act.note = "eyes " + eyes + " block " + block.getType() + " front " + front;
        if (Double.isNaN(farthest)) {
            return new Fault(Flags.Kind.BLOCKS, doing + " a block without looking at it");
        }
        return new Fault(Flags.Kind.BLOCKS, farthest > range + 0.01D
                ? String.format(Locale.ROOT, "%s a block %.2f away", doing, farthest)
                : doing + " a block through another one");
    }

    private static boolean uncertain(Block block, LongPredicate uncertain) {
        return block != null && uncertain.test(WorldTerrain.key(block.getX(), block.getY(), block.getZ()));
    }

    private static RayTraceResult trace(World world, Ray ray, double distance) {
        return world.rayTraceBlocks(start(world, ray), way(ray), distance, FluidCollisionMode.NEVER, false);
    }

    private static Location start(World world, Ray ray) {
        return new Location(world, ray.x(), ray.y(), ray.z());
    }

    private static Vector way(Ray ray) {
        return new Vector(ray.dx(), ray.dy(), ray.dz());
    }

    private static double value(Player player, Attribute attribute, double fallback) {
        AttributeInstance instance = player.getAttribute(attribute);
        return instance == null ? fallback : instance.getValue();
    }
}
