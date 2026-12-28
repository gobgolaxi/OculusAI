package me.everyone.oculusai.check.engine.world;

import me.everyone.oculusai.check.engine.physics.MovementPhysics;
import me.everyone.oculusai.check.engine.physics.PhysicsConstants;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Levelled;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * Samples the player's surrounding Minecraft blocks and armor enchantments on the entity/main thread.
 * Uses a precomputed O(1) bitmask table per Material ordinal for zero-allocation hot-path lookups
 * across Minecraft 1.16.5 - 26.3.
 */
public final class WorldProbe {

    private static final Enchantment DEPTH_STRIDER = findEnchant("DEPTH_STRIDER", "depth_strider");
    private static final Enchantment SOUL_SPEED = findEnchant("SOUL_SPEED", "soul_speed");

    private static final int F_AIR           = 1;
    private static final int F_SOLID_SUPPORT = 1 << 1;
    private static final int F_ICE           = 1 << 2;
    private static final int F_BLUE_ICE      = 1 << 3;
    private static final int F_SLIME         = 1 << 4;
    private static final int F_SOUL          = 1 << 5;
    private static final int F_WATER         = 1 << 6;
    private static final int F_BUBBLE        = 1 << 7;
    private static final int F_LAVA          = 1 << 8;
    private static final int F_CLIMBABLE     = 1 << 9;
    private static final int F_SLOW          = 1 << 10;
    private static final int F_STAIR_SLAB    = 1 << 11;
    private static final int F_OPAQUE_WALL   = 1 << 12;

    private static final int[] MAT_FLAGS = buildMaterialFlags();

    private static final double[] WALL_OFFSETS = {-0.55D, 0.55D};
    private static final int[] FLOW_DX = {1, -1, 0, 0};
    private static final int[] FLOW_DZ = {0, 0, 1, -1};

    private WorldProbe() {
    }

    private static int[] buildMaterialFlags() {
        Material[] all = Material.values();
        int[] flags = new int[all.length];
        for (int i = 0; i < all.length; i++) {
            Material mat = all[i];
            String n = mat.name();
            int f = 0;
            boolean air = (mat == Material.AIR || n.endsWith("_AIR"));
            if (air) {
                f |= F_AIR;
            }
            boolean water = n.equals("WATER") || n.equals("BUBBLE_COLUMN")
                    || n.equals("KELP") || n.equals("KELP_PLANT")
                    || n.equals("SEAGRASS") || n.equals("TALL_SEAGRASS");
            if (water) {
                f |= F_WATER;
            }
            if (n.equals("BUBBLE_COLUMN")) {
                f |= F_BUBBLE;
            }
            if (mat == Material.LAVA) {
                f |= F_LAVA;
            }
            if (!air && !water && mat != Material.LAVA) {
                if (mat.isSolid() || n.contains("SLAB") || n.contains("STAIRS")
                        || n.contains("CARPET") || n.contains("SNOW")
                        || n.contains("LILY_PAD") || n.contains("SCAFFOLDING")
                        || n.contains("DRIPLEAF") || n.contains("TRAPDOOR")
                        || n.contains("DRIPSTONE") || n.contains("BAMBOO")) {
                    f |= F_SOLID_SUPPORT;
                }
            }
            if (n.equals("BLUE_ICE")) {
                f |= F_ICE | F_BLUE_ICE;
            } else if (n.endsWith("_ICE") || n.equals("ICE")) {
                f |= F_ICE;
            } else if (n.equals("SLIME_BLOCK")) {
                f |= F_SLIME;
            } else if (n.equals("SOUL_SAND") || n.equals("SOUL_SOIL")) {
                f |= F_SOUL;
            }
            if (n.equals("LADDER") || n.equals("VINE") || n.equals("SCAFFOLDING")
                    || n.endsWith("_VINES") || n.endsWith("_VINES_PLANT")) {
                f |= F_CLIMBABLE;
            }
            if (n.equals("COBWEB") || n.equals("SWEET_BERRY_BUSH")
                    || n.equals("POWDER_SNOW") || n.equals("HONEY_BLOCK")) {
                f |= F_SLOW;
            }
            if (n.contains("STAIRS") || n.contains("SLAB") || n.contains("BED")
                    || n.contains("TRAPDOOR") || n.contains("FENCE") || n.contains("WALL")) {
                f |= F_STAIR_SLAB;
            }
            if (!air && mat.isSolid() && mat.isOccluding()
                    && !n.contains("GLASS") && !n.contains("SLAB") && !n.contains("STAIRS")
                    && !n.contains("DOOR") && !n.contains("FENCE") && !n.contains("WALL")
                    && !n.contains("TRAPDOOR") && !n.contains("CARPET") && !n.contains("SIGN")
                    && !n.contains("CHEST") && !n.contains("LEAVES") && !n.contains("BARS")
                    && !n.contains("PANE") && !n.contains("SNOW") && !n.contains("BED")) {
                f |= F_OPAQUE_WALL;
            }
            flags[i] = f;
        }
        return flags;
    }

    public static boolean isFullOpaqueWall(Material mat) {
        return mat != null && (MAT_FLAGS[mat.ordinal()] & F_OPAQUE_WALL) != 0;
    }

    public static EnvironmentSnapshot sample(Player player) {
        return sample(player, player == null ? null : player.getLocation());
    }

    public static EnvironmentSnapshot sample(Player player, Location loc) {
        if (player == null || !player.isOnline()) {
            return EnvironmentSnapshot.DEFAULT;
        }
        if (loc == null) return EnvironmentSnapshot.DEFAULT;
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

        int yBelow = (int) Math.floor(y - 0.55D);
        int ySupport = MovementPhysics.supportBlockY(y);
        int yBelowDeep = (int) Math.floor(y - 0.95D);
        int yJustBelow = (int) Math.floor(y - 0.18D);
        int yFeet = (int) Math.floor(y + 0.05D);
        int yBody = (int) Math.floor(y + 1.0D);
        int yHead = (int) Math.floor(y + 2.05D);

        int minX = (int) Math.floor(x - 0.36D);
        int maxX = (int) Math.floor(x + 0.36D);
        int minZ = (int) Math.floor(z - 0.36D);
        int maxZ = (int) Math.floor(z + 0.36D);
        for (int bx = minX; bx <= maxX; bx++) {
            int cx = bx >> 4;
            for (int bz = minZ; bz <= maxZ; bz++) {
                if (!world.isChunkLoaded(cx, bz >> 4)) {
                    nearGround = true;
                    continue;
                }
                int fBelow = MAT_FLAGS[world.getBlockAt(bx, yBelow, bz).getType().ordinal()];
                int fSupport = ySupport == yBelow ? fBelow
                        : MAT_FLAGS[world.getBlockAt(bx, ySupport, bz).getType().ordinal()];
                int fBelowDeep = yBelowDeep == yBelow ? fBelow : yBelowDeep == ySupport ? fSupport
                        : MAT_FLAGS[world.getBlockAt(bx, yBelowDeep, bz).getType().ordinal()];
                Block feetBlock = world.getBlockAt(bx, yFeet, bz);
                Block bodyBlock = world.getBlockAt(bx, yBody, bz);
                int fFeet = MAT_FLAGS[feetBlock.getType().ordinal()];
                int fBody = MAT_FLAGS[bodyBlock.getType().ordinal()];
                int fHead = MAT_FLAGS[world.getBlockAt(bx, yHead, bz).getType().ordinal()];
                int fJustBelow = yJustBelow == yBelow ? fBelow : yJustBelow == yFeet ? fFeet
                        : MAT_FLAGS[world.getBlockAt(bx, yJustBelow, bz).getType().ordinal()];

                if (((fSupport | fBelow | fBelowDeep | fJustBelow | fFeet) & F_SOLID_SUPPORT) != 0) {
                    nearGround = true;
                }
                if ((fHead & F_SOLID_SUPPORT) != 0) {
                    underCeiling = true;
                }
                if ((fBelow & F_BLUE_ICE) != 0) {
                    groundFriction = Math.max(groundFriction, PhysicsConstants.BLUE_ICE_FRICTION);
                    onIce = true;
                } else if ((fBelow & F_ICE) != 0) {
                    groundFriction = Math.max(groundFriction, PhysicsConstants.ICE_FRICTION);
                    onIce = true;
                } else if ((fBelow & F_SLIME) != 0) {
                    groundFriction = Math.max(groundFriction, PhysicsConstants.SLIME_FRICTION);
                    onSlime = true;
                } else if ((fBelow & F_SOUL) != 0) {
                    onSoulBlock = true;
                }

                if (((fBelow | fFeet) & F_STAIR_SLAB) != 0) {
                    nearStairs = true;
                    nearGround = true;
                }
                if (!inWater && (((fFeet | fBody) & F_WATER) != 0
                        || ((fFeet & F_AIR) == 0 && isWaterlogged(feetBlock.getBlockData()))
                        || ((fBody & F_AIR) == 0 && isWaterlogged(bodyBlock.getBlockData())))) {
                    inWater = true;
                }
                if ((fJustBelow & (F_WATER | F_LAVA)) != 0 && (fFeet & F_SOLID_SUPPORT) == 0) {
                    aboveLiquid = true;
                }
                if (((fFeet | fBody) & F_BUBBLE) != 0) {
                    inWater = true;
                    inBubble = true;
                }
                if (((fFeet | fBody) & F_LAVA) != 0) {
                    inLava = true;
                }
                if (((fFeet | fBody) & F_CLIMBABLE) != 0) {
                    onClimbable = true;
                }
                if (((fFeet | fBody | fBelow) & F_SLOW) != 0) {
                    inWeb = true;
                }
            }
        }

        if (!nearGround) {
            for (org.bukkit.entity.Entity nearby : world.getNearbyEntities(loc, 0.85D, 1.2D, 0.85D)) {
                if (nearby == player) {
                    continue;
                }
                String typeName = nearby.getType().name();
                if (typeName.contains("BOAT") || typeName.contains("RAFT")
                        || typeName.equals("SHULKER") || typeName.equals("HAPPY_GHAST")) {
                    nearGround = true;
                    break;
                }
            }
        }

        int yMid1 = (int) Math.floor(y + 0.5D);
        int yMid2 = (int) Math.floor(y + 1.3D);
        int bxCenter = (int) Math.floor(x);
        int bzCenter = (int) Math.floor(z);
        for (double o : WALL_OFFSETS) {
            int bxO = (int) Math.floor(x + o);
            int bzO = (int) Math.floor(z + o);
            if (isSolidLoaded(world, bxO, yMid1, bzCenter)
                    || isSolidLoaded(world, bxCenter, yMid1, bzO)
                    || isSolidLoaded(world, bxO, yMid2, bzCenter)
                    || isSolidLoaded(world, bxCenter, yMid2, bzO)) {
                nearWall = true;
                break;
            }
        }

        if (inWater && !inBubble) {
            int by = (int) Math.floor(y + 0.1D);
            int centerLevel = waterLevel(world, bxCenter, by, bzCenter);
            if (centerLevel > 0) {
                inFlowingWater = true;
            }
            if (centerLevel >= 0) {
                for (int i = 0; i < 4; i++) {
                    int nLevel = waterLevel(world, bxCenter + FLOW_DX[i], by, bzCenter + FLOW_DZ[i]);
                    if (nLevel >= 0 && nLevel != centerLevel) {
                        if (nLevel > centerLevel) {
                            waterFlowX += FLOW_DX[i];
                            waterFlowZ += FLOW_DZ[i];
                        } else {
                            waterFlowX -= FLOW_DX[i];
                            waterFlowZ -= FLOW_DZ[i];
                        }
                        inFlowingWater = true;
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

    static boolean isWaterlogged(BlockData data) {
        return data instanceof Waterlogged waterlogged && waterlogged.isWaterlogged();
    }

    private static boolean isSolidLoaded(World world, int bx, int by, int bz) {
        if (!world.isChunkLoaded(bx >> 4, bz >> 4)) {
            return false;
        }
        return (MAT_FLAGS[world.getBlockAt(bx, by, bz).getType().ordinal()] & F_SOLID_SUPPORT) != 0;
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
