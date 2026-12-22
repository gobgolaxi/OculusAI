package me.everyone.oculusai.player.combat;

import org.bukkit.Location;
import org.bukkit.util.BoundingBox;

/** Shared eye-to-hitbox melee distance helpers for real entities and packet-only NPCs. */
public final class MeleeReach {
    public static final double DEFAULT_MAX_REACH = 3.45D;

    private MeleeReach() {
    }

    public static double distance(Location eye, BoundingBox box) {
        double dx = Math.max(box.getMinX() - eye.getX(), Math.max(0.0D, eye.getX() - box.getMaxX()));
        double dy = Math.max(box.getMinY() - eye.getY(), Math.max(0.0D, eye.getY() - box.getMaxY()));
        double dz = Math.max(box.getMinZ() - eye.getZ(), Math.max(0.0D, eye.getZ() - box.getMaxZ()));
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    public static boolean withinReach(Location eye, BoundingBox box) {
        return withinReach(eye, box, DEFAULT_MAX_REACH);
    }

    public static boolean withinReach(Location eye, BoundingBox box, double maxReach) {
        double dist = distance(eye, box);
        return Double.isFinite(dist) && dist <= maxReach;
    }
}
