package me.everyone.oculusai.check.impl.badpackets;

import java.util.Locale;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.check.engine.CheckCategory;
import me.everyone.oculusai.check.engine.CheckState;
import me.everyone.oculusai.check.engine.FlagContext;
import me.everyone.oculusai.check.engine.PacketCheck;
import me.everyone.oculusai.check.engine.PacketFrame;
import me.everyone.oculusai.check.engine.ViolationTracker;
import me.everyone.oculusai.check.engine.world.WorldProbe;
import me.everyone.oculusai.player.PlayerData;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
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
            BlockFace face,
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

        if (face == null || !face.isCartesian() || CheckState.forPlayer(data).isMovementRecovering()) {
            return null;
        }
        double tx = clicked.getX() + 0.5D + face.getModX() * 0.5D;
        double ty = clicked.getY() + 0.5D + face.getModY() * 0.5D;
        double tz = clicked.getZ() + 0.5D + face.getModZ() * 0.5D;
        Material obstruction = blockingMaterial(eye, clicked, tx, ty, tz);
        if (obstruction == null) return null;
        // A visible edge of the clicked face is enough to make this interaction plausible.
        for (double u : new double[] {-0.45D, 0.45D}) {
            for (double v : new double[] {-0.45D, 0.45D}) {
                double x = tx + (face.getModX() == 0 ? u : 0.0D);
                double y = ty + (face.getModY() == 0 ? (face.getModX() == 0 ? v : u) : 0.0D);
                double z = tz + (face.getModZ() == 0 ? v : 0.0D);
                if (blockingMaterial(eye, clicked, x, y, z) == null) return null;
            }
        }
        return flagImmediate(data, tracker,
                String.format(Locale.US, "through_wall=%s target=%s",
                        obstruction.name().toLowerCase(Locale.ROOT), clicked.getType().name().toLowerCase(Locale.ROOT)),
                true, false);
    }

    private static Material blockingMaterial(Location eye, Block clicked, double x, double y, double z) {
        World world = clicked.getWorld();
        double dx = x - eye.getX();
        double dy = y - eye.getY();
        double dz = z - eye.getZ();
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist < 1.25D) return null;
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
                return mat;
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
        return WorldProbe.isFullOpaqueWall(mat);
    }
}
