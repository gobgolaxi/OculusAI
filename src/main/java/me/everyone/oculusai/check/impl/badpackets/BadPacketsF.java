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
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

/**
 * BadPackets (F) — AirPlace & LiquidInteract (placing blocks against air or water/lava).
 */
public final class BadPacketsF extends PacketCheck {

    public BadPacketsF(OculusAI plugin) {
        super(plugin, CheckCategory.BAD_PACKETS, "BadPackets", "F");
    }

    @Override
    public int defaultMaxVl() {
        return 6;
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

    public FlagContext checkBlockPlace(
            PlayerData data,
            Block placed,
            Block against,
            ViolationTracker tracker
    ) {
        if (placed == null || against == null) {
            return null;
        }
        Material placedMat = placed.getType();
        Material againstMat = against.getType();
        String placedName = placedMat.name();
        String againstName = againstMat.name();

        // Lily pads, frogspawn, and boats can legitimately be placed on water
        if (placedName.contains("LILY_PAD") || placedName.equals("FROGSPAWN") || placedName.contains("BOAT")) {
            return null;
        }

        if (againstMat == Material.AIR || againstName.endsWith("_AIR")) {
            return flagImmediate(
                    data,
                    tracker,
                    "air_place=" + placedName.toLowerCase(Locale.ROOT),
                    true,
                    false
            );
        }
        if (againstMat == Material.WATER || againstMat == Material.LAVA) {
            return flagImmediate(
                    data,
                    tracker,
                    "liquid_interact=" + againstName.toLowerCase(Locale.ROOT),
                    true,
                    false
            );
        }
        return null;
    }
}
