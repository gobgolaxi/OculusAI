package me.everyone.oculusai.check.impl.packetorder;

import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.engine.CheckCategory;
import me.everyone.oculusai.check.engine.CheckState;
import me.everyone.oculusai.check.engine.FlagContext;
import me.everyone.oculusai.check.engine.PacketCheck;
import me.everyone.oculusai.check.engine.PacketFrame;
import me.everyone.oculusai.check.engine.ViolationTracker;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.entity.Player;

/**
 * PacketOrder (B) — Excessive movement packets within a single server tick (Timer / Blink burst).
 */
public final class PacketOrderB extends PacketCheck {

    private static final int MAX_FLYING_PER_TICK = 8;

    public PacketOrderB(OculusAI plugin) {
        super(plugin, CheckCategory.PACKET_ORDER, "PacketOrder", "B");
    }

    @Override
    public boolean experimental() {
        return true;
    }

    @Override
    public double defaultBufferThreshold() {
        return 4.0D;
    }

    @Override
    public double defaultBufferDecay() {
        return 0.5D;
    }

    @Override
    public int defaultMaxVl() {
        return 12;
    }

    @Override
    public FlagContext onPacket(
            Player player,
            PlayerData data,
            CheckState state,
            PacketFrame frame,
            ViolationTracker tracker
    ) {
        if (!frame.isMovement() || state.isExemptMovement()) {
            return null;
        }
        int count = state.flyingPacketsThisTick();
        if (count > MAX_FLYING_PER_TICK) {
            return flag(
                    data,
                    tracker,
                    1.0D,
                    "flying_burst=" + count + "/tick",
                    false,
                    false
            );
        }
        reward(data, tracker);
        return null;
    }
}
