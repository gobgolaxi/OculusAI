package me.everyone.oculusai.movement;

/** What one block contributes to player movement. Boxes are relative to the block's corner. */
public final class Cell {

    public enum Kind {
        PLAIN, SCAFFOLDING, COBWEB, BERRY_BUSH, POWDER_SNOW, HONEY, SLIME, BED,
        BUBBLE_UP, BUBBLE_DOWN, WATER, MOVING, VINE
    }

    /** Which part of the block the player's support position is read from. */
    public enum Tall { NO, FENCE, WALL_OR_GATE }

    public static final int NO_FLUID = 0;
    public static final int WATER = 1;
    public static final int LAVA = 2;

    public static final int NORTH = 1;
    public static final int SOUTH = 2;
    public static final int WEST = 4;
    public static final int EAST = 8;

    /** {minX, minY, minZ, maxX, maxY, maxZ} per entry. */
    public static final double[][] NO_BOXES = {};
    public static final double[][] FULL_BOX = {{0, 0, 0, 1, 1, 1}};

    public static final Cell AIR = new Cell(NO_BOXES, Kind.PLAIN, true, 0.6F, 1.0F, 1.0F,
            false, Tall.NO, NO_FLUID, 0.0F, false, false, 0);

    public final double[][] boxes;
    public final Kind kind;
    public final boolean air;
    public final float friction;
    public final float speedFactor;
    public final float jumpFactor;
    public final boolean climbable;
    public final Tall tall;
    public final int fluid;
    public final float fluidHeight;
    public final boolean fallingFluid;
    public final boolean blocksMotion;
    /** Bit set of horizontal faces that are full, ice excluded. */
    public final int sturdyFaces;

    public Cell(double[][] boxes, Kind kind, boolean air, float friction, float speedFactor, float jumpFactor,
                boolean climbable, Tall tall, int fluid, float fluidHeight, boolean fallingFluid,
                boolean blocksMotion, int sturdyFaces) {
        this.boxes = boxes;
        this.kind = kind;
        this.air = air;
        this.friction = friction;
        this.speedFactor = speedFactor;
        this.jumpFactor = jumpFactor;
        this.climbable = climbable;
        this.tall = tall;
        this.fluid = fluid;
        this.fluidHeight = fluidHeight;
        this.fallingFluid = fallingFluid;
        this.blocksMotion = blocksMotion;
        this.sturdyFaces = sturdyFaces;
    }

    /** Whether two reads of the same position would move a player the same way. */
    public boolean sameAs(Cell other) {
        return this == other || other != null && kind == other.kind && fluid == other.fluid
                && fluidHeight == other.fluidHeight && fallingFluid == other.fallingFluid
                && climbable == other.climbable && friction == other.friction
                && speedFactor == other.speedFactor && sturdyFaces == other.sturdyFaces
                && java.util.Arrays.deepEquals(boxes, other.boxes);
    }
}
