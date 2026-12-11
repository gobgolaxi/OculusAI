package me.everyone.oculusai.check.impl.packetorder;

import java.util.Locale;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.engine.CheckCategory;
import me.everyone.oculusai.check.engine.CheckState;
import me.everyone.oculusai.check.engine.FlagContext;
import me.everyone.oculusai.check.engine.PacketCheck;
import me.everyone.oculusai.check.engine.PacketFrame;
import me.everyone.oculusai.check.engine.ViolationTracker;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;

/**
 * Detects stall/flush patterns only when supported by excess client clock balance.
 * Arrival silence and batching alone are valid network behaviour.
 */
public final class PacketLagA extends PacketCheck {

    private static final long MIN_STALL_MS = 180L;
    private static final long MAX_STALL_MS = 8_000L;

    public PacketLagA(OculusAI plugin) {
        super(plugin, CheckCategory.PACKET_ORDER, "PacketLag", "A");
    }

    @Override
    public double defaultBufferThreshold() {
        return 1.5D;
    }

    @Override
    public double defaultBufferDecay() {
        return 0.25D;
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
        if (state.isExemptMovement() || player.isDead() || player.isInsideVehicle()
                || player.getGameMode() == GameMode.SPECTATOR) {
            return null;
        }

        long now = System.currentTimeMillis();

        // KeepAlive and attacks can continue while an idle client sends no positions.
        // A stall/flush alone is also indistinguishable from ordinary network jitter.
        if (!frame.isMovement()) {
            return null;
        }

        long prevMove = state.lastMovementMs();
        state.recordMovementMs(now);
        if (prevMove <= 0L) {
            return null;
        }

        long gap = now - prevMove;
        double stepDist = frame.hasPosition()
                ? Math.hypot(frame.x() - state.x(), frame.z() - state.z())
                : 0.0D;

        if (state.timerBalanceMs() <= 450.0D) {
            state.resetStallBurst();
            reward(data, tracker);
            return null;
        }

        // Require independent clock acceleration before treating a flush as abuse.
        // Start of a flush right after a stall
        if (gap >= MIN_STALL_MS && gap < MAX_STALL_MS) {
            state.beginStallBurst(gap, now);
            return null;
        }

        // Tight packet flush following a stall (each packet <= 18ms apart)
        if (state.stallBurstStartMs() > 0L) {
            if (gap <= 18L) {
                int burstCount = state.appendStallBurst(stepDist, now);
                double burstDist = state.stallBurstDist();
                long stallGap = state.lastStallGapMs();

                // Large blink flush (>= 4 flushed packets & >= 0.85 blocks displaced)
                if (burstCount >= 4 && burstDist >= 0.85D && stallGap >= 220L) {
                    int pulses = state.recordLagPulse(now);
                    state.resetStallBurst();
                    return flagImmediate(
                            data,
                            tracker,
                            String.format(Locale.US, "blink_burst gap=%dms pkts=%d dist=%.2f pulses=%d",
                                    stallGap, burstCount, burstDist, pulses),
                            false,
                            true
                    );
                }

                // Smaller rhythmic Pulse FakeLag (>= 3 pulses within 10s, each flushing >= 3 packets while moving)
                if (burstCount >= 3 && burstDist >= 0.40D) {
                    int pulses = state.recordLagPulse(now);
                    state.resetStallBurst();
                    if (pulses >= 3) {
                        return flagImmediate(
                                data,
                                tracker,
                                String.format(Locale.US, "pulse_lag gap=%dms pkts=%d dist=%.2f pulses=%d",
                                        stallGap, burstCount, burstDist, pulses),
                                false,
                                true
                        );
                    }
                    return flag(
                            data,
                            tracker,
                            0.75D,
                            String.format(Locale.US, "choke_flush gap=%dms pkts=%d dist=%.2f",
                                    stallGap, burstCount, burstDist),
                            false,
                            true
                    );
                }
            } else {
                state.resetStallBurst();
                reward(data, tracker);
            }
        } else {
            reward(data, tracker);
        }

        return null;
    }
}
