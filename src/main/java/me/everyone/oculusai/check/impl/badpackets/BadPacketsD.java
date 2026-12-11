package me.everyone.oculusai.check.impl.badpackets;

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
 * BadPackets (D) â€” Placement-angle heuristic suspended until clicked face/hit vector is available.
 */
public final class BadPacketsD extends PacketCheck {

    public BadPacketsD(OculusAI plugin) {
        super(plugin, CheckCategory.BAD_PACKETS, "BadPackets", "D");
    }

    @Override
    public double defaultBufferThreshold() {
        return 2.0D;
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
        // The placed-block center is not the point the player clicked. A legal
        // edge placement can be far from that direction; this frame has no clicked
        // face/hit vector, so it cannot establish a scaffold violation.
        return null;
    }
}
