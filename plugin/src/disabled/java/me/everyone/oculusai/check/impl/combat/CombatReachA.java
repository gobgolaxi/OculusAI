package me.everyone.oculusai.check.impl.combat;

import java.util.Locale;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.engine.CheckCategory;
import me.everyone.oculusai.check.engine.CheckState;
import me.everyone.oculusai.check.engine.FlagContext;
import me.everyone.oculusai.check.engine.PacketCheck;
import me.everyone.oculusai.check.engine.PacketFrame;
import me.everyone.oculusai.check.engine.ViolationTracker;
import me.everyone.oculusai.player.combat.MeleeReach;
import me.everyone.oculusai.player.combat.EntityTracker;
import org.bukkit.Location;
import org.bukkit.util.BoundingBox;
import java.util.List;
import me.everyone.oculusai.player.PlayerData;
import org.bukkit.GameMode;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;

/**
 * CombatReach (A) — Latency-aware melee reach validation.
 * Allows sprint + network interpolation slack so legitimate sprint hits register cleanly,
 * while flagging and cancelling blatant reach violations.
 */
public final class CombatReachA extends PacketCheck {

    private static final double BASE_REACH = 3.08D;
    private static final double SPRINT_SLACK = 0.08D;
    private static final double MAX_PING_SLACK = 0.18D;

    public CombatReachA(OculusAI plugin) {
        super(plugin, CheckCategory.COMBAT, "CombatReach", "A");
    }

    @Override
    public double defaultBufferThreshold() {
        return 1.6D;
    }

    @Override
    public double defaultBufferDecay() {
        return 0.35D;
    }

    @Override
    public int defaultMaxVl() {
        return 8;
    }

    @Override
    public FlagContext onPacket(
            Player player,
            PlayerData data,
            CheckState state,
            PacketFrame frame,
            ViolationTracker tracker
    ) {
        return null;
    }

    public FlagContext checkReach(
            Player attacker,
            PlayerData data,
            Entity victim,
            ViolationTracker tracker
    ) {
        if (attacker == null || victim == null || attacker.equals(victim)
                || attacker.getGameMode() == GameMode.CREATIVE) {
            return null;
        }
        if (!attacker.getWorld().equals(victim.getWorld())) {
            return null;
        }

        int pingMs = safePing(attacker);
        long now = System.currentTimeMillis();
        Location eye = attacker.getEyeLocation();
        List<EntityTracker.Tracked> targetHistory = plugin.tracker().recent(victim.getEntityId());
        double dist = compensatedDistance(eye, victim.getBoundingBox(), targetHistory, now, pingMs);
        if (dist > BASE_REACH && !targetHistory.isEmpty()) {
            dist = Math.min(dist, pairedDistance(eye, attacker.getEyeHeight(),
                    plugin.tracker().recent(attacker.getEntityId()), targetHistory, now, pingMs));
        }
        if (!Double.isFinite(dist)) {
            return null;
        }

        double limit = baseReach(attacker)
                + (attacker.isSprinting() ? SPRINT_SLACK : 0.0D)
                + Math.min(MAX_PING_SLACK, Math.max(0, pingMs) * 0.0012D);

        if (dist > limit) {
            double excess = dist - limit;
            double gain = excess > 0.35D ? 1.75D : (excess > 0.15D ? 1.0D : 0.60D);
            return flag(
                    data,
                    tracker,
                    gain,
                    String.format(Locale.US, "reach=%.3f limit=%.2f (+%.3f) ping=%dms", dist, limit, excess, pingMs),
                    true,
                    false
            );
        }

        reward(data, tracker);
        return null;
    }

    static double compensatedDistance(Location eye, BoundingBox current,
            List<EntityTracker.Tracked> history, long now, int pingMs) {
        double ex = eye.getX();
        double ey = eye.getY();
        double ez = eye.getZ();
        double distance = distanceToAabb(ex, ey, ez,
                current.getMinX(), current.getMinY(), current.getMinZ(),
                current.getMaxX(), current.getMaxY(), current.getMaxZ());
        if (eye.getWorld() == null || history.isEmpty()) {
            return distance;
        }
        var worldId = eye.getWorld().getUID();
        // Bound uncertainty to the recent RTT plus client interpolation. Never
        // reuse another world's box or the full one-second tracking history.
        long window = Math.min(350L, Math.max(0, pingMs) + 100L);
        for (int i = 0, n = history.size(); i < n; i++) {
            EntityTracker.Tracked sample = history.get(i);
            long age = now - sample.at();
            if (age < 0 || age > window || !worldId.equals(sample.worldId())) continue;
            double half = sample.width() * 0.5D;
            double d = distanceToAabb(ex, ey, ez,
                    sample.x() - half, sample.y(), sample.z() - half,
                    sample.x() + half, sample.y() + sample.height(), sample.z() + half);
            if (d < distance) distance = d;
        }
        return distance;
    }

    static double pairedDistance(Location eye, double eyeHeight, List<EntityTracker.Tracked> attackers,
                                 List<EntityTracker.Tracked> victims, long now, int pingMs) {
        if (eye.getWorld() == null || attackers.isEmpty() || victims.isEmpty()) return Double.POSITIVE_INFINITY;
        var worldId = eye.getWorld().getUID();
        long targetWindow = Math.min(350L, Math.max(0, pingMs) + 100L);
        double best = Double.POSITIVE_INFINITY;
        for (int i = 0, na = attackers.size(); i < na; i++) {
            var origin = attackers.get(i);
            long age = now - origin.at();
            if (age < 0 || age > 100L || !worldId.equals(origin.worldId())) continue;
            double ox = origin.x();
            double oy = origin.y() + eyeHeight;
            double oz = origin.z();
            for (int j = 0, nv = victims.size(); j < nv; j++) {
                var target = victims.get(j);
                long targetAge = now - target.at();
                if (targetAge < 0 || targetAge > targetWindow
                        || Math.abs(target.at() - origin.at()) > 30L || !worldId.equals(target.worldId())) continue;
                double half = target.width() * 0.5D;
                double d = distanceToAabb(ox, oy, oz,
                        target.x() - half, target.y(), target.z() - half,
                        target.x() + half, target.y() + target.height(), target.z() + half);
                if (d < best) best = d;
            }
        }
        return best;
    }

    private static double distanceToAabb(
            double x, double y, double z,
            double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ
    ) {
        double dx = x < minX ? minX - x : (x > maxX ? x - maxX : 0.0D);
        double dy = y < minY ? minY - y : (y > maxY ? y - maxY : 0.0D);
        double dz = z < minZ ? minZ - z : (z > maxZ ? z - maxZ : 0.0D);
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static final class ReachAttribute {
        private static final org.bukkit.attribute.Attribute ENTITY_RANGE = entityRangeAttribute();
    }

    private static org.bukkit.attribute.Attribute entityRangeAttribute() {
        for (String name : List.of("ENTITY_INTERACTION_RANGE", "PLAYER_ENTITY_INTERACTION_RANGE")) {
            try {
                return org.bukkit.attribute.Attribute.valueOf(name);
            } catch (IllegalArgumentException unavailable) {
                // Older Bukkit versions do not expose this attribute.
            }
        }
        return null;
    }

    private static double baseReach(Player attacker) {
        var attribute = ReachAttribute.ENTITY_RANGE;
        var range = attribute == null ? null : attacker.getAttribute(attribute);
        return range == null ? BASE_REACH : Math.max(BASE_REACH, range.getValue() + 0.4D);
    }

    private static int safePing(Player player) {
        try {
            return player.getPing();
        } catch (Throwable ignored) {
            return 0;
        }
    }
}
