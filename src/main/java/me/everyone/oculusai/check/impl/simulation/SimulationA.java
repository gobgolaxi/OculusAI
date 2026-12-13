package me.everyone.oculusai.check.impl.simulation;

import java.util.Locale;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.engine.CheckCategory;
import me.everyone.oculusai.check.engine.CheckState;
import me.everyone.oculusai.check.engine.FlagContext;
import me.everyone.oculusai.check.engine.MovementPrediction;
import me.everyone.oculusai.check.engine.PacketCheck;
import me.everyone.oculusai.check.engine.PacketFrame;
import me.everyone.oculusai.check.engine.SimulationEngine;
import me.everyone.oculusai.check.engine.ViolationTracker;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.entity.Player;

/**
 * Unified strict Minecraft physics Simulation check (horizontal + vertical/gravity).
 * Detects minimal deviations from predicted vanilla movement and applies either
 * HORIZONTAL setback (speed/strafe/water/ladder) or AIR_GRAVITY forced fall (fly/hover/highjump).
 */
public final class SimulationA extends PacketCheck {

    private static final int VERTICAL = 1;
    private static final int HORIZONTAL = 2;
    private static final double HORIZONTAL_TOLERANCE = 0.028D;
    private static final double VERTICAL_TOLERANCE = 0.022D;
    private static final double TIMER_BALANCE_LIMIT_MS = 450.0D;

    private final SimulationEngine engine;

    public SimulationA(OculusAI plugin, SimulationEngine engine) {
        super(plugin, CheckCategory.SIMULATION, "Simulation", "A");
        this.engine = engine;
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
        if (!frame.isMovement()) {
            return null;
        }

        // Timer check (token-bucket balance: detects any game-clock acceleration >= ~1.04x)
        double timerBal = state.recordTimerPacket(frame.timestampNanos());
        if (timerBal > TIMER_BALANCE_LIMIT_MS && !state.isExemptMovement()
                && !state.isElytraTransition(frame.timestampNanos())) {
            state.resetTimerBalance();
            state.confirmSimulationDeviation(0);
            return flagWithSetback(
                    data,
                    tracker,
                    1.6D,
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

        if ((confirmed & HORIZONTAL) != 0 || (badHoriz && "antikb".equals(pred.context()))) {
            double offset = pred.horizontalOffset();
            double gain = offset < 0.14D
                    ? 0.75D
                    : Math.min(3.0D, 1.0D + offset * 10.0D);
            return flagWithSetback(
                    data,
                    tracker,
                    gain,
                    String.format(
                            Locale.US,
                            "ctx=%s offset=+%.4f (act=%.4f max=%.4f)",
                            pred.context(),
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
