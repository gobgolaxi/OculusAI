package me.everyone.oculusai.check.impl.combat;

import java.util.Locale;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.engine.CheckCategory;
import me.everyone.oculusai.check.engine.CheckState;
import me.everyone.oculusai.check.engine.FlagContext;
import me.everyone.oculusai.check.engine.PacketCheck;
import me.everyone.oculusai.check.engine.PacketFrame;
import me.everyone.oculusai.check.engine.ViolationTracker;
import me.everyone.oculusai.util.player.EntityTracker;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.entity.Player;

/**
 * CombatAngle (A) — Attacking a target without looking toward it (KillAura / SilentAim / MultiAura).
 */
public final class CombatAngleA extends PacketCheck {

    private static final double MIN_DISTANCE = 1.15D;
    private static final double MAX_ANGLE_DEG = 58.0D;

    public CombatAngleA(OculusAI plugin) {
        super(plugin, CheckCategory.COMBAT, "CombatAngle", "A");
    }

    @Override
    public double defaultBufferThreshold() {
        return 2.0D;
    }

    @Override
    public double defaultBufferDecay() {
        return 0.4D;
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
        EntityTracker.Tracked target = plugin.tracker().get(frame.intValue());
        if (target == null || !target.playerLike()) {
            return null;
        }

        double eyeY = state.y() + (state.sneaking() ? 1.27D : 1.62D);
        double dx = target.x() - state.x();
        double dy = target.centreY() - eyeY;
        double dz = target.z() - state.z();
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist < MIN_DISTANCE) {
            return null;
        }

        double yawRad = Math.toRadians(state.yaw());
        double pitchRad = Math.toRadians(state.pitch());
        double lookX = -Math.cos(pitchRad) * Math.sin(yawRad);
        double lookY = -Math.sin(pitchRad);
        double lookZ = Math.cos(pitchRad) * Math.cos(yawRad);

        double dot = (dx * lookX + dy * lookY + dz * lookZ) / dist;
        dot = Math.max(-1.0D, Math.min(1.0D, dot));
        double angleDeg = Math.toDegrees(Math.acos(dot));

        // The player can aim at the edge of the hitbox, rather than its centre.
        // Allow target travel during the client interpolation/ping window as well.
        double radius = Math.hypot(target.width() / 2.0D, target.height() / 2.0D);
        double travelSlack = Math.min(1.0D, Math.max(0, player.getPing()) * 0.005D + 0.3D);
        double hitboxAngle = Math.toDegrees(Math.asin(Math.min(1.0D, (radius + travelSlack) / dist)));
        if (angleDeg > MAX_ANGLE_DEG + hitboxAngle) {
            return flag(
                    data,
                    tracker,
                    1.0D,
                    String.format(Locale.US, "angle=%.1fdeg dist=%.2f", angleDeg, dist),
                    true,
                    false
            );
        }
        reward(data, tracker);
        return null;
    }
}
