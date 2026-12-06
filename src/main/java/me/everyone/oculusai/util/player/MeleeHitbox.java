package me.everyone.oculusai.util.player;

import org.bukkit.Location;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

/** Shared look-ray validation for server entities and packet-only dummies. */
public final class MeleeHitbox {
    public static final double MAX_MARGIN = 0.03D;

    private MeleeHitbox() {
    }

    public static boolean intersects(Location eye, BoundingBox target, double margin) {
        if (!MeleeReach.withinReach(eye, target)) {
            return false;
        }
        Vector direction = eye.getDirection();
        if (!Double.isFinite(direction.getX()) || !Double.isFinite(direction.getY())
                || !Double.isFinite(direction.getZ())) {
            return false;
        }
        double expansion = Double.isFinite(margin) ? Math.max(0, Math.min(MAX_MARGIN, margin)) : MAX_MARGIN;
        BoundingBox box = target.clone().expand(expansion);
        Vector origin = eye.toVector();
        // A ray starting inside a target is a point-blank hit, regardless of facing.
        return box.contains(origin) || box.rayTrace(origin, direction, 3.0D) != null;
    }
}
