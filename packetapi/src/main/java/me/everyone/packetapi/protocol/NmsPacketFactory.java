package me.everyone.packetapi.protocol;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.UUID;
import me.everyone.packetapi.packet.PacketContainer;
import org.bukkit.Location;
import org.bukkit.entity.EntityType;

/**
 * Version-agnostic builder for outbound NMS Play packets across Minecraft 1.16.5, 1.21.x, and 26.2+.
 * Produces {@link PacketContainer}s without ProtocolLib.
 */
public final class NmsPacketFactory {

    private final NmsClassResolver resolver;

    public NmsPacketFactory(NmsClassResolver resolver) {
        this.resolver = resolver;
    }

    public PacketContainer createBlank(PacketType type) {
        Class<?> clazz = resolver.nmsClass(type);
        if (clazz == null) {
            throw new IllegalStateException("Packet type not available on this server version: " + type);
        }
        return new PacketContainer(type, PacketAllocator.allocate(clazz));
    }

    public PacketContainer spawnEntity(int entityId, UUID uuid, EntityType type, Location pos) {
        Class<?> packetClass = resolver.nmsClass(PacketType.PLAY_SERVER_SPAWN_ENTITY);
        if (packetClass == null) {
            throw new IllegalStateException("SPAWN_ENTITY packet class not resolved");
        }
        try {
            Class<?> nmsEntityType = Class.forName("net.minecraft.world.entity.EntityType");
            Class<?> vec3 = Class.forName("net.minecraft.world.phys.Vec3");
            Constructor<?> ctor = packetClass.getConstructor(
                    int.class, UUID.class, double.class, double.class, double.class,
                    float.class, float.class, nmsEntityType, int.class, vec3, double.class);
            Object resolvedType = resolveNmsEntityType(nmsEntityType, type);
            Object zero = vec3.getConstructor(double.class, double.class, double.class)
                    .newInstance(0.0D, 0.0D, 0.0D);
            Object handle = ctor.newInstance(
                    entityId, uuid, pos.getX(), pos.getY(), pos.getZ(),
                    pos.getPitch(), pos.getYaw(), resolvedType, 0, zero, (double) pos.getYaw());
            return new PacketContainer(PacketType.PLAY_SERVER_SPAWN_ENTITY, handle);
        } catch (Throwable modernFailed) {
            // Fallback: allocate blank and populate fields directly (covers 1.16.5 & future signature tweaks)
            PacketContainer container = createBlank(PacketType.PLAY_SERVER_SPAWN_ENTITY);
            container.ints().writeSafely(0, entityId);
            container.uuids().writeSafely(0, uuid);
            container.doubles()
                    .writeSafely(0, pos.getX())
                    .writeSafely(1, pos.getY())
                    .writeSafely(2, pos.getZ());
            container.bytes()
                    .writeSafely(0, angleByte(pos.getPitch()))
                    .writeSafely(1, angleByte(pos.getYaw()))
                    .writeSafely(2, angleByte(pos.getYaw()));
            return container;
        }
    }

    public PacketContainer destroyEntities(int... entityIds) {
        Class<?> packetClass = resolver.nmsClass(PacketType.PLAY_SERVER_ENTITY_DESTROY);
        if (packetClass == null) {
            throw new IllegalStateException("ENTITY_DESTROY packet class not resolved");
        }
        try {
            Constructor<?> ctor = packetClass.getConstructor(int[].class);
            return new PacketContainer(PacketType.PLAY_SERVER_ENTITY_DESTROY, ctor.newInstance((Object) entityIds));
        } catch (Throwable ignored) {
        }
        if (entityIds.length == 1) {
            try {
                Constructor<?> single = packetClass.getConstructor(int.class);
                return new PacketContainer(PacketType.PLAY_SERVER_ENTITY_DESTROY, single.newInstance(entityIds[0]));
            } catch (Throwable ignored) {
            }
        }
        throw new IllegalStateException("Could not construct ENTITY_DESTROY packet for " + packetClass.getName());
    }

    public PacketContainer entityStatus(int entityId, byte eventId) {
        PacketContainer container = createBlank(PacketType.PLAY_SERVER_ENTITY_STATUS);
        container.ints().write(0, entityId);
        container.bytes().write(0, eventId);
        return container;
    }

    public PacketContainer entityAnimation(int entityId, int action) {
        PacketContainer container = createBlank(PacketType.PLAY_SERVER_ANIMATION);
        container.ints().write(0, entityId).write(1, action);
        return container;
    }

    public PacketContainer hurtAnimation(int entityId, float yaw) {
        Class<?> hurtClass = resolver.nmsClass(PacketType.PLAY_SERVER_HURT_ANIMATION);
        if (hurtClass != null) {
            try {
                Constructor<?> ctor = hurtClass.getConstructor(int.class, float.class);
                return new PacketContainer(PacketType.PLAY_SERVER_HURT_ANIMATION, ctor.newInstance(entityId, yaw));
            } catch (Throwable ignored) {
                PacketContainer c = createBlank(PacketType.PLAY_SERVER_HURT_ANIMATION);
                c.ints().writeSafely(0, entityId);
                c.floats().writeSafely(0, yaw);
                return c;
            }
        }
        // Fallback for 1.16.5: ENTITY_STATUS byte 2 (hurt)
        return entityStatus(entityId, (byte) 2);
    }

    public PacketContainer relEntityMoveLook(int entityId, short dx, short dy, short dz,
                                             float yaw, float pitch, boolean onGround) {
        PacketContainer container = createBlank(PacketType.PLAY_SERVER_REL_ENTITY_MOVE_LOOK);
        container.ints().writeSafely(0, entityId);
        container.shorts().writeSafely(0, dx).writeSafely(1, dy).writeSafely(2, dz);
        container.bytes().writeSafely(0, angleByte(yaw)).writeSafely(1, angleByte(pitch));
        container.booleans().writeSafely(0, onGround);
        return container;
    }

    public PacketContainer entityLook(int entityId, float yaw, float pitch, boolean onGround) {
        PacketContainer container = createBlank(PacketType.PLAY_SERVER_ENTITY_LOOK);
        container.ints().writeSafely(0, entityId);
        container.bytes().writeSafely(0, angleByte(yaw)).writeSafely(1, angleByte(pitch));
        container.booleans().writeSafely(0, onGround);
        return container;
    }

    public PacketContainer entityHeadRotation(int entityId, float yaw) {
        PacketContainer container = createBlank(PacketType.PLAY_SERVER_ENTITY_HEAD_ROTATION);
        container.ints().write(0, entityId);
        container.bytes().write(0, angleByte(yaw));
        return container;
    }

    public PacketContainer camera(int entityId) {
        PacketContainer container = createBlank(PacketType.PLAY_SERVER_CAMERA);
        container.ints().write(0, entityId);
        return container;
    }

    public PacketContainer setPassengers(int vehicleEntityId, int... passengerIds) {
        PacketContainer container = createBlank(PacketType.PLAY_SERVER_MOUNT);
        container.ints().writeSafely(0, vehicleEntityId);
        int count = container.fields().size();
        for (int i = 0; i < count; i++) {
            Object cur = container.fields().readSafely(i);
            if (cur == null || cur instanceof int[]) {
                container.fields().writeSafely(i, passengerIds);
            }
        }
        return container;
    }

    public PacketContainer lookAt(double x, double y, double z, boolean eyesAnchor) {
        Class<?> packetClass = resolver.nmsClass(PacketType.PLAY_SERVER_LOOK_AT);
        if (packetClass == null) {
            throw new IllegalStateException("LOOK_AT packet class not resolved");
        }
        try {
            Class<?> anchorClass = Class.forName("net.minecraft.commands.arguments.EntityAnchorArgument$Anchor");
            Object anchor = Enum.valueOf(anchorClass.asSubclass(Enum.class), eyesAnchor ? "EYES" : "FEET");
            Constructor<?> ctor = packetClass.getConstructor(anchorClass, double.class, double.class, double.class);
            return new PacketContainer(PacketType.PLAY_SERVER_LOOK_AT, ctor.newInstance(anchor, x, y, z));
        } catch (Throwable ignored) {
        }
        PacketContainer container = createBlank(PacketType.PLAY_SERVER_LOOK_AT);
        container.doubles().writeSafely(0, x).writeSafely(1, y).writeSafely(2, z);
        container.booleans().writeSafely(0, false);
        setEnumFieldByName(container.handle(), eyesAnchor ? "EYES" : "FEET");
        return container;
    }

    public static byte angleByte(float degrees) {
        return (byte) (degrees * 256.0F / 360.0F);
    }

    private static Object resolveNmsEntityType(Class<?> nmsEntityType, EntityType type)
            throws ReflectiveOperationException {
        try {
            return nmsEntityType.getField(type.name()).get(null);
        } catch (NoSuchFieldException ignored) {
        }
        Object registry = Class.forName("net.minecraft.core.registries.BuiltInRegistries")
                .getField("ENTITY_TYPE").get(null);
        Class<?> registryClass = Class.forName("net.minecraft.core.Registry");
        String namespacedKey = type.getKey().toString();
        for (String keyClassName : new String[]{
                "net.minecraft.resources.Identifier",
                "net.minecraft.resources.ResourceLocation"}) {
            try {
                Class<?> keyClass = Class.forName(keyClassName);
                Object key = keyClass.getMethod("parse", String.class).invoke(null, namespacedKey);
                for (String getter : new String[]{"getValue", "get"}) {
                    try {
                        Object found = registryClass.getMethod(getter, keyClass).invoke(registry, key);
                        if (found != null) {
                            return found;
                        }
                    } catch (NoSuchMethodException ignored) {
                    }
                }
            } catch (ClassNotFoundException ignored) {
            }
        }
        throw new IllegalStateException("Could not resolve NMS EntityType for " + namespacedKey);
    }

    private static void setEnumFieldByName(Object target, String enumConstantName) {
        Class<?> current = target.getClass();
        while (current != null && current != Object.class) {
            for (Field field : current.getDeclaredFields()) {
                if (!field.getType().isEnum()) {
                    continue;
                }
                for (Object constant : field.getType().getEnumConstants()) {
                    if (constant.toString().equalsIgnoreCase(enumConstantName)) {
                        try {
                            field.setAccessible(true);
                            field.set(target, constant);
                            return;
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
            current = current.getSuperclass();
        }
    }
}
