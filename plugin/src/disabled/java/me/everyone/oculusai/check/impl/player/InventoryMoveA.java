package me.everyone.oculusai.check.impl.player;

import java.util.Locale;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.engine.CheckCategory;
import me.everyone.oculusai.check.engine.CheckState;
import me.everyone.oculusai.check.engine.world.EnvironmentSnapshot;
import me.everyone.oculusai.check.engine.FlagContext;
import me.everyone.oculusai.check.engine.PacketCheck;
import me.everyone.oculusai.check.engine.PacketFrame;
import me.everyone.oculusai.check.engine.ViolationTracker;
import me.everyone.oculusai.player.PlayerData;
import org.bukkit.entity.Player;

/** Detects sustained walking after a server-observed container has opened. */
public final class InventoryMoveA extends PacketCheck {

    public InventoryMoveA(OculusAI plugin) {
        super(plugin, CheckCategory.PLAYER, "InventoryMove", "A");
    }

    @Override
    public boolean enabled() {
        return false;
    }

    @Override
    public boolean defaultEnabled() {
        return false;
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
            ViolationTracker tracker
    ) {
        EnvironmentSnapshot env = state.environment();
        if (state.hasFreshContainerMovement(System.nanoTime()) && !state.isExemptMovement()
                && state.onGround() && state.lastOnGround() && state.groundTicks() >= 4
                && !env.onIce() && state.iceTicks() == 0 && !env.inWater() && !env.inLava()
                && !env.nearStairsOrSlab() && !env.onSlime() && !player.isInsideVehicle() && !player.isGliding()
                && !state.isElytraTransition(System.nanoTime())) {
            double speed = state.horizontalSpeed();
            double previous = state.lastHorizontalSpeed();
            if (speed > 0.125D && previous > 0.125D && speed >= previous - 0.012D) {
                return flag(data, tracker, 1.0D,
                        String.format(Locale.US, "invmove speed=%.3f prev=%.3f", speed, previous),
                        true, false);
            }
        }
        reward(data, tracker);
        return null;
    }
}
