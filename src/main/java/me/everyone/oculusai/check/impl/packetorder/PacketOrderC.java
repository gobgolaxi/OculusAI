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
 * PacketOrder (C) — Combat attack packet integrity:
 * 1. MultiAura: attacking 2 different entities in the exact same server tick.
 * 2. Illegal Use-Attack: attacking while actively using an item (eating/bow/shield).
 * 3. Post-Flying Attack: attack packet arriving immediately (< 10ms) after a movement packet consistently.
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

        int targetId = frame.intValue();
        long tick = frame.serverTick();
        int prevTarget = state.lastAttackTargetId();
        long prevTick = state.lastAttackTick();
        state.recordAttackTarget(targetId, tick);

        // 1. MultiAura: two distinct targets attacked in the same tick
        if (prevTick == tick && prevTarget != -1 && prevTarget != targetId) {
            return flagImmediate(
                    data,
                    tracker,
                    "multi_target=" + prevTarget + "," + targetId + " same_tick",
                    true,
                    false
            );
        }

        // 2. Attacking while actively using an item (eating/drinking/blocking/bow)
        if (state.isActivelyUsingItem()) {
            return flag(
                    data,
                    tracker,
                    1.25D,
                    "attack_while_using_item",
                    true,
                    false
            );
        }

        // 3. Post-Flying attack timing anomaly (< 8ms after movement packet)
        long sinceFlyingMs = (frame.timestampNanos() - state.lastFlyingNanos()) / 1_000_000L;
        if (state.lastFlyingNanos() > 0L && sinceFlyingMs >= 0L && sinceFlyingMs < 8L) {
            return flag(
                    data,
                    tracker,
                    0.85D,
                    "post_flying_attack=" + sinceFlyingMs + "ms",
                    false,
                    false
            );
        }

        reward(data, tracker);
        return null;
    }
}
