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
 * BadPackets (C) — Self-interaction / self-attack packet targeting own entity ID.
 */
public final class BadPacketsC extends PacketCheck {

    public BadPacketsC(OculusAI plugin) {
        super(plugin, CheckCategory.BAD_PACKETS, "BadPackets", "C");
    }

    @Override
    public int defaultMaxVl() {
        return 3;
    }

    @Override
    public FlagContext onPacket(
            Player player,
            PlayerData data,
            CheckState state,
            PacketFrame frame,
            ViolationTracker tracker
    ) {
        if (frame.kind() != PacketFrame.Kind.ATTACK && frame.kind() != PacketFrame.Kind.INTERACT) {
            return null;
        }
        if (frame.intValue() == data.entityId()) {
            return flagImmediate(data, tracker, "self target id=" + frame.intValue(), true, false);
        }
        return null;
    }
}
