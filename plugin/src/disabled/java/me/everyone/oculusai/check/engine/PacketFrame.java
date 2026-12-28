package me.everyone.oculusai.check.engine;

public record PacketFrame(
        Kind kind,
        double x,
        double y,
        double z,
        float yaw,
        float pitch,
        boolean onGround,
        boolean hasPosition,
        boolean hasRotation,
        int intValue,
        long timestampNanos,
        long serverTick
) {
    public enum Kind {
        FLYING,
        POSITION,
        LOOK,
        POSITION_LOOK,
        ATTACK,
        INTERACT,
        ARM_ANIMATION,
        ENTITY_ACTION,
        HELD_ITEM_SLOT,
        BLOCK_DIG,
        BLOCK_PLACE,
        USE_ITEM,
        TELEPORT_ACCEPT,
        KEEP_ALIVE,
        ABILITIES
    }

    public boolean isMovement() {
        return kind == Kind.FLYING
                || kind == Kind.POSITION
                || kind == Kind.LOOK
                || kind == Kind.POSITION_LOOK;
    }

    public static PacketFrame movement(
            Kind kind,
            double x,
            double y,
            double z,
            float yaw,
            float pitch,
            boolean onGround,
            boolean hasPosition,
            boolean hasRotation,
            long serverTick
    ) {
        return new PacketFrame(
                kind, x, y, z, yaw, pitch, onGround,
                hasPosition, hasRotation, 0,
                System.nanoTime(), serverTick
        );
    }

    public static PacketFrame simple(Kind kind, int intValue, long serverTick) {
        return new PacketFrame(
                kind, 0.0D, 0.0D, 0.0D, 0.0F, 0.0F, false,
                false, false, intValue,
                System.nanoTime(), serverTick
        );
    }
}
