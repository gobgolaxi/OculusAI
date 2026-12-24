package me.everyone.oculusai.check.impl.simulation;

import java.util.Locale;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.engine.CheckCategory;
import me.everyone.oculusai.check.engine.CheckState;
import me.everyone.oculusai.check.engine.FlagContext;
import me.everyone.oculusai.check.engine.physics.MovementPrediction;
import me.everyone.oculusai.check.engine.PacketCheck;
import me.everyone.oculusai.check.engine.PacketFrame;
import me.everyone.oculusai.check.engine.physics.SimulationEngine;
import me.everyone.oculusai.check.engine.ViolationTracker;
import me.everyone.oculusai.player.PlayerData;
import org.bukkit.entity.Player;

/**
 * Unified strict Minecraft physics Simulation check (horizontal + vertical/gravity).
 * Detects minimal deviations from predicted vanilla movement and applies either
 * HORIZONTAL setback (speed/strafe/water/ladder) or AIR_GRAVITY forced fall (fly/hover/highjump).
 */
public final class SimulationA extends PacketCheck {

    private static final int VERTICAL = 1;
    private static final int HORIZONTAL = 2;
    private static final double HORIZONTAL_TOLERANCE = 0.010D;
    private static final double VERTICAL_TOLERANCE = 0.012D;
    private static final double TIMER_BALANCE_LIMIT_MS = 550.0D;

    private final SimulationEngine engine;

    public SimulationA(OculusAI plugin, SimulationEngine engine) {
        super(plugin, CheckCategory.SIMULATION, "Simulation", "A");
        this.engine = engine;
    }

    @Override
    public double defaultBufferThreshold() {
        return 1.0D;
    }

    @Override
    public double defaultBufferDecay() {
        return 0.25D;
    }

    @Override
    public int defaultMaxVl() {
        return 10;
    }

    @Override
    public FlagContext onPacket(
            Player player,
            PlayerData data,
            CheckState state,
            PacketFrame frame,
            ViolationTracker tracker
    ) {
        if (frame.kind() == PacketFrame.Kind.ATTACK) {
            if (state.isExemptMovement() || state.isMovementRecovering()) {
                return null;
            }
            var target = plugin.tracker().get(frame.intValue());
            boolean playerLike = target != null && target.playerLike();
            boolean multiTarget = state.recordAttackForSimulation(frame.intValue(), frame.timestampNanos(), playerLike);
            if (multiTarget) {
                return flagWithSetback(
                        data,
                        tracker,
                        1.8D,
                        "ctx=multiaura target=" + frame.intValue(),
                        false,
                        FlagContext.SetbackMode.HORIZONTAL,
                        0.0D
                );
            }
            if (state.isActivelyUsingItem()) {
                return flagWithSetback(
                        data,
                        tracker,
                        1.4D,
                        "ctx=use_attack target=" + frame.intValue(),
                        false,
                        FlagContext.SetbackMode.HORIZONTAL,
                        0.0D
                );
            }
            return null;
        }

        if (!frame.isMovement()) {
            return null;
        }

        // Slow arrivals alone cannot distinguish network delays from a slow client clock.
        double timerBal = state.recordTimerPacket(frame.timestampNanos());
        if (timerBal > TIMER_BALANCE_LIMIT_MS && !state.isExemptMovement()
                && !state.isMovementRecovering()
                && !state.isElytraTransition(frame.timestampNanos())) {
            state.resetTimerBalance();
            state.confirmSimulationDeviation(0);
            return flagWithSetback(
                    data,
                    tracker,
                    0.85D,
                    String.format(Locale.US, "ctx=timer balance=+%.0fms", timerBal),
                    false,
                    FlagContext.SetbackMode.HORIZONTAL,
                    0.0D
            );
        }
        if (!frame.hasPosition() || !state.hasConsecutivePositions() || state.isMovementRecovering()) {
            state.confirmSimulationDeviation(0);
            return null;
        }
        MovementPrediction pred = engine.predict(player, state);
        if (pred.exempt()) {
            state.confirmSimulationDeviation(0);
            return null;
        }

        boolean badVert = pred.exceededVertical(VERTICAL_TOLERANCE);
        boolean badHoriz = pred.exceededHorizontal(HORIZONTAL_TOLERANCE);
        // Cumulative speed-drift integrator catches tiny +3%..+15% ground/air speed boosts
        // that stay below per-tick HORIZONTAL_TOLERANCE due to 0.91 air friction.
        // Cap per-tick contribution so a single-tick anomaly cannot bypass 2-tick confirmation.
        double driftSum = state.recordHorizontalDrift(Math.min(pred.horizontalOffset(), 0.005D));
        boolean driftExceeded = driftSum >= 0.012D;

        int confirmed = state.confirmSimulationDeviation((badVert ? VERTICAL : 0) | (badHoriz ? HORIZONTAL : 0));

        if ((confirmed & VERTICAL) != 0) {
            double excess = pred.verticalExcess();
            double gain = excess < 0.12D
                    ? 0.80D
                    : Math.min(3.0D, 1.0D + excess * 8.0D);
            return flagWithSetback(
                    data,
                    tracker,
                    gain,
                    String.format(
                            Locale.US,
                            "ctx=%s dy=%.4f pred=%.4f (+%.4f)",
                            pred.context(),
                            pred.actualDeltaY(),
                            pred.predictedDeltaY(),
                            excess
                    ),
                    false,
                    FlagContext.SetbackMode.AIR_GRAVITY,
                    pred.predictedDeltaY()
            );
        }

        if ((confirmed & HORIZONTAL) != 0
                || driftExceeded
                || (badHoriz && ("antikb".equals(pred.context())
                        || "noslow".equals(pred.context())
                        || "sneak_speed".equals(pred.context())
                        || "omnisprint".equals(pred.context())))) {
            double offset = Math.max(pred.horizontalOffset(), driftSum);
            if (driftExceeded) {
                state.resetHorizontalDrift();
            }
            double gain = offset < 0.08D
                    ? 1.0D
                    : Math.min(3.0D, 1.0D + offset * 10.0D);
            String baseCtx = pred.context();
            if ("fall_slow".equals(baseCtx) || "fall_fast".equals(baseCtx)
                    || "jump_high".equals(baseCtx) || "jump_low".equals(baseCtx)
                    || "jump_fast".equals(baseCtx)) {
                baseCtx = state.onGround() ? "ground" : "air";
            }
            String ctx = (driftExceeded && !badHoriz) ? (baseCtx + "_drift") : baseCtx;
            return flagWithSetback(
                    data,
                    tracker,
                    gain,
                    String.format(
                            Locale.US,
                            "ctx=%s offset=+%.4f (act=%.4f max=%.4f)",
                            ctx,
                            offset,
                            pred.actualHorizontalSpeed(),
                            pred.maxHorizontalSpeed()
                    ),
                    false,
                    FlagContext.SetbackMode.HORIZONTAL,
                    0.0D
            );
        }

        reward(data, tracker);
        return null;
    }
}
