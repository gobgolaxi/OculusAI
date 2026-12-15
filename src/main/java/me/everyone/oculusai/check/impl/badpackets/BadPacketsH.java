package me.everyone.oculusai.check.impl.badpackets;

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
 * BadPackets (H) — Corrupted, out-of-world or massive single-packet delta packets (instant kick).
 * Evaluated before movement state updates so poisoned coordinates never enter CheckState or WorldProbe.
 */
public final class BadPacketsH extends PacketCheck {

    private static final double MAX_WORLD_COORD = 3.0E7D;
    private static final double MAX_WORLD_Y = 2.0E7D;
    private static final double MAX_SINGLE_PACKET_DELTA = 100.0D;

    public BadPacketsH(OculusAI plugin) {
        super(plugin, CheckCategory.BAD_PACKETS, "BadPackets", "H");
    }

    @Override
    public int defaultMaxVl() {
        return 1;
    }

    @Override
    public FlagContext onPacket(
            Player player,
            PlayerData data,
            CheckState state,
            PacketFrame frame,
            ViolationTracker tracker
    ) {
        // Packet arrival rate alone cannot distinguish flooding from a lag flush.
        return null;
    }

    public FlagContext checkPreMovement(
            Player player,
            PlayerData data,
            CheckState state,
            PacketFrame frame,
            ViolationTracker tracker
    ) {
        if (!frame.isMovement()) {
            return null;
        }

        if (frame.hasPosition()) {
            double x = frame.x();
            double y = frame.y();
            double z = frame.z();
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
                return flagInstantKick(data, tracker, "non_finite_pos");
            }
            if (Math.abs(x) > MAX_WORLD_COORD || Math.abs(z) > MAX_WORLD_COORD || Math.abs(y) > MAX_WORLD_Y) {
                return flagInstantKick(
                        data,
                        tracker,
                        String.format(Locale.US, "oob_pos x=%.1f y=%.1f z=%.1f", x, y, z)
                );
            }
        }

        if (frame.hasRotation()) {
            if (!Float.isFinite(frame.yaw()) || !Float.isFinite(frame.pitch())) {
                return flagInstantKick(data, tracker, "non_finite_rot");
            }
        }

        long nowMs = System.currentTimeMillis();
        if (frame.hasPosition()
                && state.isInitialized()
                && !state.isExemptMovement()
                && !state.isServerTeleportGrace(nowMs)
                && !state.isElytraTransition(frame.timestampNanos())
                && !state.hasFireworkBoost()
                && !isDeltaExempt(player)) {
            double dx = frame.x() - state.x();
            double dy = frame.y() - state.y();
            double dz = frame.z() - state.z();
            if (Math.abs(dx) > MAX_SINGLE_PACKET_DELTA
                    || Math.abs(dy) > MAX_SINGLE_PACKET_DELTA
                    || Math.abs(dz) > MAX_SINGLE_PACKET_DELTA) {
                return flagInstantKick(
                        data,
                        tracker,
                        String.format(Locale.US, "huge_delta dx=%.1f dy=%.1f dz=%.1f", dx, dy, dz)
                );
            }
        }

        return null;
    }

    private static boolean isDeltaExempt(Player player) {
        if (player == null) {
            return false;
        }
        try {
            return player.isDead()
                    || player.isInsideVehicle()
                    || player.isGliding()
                    || player.isRiptiding()
                    || player.isFlying()
                    || player.getAllowFlight()
                    || !player.getActivePotionEffects().isEmpty()
                    || player.getGameMode() == GameMode.CREATIVE
                    || player.getGameMode() == GameMode.SPECTATOR;
        } catch (Throwable ignored) {
            return true;
        }
    }
}
