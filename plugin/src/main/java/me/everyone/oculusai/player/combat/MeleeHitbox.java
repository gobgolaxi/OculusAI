package me.everyone.oculusai.player.combat;

import org.bukkit.Location;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

/** Shared look-ray validation for server entities and packet-only dummies. */
public final class MeleeHitbox {
    public static final double DEFAULT_MARGIN = 0.03D;
    public static final double MAX_MARGIN = 0.03D;
    private static final double MAX_COMPENSATED_MARGIN = 0.15D;
    public static final double MAX_RAY_LENGTH = MeleeReach.DEFAULT_MAX_REACH;

    private MeleeHitbox() {
    }

    public static boolean intersects(Location eye, BoundingBox target, double margin) {
        return intersects(eye, target, Math.min(margin, MAX_MARGIN), MAX_RAY_LENGTH);
    }

    public static boolean intersects(Location eye, BoundingBox target, double margin, double maxDistance) {
        if (eye == null || target == null) {
            return false;
        }
        if (!Double.isFinite(eye.getX()) || !Double.isFinite(eye.getY()) || !Double.isFinite(eye.getZ())
                || !Float.isFinite(eye.getYaw()) || !Float.isFinite(eye.getPitch())) {
            return false;
        }
        if (!MeleeReach.withinReach(eye, target, maxDistance)) {
            return false;
        }
        Vector direction = eye.getDirection();
        if (!Double.isFinite(direction.getX()) || !Double.isFinite(direction.getY())
                || !Double.isFinite(direction.getZ())) {
            return false;
        }
        double expansion = Double.isFinite(margin) ? Math.max(0.0D, Math.min(MAX_COMPENSATED_MARGIN, margin)) : DEFAULT_MARGIN;
        BoundingBox box = target.clone().expand(expansion);
        Vector origin = eye.toVector();
        return box.contains(origin) || box.rayTrace(origin, direction, maxDistance) != null;
    }
}
