package me.everyone.oculusai.check.impl.combat;

import java.util.Locale;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.engine.CheckCategory;
import me.everyone.oculusai.check.engine.CheckState;
import me.everyone.oculusai.check.engine.world.EnvironmentSnapshot;
import me.everyone.oculusai.check.engine.FlagContext;
import me.everyone.oculusai.check.engine.PacketCheck;
import me.everyone.oculusai.check.engine.PacketFrame;
import me.everyone.oculusai.check.engine.ViolationTracker;
import me.everyone.oculusai.player.PlayerData;
import org.bukkit.entity.Player;

/**
 * CombatCriticals (A) — Packet Criticals (fake micro-hops on flat ground right before attacking).
 */
public final class CombatCriticalsA extends PacketCheck {

    public CombatCriticalsA(OculusAI plugin) {
        super(plugin, CheckCategory.COMBAT, "CombatCriticals", "A");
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
        EnvironmentSnapshot env = state.environment();
        if (env.inWater() || env.inLava() || env.onClimbable() || env.nearStairsOrSlab() || env.inWebOrSlowBlock()) {
            return null;
        }

        // Require a positive micro-hop from ground; zero dy also occurs at edges/landing.
        double dy = state.deltaY();
        double modY = state.y() - Math.floor(state.y());
        boolean tinyFakeAir = !state.onGround()
                && env.nearGround()
                && state.airTicks() <= 2
                && state.lastOnGround()
                && dy > 0.0001D && dy < 0.115D;

        if (tinyFakeAir) {
            return flag(
                    data,
                    tracker,
                    1.0D,
                    String.format(Locale.US, "packet_crit dy=%.4f modY=%.4f", dy, modY),
                    true,
                    false
            );
        }
        reward(data, tracker);
        return null;
    }
}
