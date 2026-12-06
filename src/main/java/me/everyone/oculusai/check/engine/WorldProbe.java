package me.everyone.oculusai.check.engine;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Levelled;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Samples the player's surrounding Minecraft blocks and armor enchantments on the entity/main thread.
 * Uses string-based Material/Enchantment matching so it compiles and runs identically across 1.16.5 - 26.3.
 */
public final class WorldProbe {

    private static final Enchantment DEPTH_STRIDER = findEnchant("DEPTH_STRIDER", "depth_strider");
    private static final Enchantment SOUL_SPEED = findEnchant("SOUL_SPEED", "soul_speed");

    private WorldProbe() {
    }

    public static EnvironmentSnapshot sample(Player player) {
        if (player == null || !player.isOnline()) {
            return EnvironmentSnapshot.DEFAULT;
        }
        Location loc = player.getLocation();
        World world = loc.getWorld();
        if (world == null) {
            return EnvironmentSnapshot.DEFAULT;
        }

        double x = loc.getX();
        double y = loc.getY();
        double z = loc.getZ();

        double groundFriction = PhysicsConstants.DEFAULT_GROUND_FRICTION;
        boolean onIce = false;
        boolean onSlime = false;
        boolean onSoulBlock = false;
        boolean inWater = false;
        boolean inFlowingWater = false;
        double waterFlowX = 0.0D;
        double waterFlowZ = 0.0D;
        boolean aboveLiquid = false;
        boolean inBubble = false;
        boolean inLava = false;
        boolean onClimbable = false;
        boolean underCeiling = false;
        boolean nearWall = false;
        boolean nearGround = false;
        boolean inWeb = false;
        boolean nearStairs = false;

        // Sample 4 corners of player's 0.6-wide hitbox for ground, feet, body, and ceiling
        double[] offsets = {-0.3D, 0.3D};
        for (double ox : offsets) {
            for (double oz : offsets) {
                Material below = blockType(world, x + ox, y - 0.55D, z + oz);
                Material belowDeep = blockType(world, x + ox, y - 0.95D, z + oz);
                Material feet = blockType(world, x + ox, y + 0.05D, z + oz);
                Material body = blockType(world, x + ox, y + 1.0D, z + oz);
                Material head = blockType(world, x + ox, y + 2.05D, z + oz);

                if (isSolidOrSupport(below) || isSolidOrSupport(belowDeep)) {
                    nearGround = true;
                }
                if (isSolidOrSupport(head)) {
                    underCeiling = true;
                }

                String belowName = below.name();
                if (belowName.equals("BLUE_ICE")) {
                    groundFriction = Math.max(groundFriction, PhysicsConstants.BLUE_ICE_FRICTION);
                    onIce = true;
                } else if (belowName.endsWith("_ICE") || belowName.equals("ICE")) {
                    groundFriction = Math.max(groundFriction, PhysicsConstants.ICE_FRICTION);
                    onIce = true;
                } else if (belowName.equals("SLIME_BLOCK")) {
                    groundFriction = Math.max(groundFriction, PhysicsConstants.SLIME_FRICTION);
                    onSlime = true;
                } else if (belowName.equals("SOUL_SAND") || belowName.equals("SOUL_SOIL")) {
                    onSoulBlock = true;
                }

                if (isStairOrSlab(belowName) || isStairOrSlab(feet.name())) {
                    nearStairs = true;
                    nearGround = true;
                }

                if (isWater(feet) || isWater(body)) {
                    inWater = true;
                }
                Material justBelow = blockType(world, x + ox, y - 0.18D, z + oz);
                if ((isWater(justBelow) || justBelow == Material.LAVA) && !isSolidOrSupport(feet)) {
                    aboveLiquid = true;
                }
                if (feet.name().equals("BUBBLE_COLUMN") || body.name().equals("BUBBLE_COLUMN")) {
                    inWater = true;
                    inBubble = true;
                }
                if (feet == Material.LAVA || body == Material.LAVA) {
                    inLava = true;
                }
                if (isClimbable(feet) || isClimbable(body)) {
                    onClimbable = true;
                }
                if (isSlowBlock(feet) || isSlowBlock(body) || belowName.equals("HONEY_BLOCK")) {
                    inWeb = true;
                }
            }
        }

        // Check horizontal wall adjacency (prevents Anti-KB & flowing-water false positives when pushed against a wall)
        double[] wallOffsets = {-0.55D, 0.55D};
        for (double o : wallOffsets) {
            if (isSolidOrSupport(blockType(world, x + o, y + 0.5D, z))
                    || isSolidOrSupport(blockType(world, x, y + 0.5D, z + o))
                    || isSolidOrSupport(blockType(world, x + o, y + 1.3D, z))
                    || isSolidOrSupport(blockType(world, x, y + 1.3D, z + o))) {
                nearWall = true;
                break;
            }
        }

        // Sample flowing water current vector if player is in water
        if (inWater && !inBubble) {
            int bx = (int) Math.floor(x);
            int by = (int) Math.floor(y + 0.1D);
            int bz = (int) Math.floor(z);
            int centerLevel = waterLevel(world, bx, by, bz);
            if (centerLevel > 0) {
                inFlowingWater = true;
            }
            if (centerLevel >= 0) {
                int[] dxs = {1, -1, 0, 0};
                int[] dzs = {0, 0, 1, -1};
                for (int i = 0; i < 4; i++) {
                    int nLevel = waterLevel(world, bx + dxs[i], by, bz + dzs[i]);
                    if (nLevel >= 0 && nLevel != centerLevel) {
                        // Water flows from lower level value (fuller) toward higher level value (shallower)
                        if (nLevel > centerLevel) {
                            waterFlowX += dxs[i];
                            waterFlowZ += dzs[i];
                            inFlowingWater = true;
                        } else {
                            waterFlowX -= dxs[i];
                            waterFlowZ -= dzs[i];
                            inFlowingWater = true;
                        }
                    }
                }
                double flen = Math.hypot(waterFlowX, waterFlowZ);
                if (flen > 0.001D) {
                    waterFlowX /= flen;
                    waterFlowZ /= flen;
                }
            }
        }

        int depthStrider = 0;
        int soulSpeed = 0;
        ItemStack boots = player.getInventory().getBoots();
        if (boots != null && boots.getType() != Material.AIR) {
            if (DEPTH_STRIDER != null) {
                depthStrider = boots.getEnchantmentLevel(DEPTH_STRIDER);
            }
            if (SOUL_SPEED != null) {
                soulSpeed = boots.getEnchantmentLevel(SOUL_SPEED);
            }
        }

        return new EnvironmentSnapshot(
                groundFriction,
                onIce,
                onSlime,
                onSoulBlock,
                inWater,
                inFlowingWater,
                waterFlowX,
                waterFlowZ,
                aboveLiquid,
                inBubble,
                inLava,
                onClimbable,
                underCeiling,
                nearWall,
                nearGround,
                inWeb,
                nearStairs,
                depthStrider,
                soulSpeed
        );
    }

    private static int waterLevel(World world, int bx, int by, int bz) {
        if (!world.isChunkLoaded(bx >> 4, bz >> 4)) {
            return -1;
        }
        Block block = world.getBlockAt(bx, by, bz);
        if (block.getType() != Material.WATER) {
            return -1;
        }
        BlockData data = block.getBlockData();
        if (data instanceof Levelled levelled) {
            return levelled.getLevel();
        }
        return 0;
    }

    private static Material blockType(World world, double x, double y, double z) {
        int bx = (int) Math.floor(x);
        int by = (int) Math.floor(y);
        int bz = (int) Math.floor(z);
        if (!world.isChunkLoaded(bx >> 4, bz >> 4)) {
            return Material.AIR;
        }
        Block block = world.getBlockAt(bx, by, bz);
        return block.getType();
    }

    private static boolean isSolidOrSupport(Material mat) {
        if (mat == Material.AIR || mat.name().endsWith("_AIR")) {
            return false;
        }
        if (isWater(mat) || mat == Material.LAVA) {
            return false;
        }
        return mat.isSolid() || mat.name().contains("SLAB") || mat.name().contains("STAIRS")
                || mat.name().contains("CARPET") || mat.name().contains("SNOW")
                || mat.name().contains("LILY_PAD") || mat.name().contains("SCAFFOLDING");
    }

    private static boolean isWater(Material mat) {
        String n = mat.name();
        return n.equals("WATER") || n.equals("BUBBLE_COLUMN")
                || n.equals("KELP") || n.equals("KELP_PLANT")
                || n.equals("SEAGRASS") || n.equals("TALL_SEAGRASS");
    }

    private static boolean isClimbable(Material mat) {
        String n = mat.name();
        return n.equals("LADDER") || n.equals("VINE") || n.equals("SCAFFOLDING")
                || n.endsWith("_VINES") || n.endsWith("_VINES_PLANT");
    }

    private static boolean isSlowBlock(Material mat) {
        String n = mat.name();
        return n.equals("COBWEB") || n.equals("SWEET_BERRY_BUSH") || n.equals("POWDER_SNOW");
    }

    private static boolean isStairOrSlab(String name) {
        return name.contains("STAIRS") || name.contains("SLAB") || name.contains("BED")
                || name.contains("TRAPDOOR") || name.contains("FENCE") || name.contains("WALL");
    }

    @SuppressWarnings("deprecation")
    private static Enchantment findEnchant(String legacyName, String keyName) {
        Enchantment e = Enchantment.getByName(legacyName);
        if (e != null) {
            return e;
        }
        try {
            org.bukkit.NamespacedKey key = org.bukkit.NamespacedKey.minecraft(keyName);
            return Enchantment.getByKey(key);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
