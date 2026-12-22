package me.everyone.oculusai.check.impl.combat;

import java.util.List;
import java.util.Locale;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.engine.CheckCategory;
import me.everyone.oculusai.check.engine.CheckState;
import me.everyone.oculusai.check.engine.FlagContext;
import me.everyone.oculusai.check.engine.PacketCheck;
import me.everyone.oculusai.check.engine.PacketFrame;
import me.everyone.oculusai.check.engine.ViolationTracker;
import me.everyone.oculusai.player.combat.EntityTracker;
import me.everyone.oculusai.player.PlayerData;
import org.bukkit.entity.Player;

/**
 * CombatAngle (A) — Attacking a target without looking toward it (KillAura / SilentAim / MultiAura).
 */
public final class CombatAngleA extends PacketCheck {

    private static final double MIN_DISTANCE = 1.35D;
    private static final double MAX_ANGLE_DEG = 40.0D;

    public CombatAngleA(OculusAI plugin) {
        super(plugin, CheckCategory.COMBAT, "CombatAngle", "A");
    }

    @Override
    public double defaultBufferThreshold() {
        return 2.4D;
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
        if (frame.kind() != PacketFrame.Kind.ATTACK || state.isExemptMovement() || state.isMovementRecovering()) {
            return null;
        }
        int entityId = frame.intValue();
        EntityTracker.Tracked target = plugin.tracker().get(entityId);
        if (target == null || !target.playerLike()) {
            return null;
        }

        double eyeX = state.x();
        double eyeY = state.y() + (state.sneaking() ? 1.27D : 1.62D);
        double eyeZ = state.z();

        int ping = Math.max(0, player.getPing());
        long maxAgeMs = Math.min(750L, ping + 260L);
        long now = System.currentTimeMillis();

        // Evaluate current position + RTT-compensated target history with both current and previous-tick look.
        double bestAngle = Double.MAX_VALUE;
        double bestDist = 0.0D;
        double bestLimit = 180.0D;

        double[] yaws = buildRotations(state.yaw(), data.lastYaw());
        double[] pitches = buildRotations(state.pitch(), data.lastPitch());
        double travelSlack = Math.min(0.75D, ping * 0.004D + 0.22D);

        List<EntityTracker.Tracked> history = plugin.tracker().recent(entityId);
        for (EntityTracker.Tracked sample : history) {
            if (now - sample.at() > maxAgeMs) {
                continue;
            }
            if (target.worldId() != null && !target.worldId().equals(sample.worldId())) {
                continue;
            }
            double[] eval = evalSample(sample, eyeX, eyeY, eyeZ, yaws, pitches, travelSlack);
            if (eval == null) {
                // Inside MIN_DISTANCE during RTT window — close-quarters pass-through, skip.
                return null;
            }
            if (eval[0] < bestAngle) {
                bestAngle = eval[0];
                bestDist = eval[1];
                bestLimit = eval[2];
            }
        }

        double[] curEval = evalSample(target, eyeX, eyeY, eyeZ, yaws, pitches, travelSlack);
        if (curEval == null) {
            return null;
        }
        if (curEval[0] < bestAngle) {
            bestAngle = curEval[0];
            bestDist = curEval[1];
            bestLimit = curEval[2];
        }

        if (bestAngle > bestLimit) {
            double excess = bestAngle - bestLimit;
            double gain = excess > 25.0D ? 1.4D : (excess > 10.0D ? 0.95D : 0.55D);
            return flag(
                    data,
                    tracker,
                    gain,
                    String.format(Locale.US, "angle=%.1fdeg limit=%.1f dist=%.2f", bestAngle, bestLimit, bestDist),
                    true,
                    false
            );
        }
        reward(data, tracker);
        return null;
    }

    private static double[] buildRotations(float current, float previous) {
        if (Float.isFinite(previous) && Math.abs(previous - current) > 0.01F) {
            return new double[] { current, previous };
        }
        return new double[] { current };
    }

    private static double[] evalSample(
            EntityTracker.Tracked sample,
            double eyeX,
            double eyeY,
            double eyeZ,
            double[] yaws,
            double[] pitches,
            double travelSlack
    ) {
        double dx = sample.x() - eyeX;
        double dy = sample.centreY() - eyeY;
        double dz = sample.z() - eyeZ;
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist < MIN_DISTANCE) {
            return null;
        }
        double radius = Math.hypot(sample.width() / 2.0D, sample.height() / 2.0D);
        double hitboxAngle = Math.toDegrees(Math.asin(Math.min(1.0D, (radius + travelSlack) / dist)));
        double limit = MAX_ANGLE_DEG + hitboxAngle;

        double minAngle = Double.MAX_VALUE;
        for (int i = 0; i < yaws.length; i++) {
            double yawRad = Math.toRadians(yaws[i]);
            double pitchRad = Math.toRadians(pitches[Math.min(i, pitches.length - 1)]);
            double lookX = -Math.cos(pitchRad) * Math.sin(yawRad);
            double lookY = -Math.sin(pitchRad);
            double lookZ = Math.cos(pitchRad) * Math.cos(yawRad);
            double dot = (dx * lookX + dy * lookY + dz * lookZ) / dist;
            dot = Math.max(-1.0D, Math.min(1.0D, dot));
            double deg = Math.toDegrees(Math.acos(dot));
            if (deg < minAngle) {
                minAngle = deg;
            }
        }
        return new double[] { minAngle, dist, limit };
    }
}
