package me.everyone.oculusai.movement;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockSupport;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.Levelled;
import org.bukkit.block.data.Openable;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.block.data.type.BubbleColumn;
import org.bukkit.block.data.type.Scaffolding;
import org.bukkit.util.BoundingBox;

/** Reads live blocks. Use only on the thread that owns the region, for one tick, then discard. */
public final class WorldTerrain implements Terrain {

    private static final Map<BlockData, Cell> KNOWN = new ConcurrentHashMap<>();
    /** Blocks whose shape depends on their position or on a block entity. */
    private static final Set<Material> UNCACHED = EnumSet.of(Material.BAMBOO, Material.POINTED_DRIPSTONE,
            Material.MOVING_PISTON);
    private static final Set<Material> WATER_PLANTS = EnumSet.of(Material.KELP, Material.KELP_PLANT,
            Material.SEAGRASS, Material.TALL_SEAGRASS);

    private final World world;
    private final boolean nether;
    private final Map<Long, Cell> read = new HashMap<>();
    private boolean missing;
    private boolean unsteady;

    public WorldTerrain(World world) {
        this.world = world;
        this.nether = world.getEnvironment() == World.Environment.NETHER;
    }

    @Override
    public boolean fastLava() {
        return nether;
    }

    /** True once a block outside the loaded world was asked for; such a tick proves nothing. */
    public boolean missing() {
        return missing;
    }

    /** True once a block that moves by itself was read: a piston's or an opening shulker box. */
    public boolean unsteady() {
        return unsteady;
    }

    public Map<Long, Cell> read() {
        return read;
    }

    @Override
    public Cell cell(int x, int y, int z) {
        long key = key(x, y, z);
        Cell cell = read.get(key);
        if (cell == null) {
            cell = load(x, y, z);
            read.put(key, cell);
        }
        return cell;
    }

    public static long key(int x, int y, int z) {
        return (x & 0x3FFFFFFL) << 38 | (z & 0x3FFFFFFL) << 12 | y & 0xFFFL;
    }

    private Cell load(int x, int y, int z) {
        if (y < world.getMinHeight() || y >= world.getMaxHeight()) {
            return Cell.AIR;
        }
        if (!world.isChunkLoaded(x >> 4, z >> 4)) {
            missing = true;
            return Cell.AIR;
        }
        Block block = world.getBlockAt(x, y, z);
        Material type = block.getType();
        if (type.isAir()) {
            return Cell.AIR;
        }
        BlockData data = block.getBlockData();
        boolean shulker = Tag.SHULKER_BOXES.isTagged(type);
        if (UNCACHED.contains(type) || shulker) {
            unsteady |= shulker || type == Material.MOVING_PISTON;
            return describe(block, type, data, false);
        }
        Cell cell = KNOWN.computeIfAbsent(data, ignored -> describe(block, type, data, false));
        if (Tag.TRAPDOORS.isTagged(type) && ladderTrapdoor(block, data)) {
            return describe(block, type, data, true);
        }
        return cell;
    }

    private static boolean ladderTrapdoor(Block block, BlockData data) {
        if (!(data instanceof Openable door) || !door.isOpen()) {
            return false;
        }
        Block below = block.getRelative(BlockFace.DOWN);
        return below.getType() == Material.LADDER
                && ((Directional) below.getBlockData()).getFacing() == ((Directional) data).getFacing();
    }

    private static Cell describe(Block block, Material type, BlockData data, boolean ladder) {
        int fluid = Cell.NO_FLUID;
        float height = 8.0F / 9.0F;
        boolean falling = false;
        if (type == Material.WATER || type == Material.LAVA) {
            fluid = type == Material.WATER ? Cell.WATER : Cell.LAVA;
            int level = ((Levelled) data).getLevel();
            falling = level >= 8;
            height = (level == 0 || falling ? 8 : 8 - level) / 9.0F;
        } else if (type == Material.BUBBLE_COLUMN || WATER_PLANTS.contains(type)
                || data instanceof Waterlogged wet && wet.isWaterlogged()) {
            fluid = Cell.WATER;
        }
        boolean solid = type.isSolid() && type != Material.COBWEB && type != Material.BAMBOO_SAPLING;
        int faces = 0;
        if (type != Material.ICE && type != Material.FROSTED_ICE) {
            faces |= data.isFaceSturdy(BlockFace.NORTH, BlockSupport.FULL) ? Cell.NORTH : 0;
            faces |= data.isFaceSturdy(BlockFace.SOUTH, BlockSupport.FULL) ? Cell.SOUTH : 0;
            faces |= data.isFaceSturdy(BlockFace.WEST, BlockSupport.FULL) ? Cell.WEST : 0;
            faces |= data.isFaceSturdy(BlockFace.EAST, BlockSupport.FULL) ? Cell.EAST : 0;
        }
        Cell.Tall tall = Tag.FENCES.isTagged(type) ? Cell.Tall.FENCE
                : Tag.WALLS.isTagged(type) || Tag.FENCE_GATES.isTagged(type) ? Cell.Tall.WALL_OR_GATE : Cell.Tall.NO;
        float speed = type == Material.SOUL_SAND || type == Material.HONEY_BLOCK ? 0.4F : 1.0F;
        return new Cell(boxes(block, type, data), kind(type, data), false, type.getSlipperiness(), speed,
                type == Material.HONEY_BLOCK ? 0.5F : 1.0F, ladder || Tag.CLIMBABLE.isTagged(type), tall,
                fluid, height, falling, solid, faces);
    }

    private static Cell.Kind kind(Material type, BlockData data) {
        return switch (type) {
            case SCAFFOLDING -> Cell.Kind.SCAFFOLDING;
            case COBWEB -> Cell.Kind.COBWEB;
            case SWEET_BERRY_BUSH -> Cell.Kind.BERRY_BUSH;
            case POWDER_SNOW -> Cell.Kind.POWDER_SNOW;
            case HONEY_BLOCK -> Cell.Kind.HONEY;
            case SLIME_BLOCK -> Cell.Kind.SLIME;
            case VINE, TWISTING_VINES, TWISTING_VINES_PLANT, WEEPING_VINES, WEEPING_VINES_PLANT,
                    CAVE_VINES, CAVE_VINES_PLANT -> Cell.Kind.VINE;
            case MOVING_PISTON -> Cell.Kind.MOVING;
            case WATER -> Cell.Kind.WATER;
            case BUBBLE_COLUMN -> ((BubbleColumn) data).isDrag() ? Cell.Kind.BUBBLE_DOWN : Cell.Kind.BUBBLE_UP;
            default -> Tag.BEDS.isTagged(type) ? Cell.Kind.BED : Cell.Kind.PLAIN;
        };
    }

    private static double[][] boxes(Block block, Material type, BlockData data) {
        if (type == Material.SCAFFOLDING) {
            // Marks scaffolding that hangs over air; the simulator picks the actual shape.
            Scaffolding scaffolding = (Scaffolding) data;
            return scaffolding.getDistance() != 0 && scaffolding.isBottom() ? Cell.FULL_BOX : Cell.NO_BOXES;
        }
        if (type == Material.POWDER_SNOW) {
            return Cell.NO_BOXES;
        }
        var shape = block.getCollisionShape().getBoundingBoxes();
        if (shape.isEmpty()) {
            return Cell.NO_BOXES;
        }
        double[][] boxes = new double[shape.size()][];
        int i = 0;
        for (BoundingBox b : shape) {
            boxes[i++] = new double[] {b.getMinX(), b.getMinY(), b.getMinZ(), b.getMaxX(), b.getMaxY(), b.getMaxZ()};
        }
        return boxes.length == 1 && java.util.Arrays.equals(boxes[0], Cell.FULL_BOX[0]) ? Cell.FULL_BOX : boxes;
    }
}
