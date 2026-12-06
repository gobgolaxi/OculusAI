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
import org.bukkit.GameMode;
import org.bukkit.entity.Player;

/**
 * CombatReach (A) — Packet-level attack distance sanity check using thread-safe EntityTracker.
 */
public final class CombatReachA extends PacketCheck {

    private static final double SURVIVAL_MAX_REACH = 3.55D;
    private static final double CREATIVE_MAX_REACH = 5.65D;

    public CombatReachA(OculusAI plugin) {
        super(plugin, CheckCategory.COMBAT, "CombatReach", "A");
    }

    @Override
    public boolean experimental() {
        return true;
    }

    @Override
    public double defaultBufferThreshold() {
        return 3.0D;
    }

    @Override
    public double defaultBufferDecay() {
        return 0.4D;
    }

    @Override
    public int defaultMaxVl() {
        return 10;
    }

    @Override
    public FlagContext onPacket(
            Player player,
            PlayerData data,
            CheckState state,
            PacketFrame frame,
            ViolationTracker tracker
    ) {
        if (frame.kind() != PacketFrame.Kind.ATTACK || state.isExemptMovement()) {
            return null;
        }
        EntityTracker.Tracked target = plugin.tracker().get(frame.intValue());
        if (target == null || !target.playerLike()) {
            return null;
        }
        double eyeY = state.y() + (state.sneaking() ? 1.27D : 1.62D);
        double dx = state.x() - target.x();
        double dy = eyeY - target.centreY();
        double dz = state.z() - target.z();
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz) - (target.width() * 0.5D);

        double limit = player.getGameMode() == GameMode.CREATIVE ? CREATIVE_MAX_REACH : SURVIVAL_MAX_REACH;
        if (dist > limit) {
            return flag(
                    data,
                    tracker,
                    1.0D,
                    String.format(Locale.US, "reach=%.2f limit=%.2f", dist, limit),
                    false,
                    false
            );
        }
        reward(data, tracker);
        return null;
    }
}
