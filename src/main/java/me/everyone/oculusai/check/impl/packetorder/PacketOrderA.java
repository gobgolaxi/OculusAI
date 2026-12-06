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
 * PacketOrder (A) — Attack sent without a matching arm swing packet in the same tick (NoSwing / invalid order).
 */
public final class PacketOrderA extends PacketCheck {

    public PacketOrderA(OculusAI plugin) {
        super(plugin, CheckCategory.PACKET_ORDER, "PacketOrder", "A");
    }

    @Override
    public double defaultBufferThreshold() {
        return 3.0D;
    }

    @Override
    public double defaultBufferDecay() {
        return 0.5D;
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
        if (frame.kind() == PacketFrame.Kind.ARM_ANIMATION) {
            state.swungSinceFlying(true);
            return null;
        }
        if (frame.kind() == PacketFrame.Kind.ATTACK) {
            state.attackedSinceFlying(true);
            return null;
        }
        if (frame.isMovement()) {
            // Checked at end-of-tick boundary when the next movement packet arrives
            // (in modern MC 1.9+, ARM_ANIMATION is sent right after USE_ENTITY within the same tick)
            if (state.attackedSinceFlying() && !state.swungSinceFlying()) {
                return flag(data, tracker, 1.0D, "attack without arm swing", false, false);
            }
            if (state.attackedSinceFlying()) {
                reward(data, tracker);
            }
        }
        return null;
    }
}
