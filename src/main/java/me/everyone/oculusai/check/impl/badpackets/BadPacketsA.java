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
import org.bukkit.entity.Player;

/**
 * BadPackets (A) — Invalid pitch angle (|pitch| > 90 or NaN/Infinite).
 */
public final class BadPacketsA extends PacketCheck {

    public BadPacketsA(OculusAI plugin) {
        super(plugin, CheckCategory.BAD_PACKETS, "BadPackets", "A");
    }

    @Override
    public int defaultMaxVl() {
        return 3;
    }

    @Override
    public FlagContext onPacket(
            Player player,
            PlayerData data,
            CheckState state,
            PacketFrame frame,
            ViolationTracker tracker
    ) {
        if (!frame.isMovement() || !frame.hasRotation()) {
            return null;
        }
        float pitch = frame.pitch();
        if (!Float.isFinite(pitch) || Math.abs(pitch) > 90.0F) {
            return flagImmediate(
                    data,
                    tracker,
                    String.format(Locale.US, "pitch=%.2f", pitch),
                    true,
                    false
            );
        }
        return null;
    }
}
