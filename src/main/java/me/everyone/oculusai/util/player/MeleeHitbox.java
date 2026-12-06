package me.everyone.oculusai.util.player;

import org.bukkit.Location;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

/** Shared look-ray validation for server entities and packet-only dummies. */
public final class MeleeHitbox {
    public static final double DEFAULT_MARGIN = 0.28D;
    public static final double MAX_MARGIN = 0.45D;
    public static final double MAX_RAY_LENGTH = 3.65D;

    private MeleeHitbox() {
    }

    public static boolean intersects(Location eye, BoundingBox target, double margin) {
        return intersects(eye, target, margin, MAX_RAY_LENGTH);
    }

    public static boolean intersects(Location eye, BoundingBox target, double margin, double maxDistance) {
        if (!MeleeReach.withinReach(eye, target, maxDistance)) {
            return false;
        }
        Vector direction = eye.getDirection();
        if (!Double.isFinite(direction.getX()) || !Double.isFinite(direction.getY())
                || !Double.isFinite(direction.getZ())) {
            return false;
        }
        double expansion = Double.isFinite(margin) ? Math.max(0.0D, Math.min(MAX_MARGIN, margin)) : DEFAULT_MARGIN;
        BoundingBox box = target.clone().expand(expansion);
        Vector origin = eye.toVector();
        return box.contains(origin) || box.rayTrace(origin, direction, maxDistance) != null;
    }
}
