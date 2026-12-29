package me.everyone.oculusai.movement;

/** Everything the client carries from one movement tick to the next. */
public final class Motion {

    public static final float WIDTH = 0.6F;
    public static final float STANDING = 1.8F;
    public static final float CROUCHING = 1.5F;
    public static final float LOW = 0.6F;

    public double x;
    public double y;
    public double z;
    public double vx;
    public double vy;
    public double vz;
    public boolean onGround;
    public boolean horizontalCollision;
    public float height = STANDING;
    public boolean swimming;
    /** In the lying pose, whether swimming or squeezed under a low ceiling. */
    public boolean crawling;
    public boolean shiftBefore;
    public boolean sprintBefore;
    public boolean eyesInWater;
    public boolean inPowderSnow;
    public double fallDistance;
    public int jumpDelay;

    // Slowdown left by a cobweb, berry bush or powder snow, applied to the next move.
    double stuckX;
    double stuckY;
    double stuckZ;
    boolean supported;
    boolean groundWithoutBlock;
    int supportX;
    int supportY;
    int supportZ;

    public Motion() {
    }

    public Motion(double x, double y, double z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public Motion copy() {
        Motion m = new Motion(x, y, z);
        m.vx = vx;
        m.vy = vy;
        m.vz = vz;
        m.onGround = onGround;
        m.horizontalCollision = horizontalCollision;
        m.height = height;
        m.swimming = swimming;
        m.crawling = crawling;
        m.shiftBefore = shiftBefore;
        m.sprintBefore = sprintBefore;
        m.eyesInWater = eyesInWater;
        m.inPowderSnow = inPowderSnow;
        m.fallDistance = fallDistance;
        m.jumpDelay = jumpDelay;
        m.stuckX = stuckX;
        m.stuckY = stuckY;
        m.stuckZ = stuckZ;
        m.supported = supported;
        m.groundWithoutBlock = groundWithoutBlock;
        m.supportX = supportX;
        m.supportY = supportY;
        m.supportZ = supportZ;
        return m;
    }

    boolean stuck() {
        return stuckX * stuckX + stuckY * stuckY + stuckZ * stuckZ > 1.0E-7D;
    }

    void clearStuck() {
        stuckX = 0.0D;
        stuckY = 0.0D;
        stuckZ = 0.0D;
    }
}
