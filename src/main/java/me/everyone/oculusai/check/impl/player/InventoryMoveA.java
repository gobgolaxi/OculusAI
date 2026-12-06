package me.everyone.oculusai.check.impl.player;

import java.util.Locale;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.engine.CheckCategory;
import me.everyone.oculusai.check.engine.CheckState;
import me.everyone.oculusai.check.engine.EnvironmentSnapshot;
import me.everyone.oculusai.check.engine.FlagContext;
import me.everyone.oculusai.check.engine.PacketCheck;
import me.everyone.oculusai.check.engine.PacketFrame;
import me.everyone.oculusai.check.engine.ViolationTracker;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.entity.Player;

/**
 * InventoryMove (A) — Detects taking/clicking items in inventory while movement does not stop
 * (active sprinting, non-decelerating walking, jumping, or rotating camera in GUI),
 * plus inhuman sub-20ms multi-slot click bursts.
 */
public final class InventoryMoveA extends PacketCheck {

    public InventoryMoveA(OculusAI plugin) {
        super(plugin, CheckCategory.PLAYER, "InventoryMove", "A");
    }

    @Override
    public double defaultBufferThreshold() {
        return 1.5D;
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
        return null;
    }

    public FlagContext checkInventoryClick(
            Player player,
            PlayerData data,
            CheckState state,
            int rawSlot,
            ViolationTracker tracker
    ) {
        long now = System.currentTimeMillis();
        long prevMs = state.lastInvClickMs();
        int prevSlot = state.lastInvClickSlot();
        state.recordInvClick(now, rawSlot);

        EnvironmentSnapshot env = state.environment();
        if (!state.isExemptMovement() && !env.onIce() && state.iceTicks() == 0
                && !env.inWater() && !env.inLava() && !player.isInsideVehicle()) {
            double horiz = state.horizontalSpeed();
            double prevHoriz = state.lastHorizontalSpeed();
            boolean notDecelerating = horiz >= prevHoriz - 0.012D;

            // 1. Sprinting or walking without decelerating while taking/clicking items in inventory
            if (horiz > 0.125D && (state.sprinting() || notDecelerating)) {
                return flag(
                        data,
                        tracker,
                        1.0D,
                        String.format(Locale.US, "invmove speed=%.3f prev=%.3f sprint=%s",
                                horiz, prevHoriz, state.sprinting()),
                        true,
                        false
                );
            }

            // 2. Jumping while clicking inventory
            if (state.deltaY() > 0.35D && !state.onGround()) {
                return flagImmediate(
                        data,
                        tracker,
                        String.format(Locale.US, "invmove_jump dy=%.3f", state.deltaY()),
                        true,
                        false
                );
            }

            // 3. Rotating camera while clicking inventory (impossible in vanilla GUI)
            float dyaw = Math.abs(state.yaw() - state.lastYaw());
            if (dyaw > 180.0F) {
                dyaw = 360.0F - dyaw;
            }
            float dpitch = Math.abs(state.pitch() - state.lastPitch());
            if (dyaw > 2.5F || dpitch > 2.5F) {
                return flag(
                        data,
                        tracker,
                        1.0D,
                        String.format(Locale.US, "invmove_look dyaw=%.1f dpitch=%.1f", dyaw, dpitch),
                        true,
                        false
                );
            }
        }

        if (prevMs > 0L && prevSlot != rawSlot && (now - prevMs) < 20L) {
            return flag(
                    data,
                    tracker,
                    0.85D,
                    "fast_click=" + (now - prevMs) + "ms",
                    true,
                    false
            );
        }

        reward(data, tracker);
        return null;
    }
}
