package me.everyone.oculusai.movement;

/** One attack or block action of a client, with where that client stood and looked when it did it. */
final class Act {

    enum Kind { ATTACK, DIG, PLACE }

    final Kind kind;
    /** The target of an attack. */
    int entity;
    /** The block of the others. */
    int blockX;
    int blockY;
    int blockZ;
    /** Number of the step it belongs to. */
    long step;
    /** Sprinting when it was sent. */
    boolean sprinting;
    /** Ticks since the client last swung, hit or changed its item. */
    long rested;
    /** Begins breaking a block rather than finishing it. */
    boolean start;
    /** What a refused click was judged by, for the log. */
    String note = "";
    double x;
    double y;
    double z;
    float yaw;
    float pitch;
    /** Where the client drew the target, or null when that is unknown. */
    double[] region;

    Act(Kind kind) {
        this.kind = kind;
    }

    /** For the debug log. */
    @Override
    public String toString() {
        return String.format(java.util.Locale.ROOT, "%s from %.4f %.4f %.4f yaw %.4f pitch %.4f "
                + "block %d %d %d region %s", kind, x, y, z, yaw, pitch, blockX, blockY, blockZ,
                java.util.Arrays.toString(region));
    }
}
