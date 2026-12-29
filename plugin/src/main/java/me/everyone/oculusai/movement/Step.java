package me.everyone.oculusai.movement;

import java.util.List;

/** Everything one client tick told the server, in the order the client did it. */
public final class Step {

    /** A velocity change the server sent. It is in force once the ping written right after it is answered. */
    public record Push(long serial, boolean add, double x, double y, double z) {
    }

    public static final int FORWARD = 1;
    public static final int BACKWARD = 2;
    public static final int LEFT = 4;
    public static final int RIGHT = 8;
    public static final int JUMP = 16;
    public static final int SHIFT = 32;

    /** A position report was sent; otherwise the player stayed within the client's reporting distance. */
    public boolean moved;
    /** The answer to a server teleport rather than a tick of movement. */
    public boolean teleport;
    public double x;
    public double y;
    public double z;
    public float yaw;
    public float pitch;
    public boolean onGround;
    public int keys;
    public boolean sprint;
    public boolean startedGliding;
    public boolean itemTouched;
    public int attacks;
    /** Changed the held slot after acting, within one tick. */
    public boolean swapped;
    /** Clicked in a window while walking keys stayed pressed. */
    public boolean clickedMoving;
    /** Something no client sends, or null. */
    public String broken;
    /** That something cannot be a mistake of anyone but a cheat. */
    public boolean blatant;
    /** How long the client answered pings without reporting a tick, 0 when it did not. */
    public long heldNanos;
    /** Serial of the newest answered ping when the tick ended. */
    public long acked;
    /** Counts the steps of one connection. */
    public long number;
    /** Stood inside exactly one other player when the tick began, which must push. */
    public boolean overlapped;
    /** Real time of arrival, and the time the client has provably reached. */
    public long arrivedNanos;
    public long provenNanos;
    /** Velocity changes sent since the previous step. */
    public List<Push> pushes = List.of();
    /** Velocity that came with the teleport. */
    public double pushX;
    public double pushY;
    public double pushZ;

    public boolean pressed(int key) {
        return (keys & key) != 0;
    }

    public boolean finite() {
        return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z)
                && Float.isFinite(yaw) && Float.isFinite(pitch)
                && Math.abs(x) < 3.0E7D && Math.abs(y) < 3.0E7D && Math.abs(z) < 3.0E7D;
    }

    int forward() {
        return (pressed(FORWARD) ? 1 : 0) - (pressed(BACKWARD) ? 1 : 0);
    }

    int strafe() {
        return (pressed(LEFT) ? 1 : 0) - (pressed(RIGHT) ? 1 : 0);
    }
}
