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
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;

/**
 * BadPackets (E) — InteractThroughWalls (opening chests/barrels/shulkers/furnaces/buttons through solid walls).
 */
public final class BadPacketsE extends PacketCheck {

    public BadPacketsE(OculusAI plugin) {
        super(plugin, CheckCategory.BAD_PACKETS, "BadPackets", "E");
    }

    @Override
    public double defaultBufferThreshold() {
        return 1.0D;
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

    public FlagContext checkBlockInteract(
            Player player,
            PlayerData data,
            Block clicked,
            ViolationTracker tracker
    ) {
        if (player == null || clicked == null || !isContainerOrInteractive(clicked.getType())) {
            return null;
        }
        Location eye = player.getEyeLocation();
        World world = eye.getWorld();
        if (world == null || !world.equals(clicked.getWorld())) {
            return null;
        }

        double tx = clicked.getX() + 0.5D;
        double ty = clicked.getY() + 0.5D;
        double tz = clicked.getZ() + 0.5D;
        double dx = tx - eye.getX();
        double dy = ty - eye.getY();
        double dz = tz - eye.getZ();
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist < 1.25D) {
            return null;
        }

        int steps = (int) Math.ceil(dist / 0.2D);
        for (int i = 1; i < steps; i++) {
            double frac = (double) i / (double) steps;
            int bx = (int) Math.floor(eye.getX() + dx * frac);
            int by = (int) Math.floor(eye.getY() + dy * frac);
            int bz = (int) Math.floor(eye.getZ() + dz * frac);
            if (bx == clicked.getX() && by == clicked.getY() && bz == clicked.getZ()) {
                break;
            }
            if (!world.isChunkLoaded(bx >> 4, bz >> 4)) {
                return null;
            }
            Material mat = world.getBlockAt(bx, by, bz).getType();
            if (isFullOpaqueWall(mat)) {
                return flagImmediate(
                        data,
                        tracker,
                        String.format(Locale.US, "through_wall=%s target=%s dist=%.2f",
                                mat.name().toLowerCase(Locale.ROOT),
                                clicked.getType().name().toLowerCase(Locale.ROOT),
                                dist),
                        true,
                        false
                );
            }
        }
        return null;
    }

    private static boolean isContainerOrInteractive(Material mat) {
        String n = mat.name();
        return n.contains("CHEST") || n.equals("BARREL") || n.contains("SHULKER_BOX")
                || n.contains("FURNACE") || n.equals("SMOKER") || n.equals("HOPPER")
                || n.equals("DISPENSER") || n.equals("DROPPER") || n.equals("BREWING_STAND")
                || n.equals("CRAFTING_TABLE") || n.equals("ENCHANTING_TABLE")
                || n.equals("ANVIL") || n.contains("ANVIL") || n.equals("LEVER")
                || n.endsWith("_BUTTON");
    }

    private static boolean isFullOpaqueWall(Material mat) {
        if (!mat.isSolid() || !mat.isOccluding()) {
            return false;
        }
        String n = mat.name();
        return !n.contains("GLASS") && !n.contains("SLAB") && !n.contains("STAIRS")
                && !n.contains("DOOR") && !n.contains("FENCE") && !n.contains("WALL")
                && !n.contains("TRAPDOOR") && !n.contains("CARPET") && !n.contains("SIGN")
                && !n.contains("CHEST") && !n.contains("LEAVES");
    }
}
