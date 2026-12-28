package me.everyone.packetapi.protocol;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import me.everyone.packetapi.packet.PacketContainer;

/**
 * High-level decoders for hot-path inbound packets (movement, interact/attack) that abstract
 * away 1.16.5 vs 1.17–1.21 vs 26.2+ structural differences.
 */
public final class InboundPacketDecoder {

    public enum InteractAction {
        ATTACK,
        INTERACT,
        INTERACT_AT,
        UNKNOWN
    }

    public record MovementSample(
            double x,
            double y,
            double z,
            float yaw,
            float pitch,
            boolean hasPosition,
            boolean hasRotation,
            boolean onGround
    ) {}

    private InboundPacketDecoder() {
    }

    public static MovementSample decodeMovement(PacketContainer packet) {
        PacketType type = packet.type();
        boolean hasPos = type == PacketType.PLAY_CLIENT_POSITION || type == PacketType.PLAY_CLIENT_POSITION_LOOK;
        boolean hasRot = type == PacketType.PLAY_CLIENT_LOOK || type == PacketType.PLAY_CLIENT_POSITION_LOOK;
        double x = hasPos ? readDouble(packet, 0) : 0.0D;
        double y = hasPos ? readDouble(packet, 1) : 0.0D;
        double z = hasPos ? readDouble(packet, 2) : 0.0D;
        float yaw = hasRot ? readFloat(packet, 0) : 0.0F;
        float pitch = hasRot ? readFloat(packet, 1) : 0.0F;
        Boolean onGround = packet.booleans().readSafely(0);
        return new MovementSample(x, y, z, yaw, pitch, hasPos, hasRot, Boolean.TRUE.equals(onGround));
    }

    public static int decodeEntityId(PacketContainer packet) {
        Integer id = packet.ints().readSafely(0);
        return id == null ? -1 : id;
    }

    /**
     * Decodes whether an inbound {@code USE_ENTITY} or {@code ATTACK} packet is an attack or interaction
     * across 1.16.5 ({@code EnumEntityUseAction}), 1.17–1.21 ({@code ServerboundInteractPacket$Action}),
     * and 26.2+ (dedicated {@code ServerboundAttackPacket}).
     */
    public static InteractAction decodeInteractAction(PacketContainer packet) {
        if (packet.type() == PacketType.PLAY_CLIENT_ATTACK) {
            return InteractAction.ATTACK;
        }
        if (packet.type() != PacketType.PLAY_CLIENT_USE_ENTITY) {
            return InteractAction.UNKNOWN;
        }
        Object handle = packet.handle();
        Class<?> current = handle.getClass();
        while (current != null && current != Object.class) {
            for (Field field : current.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                Class<?> ft = field.getType();
                if (ft.isPrimitive() || ft == Integer.class || ft == Boolean.class) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    Object value = field.get(handle);
                    if (value == null) {
                        continue;
                    }
                    // Case 1: 1.16.5 enum directly on PacketPlayInUseEntity
                    if (value instanceof Enum<?> e) {
                        InteractAction mapped = mapEnumName(e.name());
                        if (mapped != InteractAction.UNKNOWN) {
                            return mapped;
                        }
                    }
                    // Case 2: 1.17–1.21 ServerboundInteractPacket$Action with getType() returning ActionType enum
                    InteractAction viaMethod = invokeActionType(value);
                    if (viaMethod != InteractAction.UNKNOWN) {
                        return viaMethod;
                    }
                    // Case 3: Simple class name fallback (e.g., AttackAction / InteractionAction)
                    String simple = value.getClass().getSimpleName().toUpperCase(java.util.Locale.ROOT);
                    if (simple.contains("ATTACK")) {
                        return InteractAction.ATTACK;
                    }
                    if (simple.contains("INTERACT_AT") || simple.contains("INTERACTIONAT")) {
                        return InteractAction.INTERACT_AT;
                    }
                    if (simple.contains("INTERACT")) {
                        return InteractAction.INTERACT;
                    }
                } catch (Throwable ignored) {
                }
            }
            current = current.getSuperclass();
        }
        return InteractAction.UNKNOWN;
    }

    private static InteractAction invokeActionType(Object actionObj) {
        for (Method m : actionObj.getClass().getMethods()) {
            if (m.getParameterCount() == 0 && m.getReturnType().isEnum()) {
                try {
                    m.setAccessible(true);
                    Object res = m.invoke(actionObj);
                    if (res instanceof Enum<?> e) {
                        InteractAction mapped = mapEnumName(e.name());
                        if (mapped != InteractAction.UNKNOWN) {
                            return mapped;
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        return InteractAction.UNKNOWN;
    }

    private static InteractAction mapEnumName(String name) {
        if (name == null) {
            return InteractAction.UNKNOWN;
        }
        return switch (name.toUpperCase(java.util.Locale.ROOT)) {
            case "ATTACK" -> InteractAction.ATTACK;
            case "INTERACT" -> InteractAction.INTERACT;
            case "INTERACT_AT" -> InteractAction.INTERACT_AT;
            default -> InteractAction.UNKNOWN;
        };
    }

    private static double readDouble(PacketContainer packet, int idx) {
        Double v = packet.doubles().readSafely(idx);
        return v == null ? 0.0D : v;
    }

    private static float readFloat(PacketContainer packet, int idx) {
        Float v = packet.floats().readSafely(idx);
        return v == null ? 0.0F : v;
    }
}
