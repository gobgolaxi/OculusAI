package me.everyone.oculusai.check.impl.badpackets;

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
import org.bukkit.GameMode;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;

/** Detects abrupt up/down position spoofing, with conservative motion exemptions. */
public final class BadPacketsG extends PacketCheck {

    private static final double CLIP_MIN_UP = 6.0D;
    private static final double CLIP_MIN_DOWN = 6.0D;
    private static final int CLIP_MAX_PACKETS = 10;
    private static final int BURST_MIN_ABNORMAL_UP = 4;
    private static final double BURST_MIN_UP = 6.0D;
    private static final double BURST_MIN_DOWN = 5.0D;

    public BadPacketsG(OculusAI plugin) {
        super(plugin, CheckCategory.BAD_PACKETS, "BadPackets", "G");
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
        if (!frame.isMovement() || !frame.hasPosition() || !state.isInitialized()) {
            return null;
        }
        long nowMs = System.currentTimeMillis();
        if (isExempt(player, state, frame.timestampNanos(), nowMs)) {
            state.resetVerticalSpike();
            return null;
        }

        double dy = state.deltaY();
        CheckState.VerticalSpikeSnapshot spike = state.recordVerticalStep(state.lastY(), state.y(), nowMs);
        if (spike.upGain() >= CLIP_MIN_UP
                && spike.downDrop() >= CLIP_MIN_DOWN
                && spike.packets() <= CLIP_MAX_PACKETS
                && dy <= -6.0D) {
            state.resetVerticalSpike();
            return flagInstantKick(
                    data,
                    tracker,
                    String.format(Locale.US, "mace_clip up=%.2f down=%.2f pkts=%d",
                            spike.upGain(), spike.downDrop(), spike.packets())
            );
        }

        if (spike.abnormalUpPackets() >= BURST_MIN_ABNORMAL_UP
                && spike.upGain() >= BURST_MIN_UP
                && spike.downDrop() >= BURST_MIN_DOWN
                && dy <= -5.0D) {
            state.resetVerticalSpike();
            return flagInstantKick(
                    data,
                    tracker,
                    String.format(Locale.US, "mace_burst up=%.2f down=%.2f upPkts=%d pkts=%d",
                            spike.upGain(), spike.downDrop(), spike.abnormalUpPackets(), spike.packets())
            );
        }

        return null;
    }

    private static boolean isExempt(Player player, CheckState state, long nowNanos, long nowMs) {
        if (state.isExemptMovement()
                || state.isServerTeleportGrace(nowMs)
                || state.isElytraTransition(nowNanos)
                || state.hasFireworkBoost()) {
            return true;
        }
        EnvironmentSnapshot env = state.environment();
        if (env.onSlime() || env.inWater() || env.inLava()) {
            return true;
        }
        if (player == null) {
            return false;
        }
        try {
            if (player.isDead()
                    || player.getGameMode() == GameMode.CREATIVE
                    || player.getGameMode() == GameMode.SPECTATOR
                    || player.isFlying()
                    || player.getAllowFlight()
                    || player.isGliding()
                    || player.isInsideVehicle()
                    || player.isRiptiding()) {
                return true;
            }
            for (PotionEffect effect : player.getActivePotionEffects()) {
                if (effect == null || effect.getType() == null) {
                    continue;
                }
                String name = effect.getType().getName();
                if (name == null) {
                    continue;
                }
                if (("JUMP".equalsIgnoreCase(name) || "JUMP_BOOST".equalsIgnoreCase(name))
                        && effect.getAmplifier() >= 4) {
                    return true;
                }
                if ("LEVITATION".equalsIgnoreCase(name) && effect.getAmplifier() >= 8) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
            return true;
        }
        return false;
    }
}
