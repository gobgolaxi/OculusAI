package me.everyone.oculusai.check.impl.combat;

import java.util.Locale;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.engine.CheckCategory;
import me.everyone.oculusai.check.engine.CheckState;
import me.everyone.oculusai.check.engine.FlagContext;
import me.everyone.oculusai.check.engine.PacketCheck;
import me.everyone.oculusai.check.engine.PacketFrame;
import me.everyone.oculusai.check.engine.ViolationTracker;
import me.everyone.oculusai.util.player.MeleeReach;
import me.everyone.oculusai.util.player.EntityTracker;
import org.bukkit.Location;
import org.bukkit.util.BoundingBox;
import java.util.List;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.GameMode;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;

/**
 * CombatReach (A) — Latency-aware melee reach validation.
 * Allows sprint + network interpolation slack so legitimate sprint hits register cleanly,
 * while flagging and cancelling blatant reach violations.
 */
public final class CombatReachA extends PacketCheck {

    private static final double BASE_REACH = 3.40D;
    private static final double SPRINT_SLACK = 0.15D;
    private static final double MAX_PING_SLACK = 0.35D;

    public CombatReachA(OculusAI plugin) {
        super(plugin, CheckCategory.COMBAT, "CombatReach", "A");
    }

    @Override
    public double defaultBufferThreshold() {
        return 1.5D;
    }

    @Override
    public double defaultBufferDecay() {
        return 0.45D;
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
                + Math.min(MAX_PING_SLACK, Math.max(0, pingMs) * 0.0025D);

        if (dist > limit) {
            double excess = dist - limit;
            double gain = excess > 0.45D ? 1.5D : 1.0D;
            return flag(
                    data,
                    tracker,
                    gain,
                    String.format(Locale.US, "reach=%.2f limit=%.2f ping=%dms", dist, limit, pingMs),
                    true,
                    false
            );
        }

        reward(data, tracker);
        return null;
    }

    public void enforce(EntityDamageByEntityEvent event) {
        if (event.getCause() != DamageCause.ENTITY_ATTACK) {
            return;
        }
        if (!(event.getDamager() instanceof Player attacker) || attacker.getGameMode() == GameMode.CREATIVE) {
            return;
        }
        double limit = baseReach(attacker) + (attacker.isSprinting() ? SPRINT_SLACK : 0.0D)
                + Math.min(MAX_PING_SLACK, Math.max(0, safePing(attacker)) * 0.0025D);
        if (!attacker.getWorld().equals(event.getEntity().getWorld())
                || compensatedDistance(attacker.getEyeLocation(), event.getEntity().getBoundingBox(),
                    plugin.tracker().recent(event.getEntity().getEntityId()),
                    System.currentTimeMillis(), safePing(attacker)) > limit) {
            event.setCancelled(true);
        }
    }

    static double compensatedDistance(Location eye, BoundingBox current,
            List<EntityTracker.Tracked> history, long now, int pingMs) {
        double distance = MeleeReach.distance(eye, current);
        // Bound uncertainty to the recent RTT plus client interpolation. Never
        // reuse another world's box or the full one-second tracking history.
        long window = Math.min(350L, Math.max(0, pingMs) + 100L);
        for (EntityTracker.Tracked sample : history) {
            long age = now - sample.at();
            if (age < 0 || age > window || eye.getWorld() == null
                    || !eye.getWorld().getUID().equals(sample.worldId())) continue;
            double half = sample.width() / 2.0D;
            BoundingBox box = new BoundingBox(sample.x() - half, sample.y(), sample.z() - half,
                    sample.x() + half, sample.y() + sample.height(), sample.z() + half);
            distance = Math.min(distance, MeleeReach.distance(eye, box));
        }
        return distance;
    }

    static double pairedDistance(Location eye, double eyeHeight, List<EntityTracker.Tracked> attackers,
                                 List<EntityTracker.Tracked> victims, long now, int pingMs) {
        if (eye.getWorld() == null) return Double.POSITIVE_INFINITY;
        var worldId = eye.getWorld().getUID();
        long targetWindow = Math.min(350L, Math.max(0, pingMs) + 100L);
        double best = Double.POSITIVE_INFINITY;
        for (var origin : attackers) {
            long age = now - origin.at();
            if (age < 0 || age > 100L || !worldId.equals(origin.worldId())) continue;
            Location historicalEye = new Location(eye.getWorld(), origin.x(), origin.y() + eyeHeight, origin.z());
            for (var target : victims) {
                long targetAge = now - target.at();
                if (targetAge < 0 || targetAge > targetWindow
                        || Math.abs(target.at() - origin.at()) > 30L || !worldId.equals(target.worldId())) continue;
                double half = target.width() / 2.0D;
                BoundingBox box = new BoundingBox(target.x() - half, target.y(), target.z() - half,
                        target.x() + half, target.y() + target.height(), target.z() + half);
                best = Math.min(best, MeleeReach.distance(historicalEye, box));
            }
        }
        return best;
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
