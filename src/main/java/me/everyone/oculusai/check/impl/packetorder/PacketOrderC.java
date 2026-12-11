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
 * Attack observation only: arrival tick and sampled item-use state cannot establish
 * an invalid client sequence without protocol acknowledgements.
 */
public final class PacketOrderC extends PacketCheck {

    public PacketOrderC(OculusAI plugin) {
        super(plugin, CheckCategory.PACKET_ORDER, "PacketOrder", "C");
    }

    @Override
    public double defaultBufferThreshold() {
        return 2.0D;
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
        if (frame.kind() != PacketFrame.Kind.ATTACK) {
            return null;
        }

        // A server tick can contain multiple delayed client ticks. Item-use state
        // is sampled asynchronously and can lag a legitimate release-and-attack.
        // Neither observation proves an invalid client sequence.
        state.recordAttackTarget(frame.intValue(), frame.serverTick());
        reward(data, tracker);
        return null;
    }
}
