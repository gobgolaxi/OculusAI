package me.everyone.oculusai.check.impl.badpackets;

import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.engine.CheckCategory;
import me.everyone.oculusai.check.engine.CheckState;
import me.everyone.oculusai.check.engine.FlagContext;
import me.everyone.oculusai.check.engine.PacketCheck;
import me.everyone.oculusai.check.engine.PacketFrame;
import me.everyone.oculusai.check.engine.ViolationTracker;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

/**
 * BadPackets (F) â€” Support-state heuristic suspended until pre-placement state is available.
 */
public final class BadPacketsF extends PacketCheck {

    public BadPacketsF(OculusAI plugin) {
        super(plugin, CheckCategory.BAD_PACKETS, "BadPackets", "F");
    }

    @Override
    public int defaultMaxVl() {
        return 6;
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

    public FlagContext checkBlockPlace(
            PlayerData data,
            Block placed,
            Block against,
            ViolationTracker tracker
    ) {
        if (placed == null || against == null) {
            return null;
        }
        // Bukkit exposes the world after placement. The support may already be
        // replaced (waterlogging, multi-block placement or another plugin). Without
        // the original use-on packet and pre-placement block state this is not proof
        // of AirPlace; do not cancel a legal placement based on the resulting block.
        return null;
    }
}
