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
 * BadPackets (B) â€” HeldItemSlot index outside the protocol range.
 */
public final class BadPacketsB extends PacketCheck {

    public BadPacketsB(OculusAI plugin) {
        super(plugin, CheckCategory.BAD_PACKETS, "BadPackets", "B");
    }

    @Override
    public double defaultBufferThreshold() {
        return 2.0D;
    }

    @Override
    public int defaultMaxVl() {
        return 5;
    }

    @Override
    public FlagContext onPacket(
            Player player,
            PlayerData data,
            CheckState state,
            PacketFrame frame,
            ViolationTracker tracker
    ) {
        if (frame.kind() != PacketFrame.Kind.HELD_ITEM_SLOT) {
            return null;
        }
        int slot = frame.intValue();
        state.lastHeldSlot(slot);

        if (slot < 0 || slot > 8) {
            return flagImmediate(data, tracker, "slot=" + slot + " (out of range)", true, false);
        }
        // Inventory corrections and protocol translators may repeat a valid slot.
        reward(data, tracker);
        return null;
    }
}
