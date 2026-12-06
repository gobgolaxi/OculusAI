package me.everyone.oculusai.util.player;

import org.bukkit.Location;
import org.bukkit.util.BoundingBox;

/** Shared three-block eye-to-hitbox limit for real entities and packet-only NPCs. */
public final class MeleeReach {
    private static final double MAX_REACH_SQUARED = 3.0D * 3.0D;

    private MeleeReach() {
    }

    public static boolean withinReach(Location eye, BoundingBox box) {
        // Distance to the closest point of the AABB, not its center or a sphere.
        double dx = Math.max(box.getMinX() - eye.getX(), Math.max(0.0D, eye.getX() - box.getMaxX()));
        double dy = Math.max(box.getMinY() - eye.getY(), Math.max(0.0D, eye.getY() - box.getMaxY()));
        double dz = Math.max(box.getMinZ() - eye.getZ(), Math.max(0.0D, eye.getZ() - box.getMaxZ()));
        double distanceSquared = dx * dx + dy * dy + dz * dz;
        return Double.isFinite(distanceSquared) && distanceSquared <= MAX_REACH_SQUARED;
    }
}
