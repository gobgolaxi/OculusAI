package me.everyone.packetapi.wrapper;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import me.everyone.packetapi.packet.PacketContainer;
import me.everyone.packetapi.protocol.NmsClassResolver;
import me.everyone.packetapi.protocol.PacketAllocator;
import me.everyone.packetapi.protocol.PacketType;

/**
 * Builds {@code ENTITY_METADATA} packets across Minecraft 1.16.5 ({@code DataWatcher.Item})
 * and 1.19.3–26.2+ ({@code SynchedEntityData.DataValue}).
 */
public final class EntityMetadataPackets {

    private EntityMetadataPackets() {
    }

    public static PacketContainer create(NmsClassResolver resolver, int entityId, List<EntityDataEntry> entries) {
        Class<?> packetClass = resolver.nmsClass(PacketType.PLAY_SERVER_ENTITY_METADATA);
        if (packetClass == null) {
            throw new IllegalStateException("ENTITY_METADATA packet class not resolved");
        }
        // Try modern 1.19.3+ ClientboundSetEntityDataPacket(int, List<SynchedEntityData.DataValue<?>>)
        try {
            Class<?> dataValueClass = Class.forName("net.minecraft.network.syncher.SynchedEntityData$DataValue");
            Class<?> serializerClass = Class.forName("net.minecraft.network.syncher.EntityDataSerializer");
            Class<?> serializersClass = Class.forName("net.minecraft.network.syncher.EntityDataSerializers");
            Constructor<?> dvCtor = dataValueClass.getConstructor(int.class, serializerClass, Object.class);
            List<Object> values = new ArrayList<>(entries.size());
            for (EntityDataEntry entry : entries) {
                Object serializer = resolveModernSerializer(serializersClass, entry.type());
                Object converted = convertValue(entry.type(), entry.value(), true);
                values.add(dvCtor.newInstance(entry.index(), serializer, converted));
            }
            Constructor<?> pktCtor = packetClass.getConstructor(int.class, List.class);
            return new PacketContainer(PacketType.PLAY_SERVER_ENTITY_METADATA,
                    pktCtor.newInstance(entityId, values));
        } catch (Throwable ignored) {
        }

        // Fallback: allocate blank and populate int + list (1.16.5 / future layout)
        PacketContainer container = new PacketContainer(
                PacketType.PLAY_SERVER_ENTITY_METADATA,
                PacketAllocator.allocate(packetClass));
        container.ints().writeSafely(0, entityId);
        List<Object> legacyItems = buildLegacyItems(entries);
        container.lists().writeSafely(0, legacyItems);
        return container;
    }

    private static Object resolveModernSerializer(Class<?> serializersClass, EntityDataEntry.DataType type)
            throws ReflectiveOperationException {
        String fieldName = switch (type) {
            case BYTE -> "BYTE";
            case INT -> "INT";
            case FLOAT -> "FLOAT";
            case STRING -> "STRING";
            case BOOLEAN -> "BOOLEAN";
            case POSE -> "POSE";
            case COMPONENT -> "COMPONENT";
            case OPTIONAL_COMPONENT -> "OPTIONAL_COMPONENT";
            case VECTOR3F -> "VECTOR3";
        };
        Field field = serializersClass.getField(fieldName);
        return field.get(null);
    }

    private static Object convertValue(EntityDataEntry.DataType type, Object value, boolean modern)
            throws ReflectiveOperationException {
        return switch (type) {
            case BYTE -> value instanceof Number n ? n.byteValue() : (byte) 0;
            case INT -> value instanceof Number n ? n.intValue() : 0;
            case FLOAT -> value instanceof Number n ? n.floatValue() : 0.0F;
            case STRING -> value == null ? "" : value.toString();
            case BOOLEAN -> Boolean.TRUE.equals(value);
            case POSE -> resolveNmsPose(value instanceof EntityPose p ? p.name() : String.valueOf(value), modern);
            case COMPONENT -> toNmsComponent(value == null ? "" : value.toString(), modern);
            case OPTIONAL_COMPONENT -> value == null || value.toString().isEmpty()
                    ? Optional.empty()
                    : Optional.of(toNmsComponent(value.toString(), modern));
            case VECTOR3F -> toVector3f(value);
        };
    }

    private static Object toVector3f(Object value) throws ReflectiveOperationException {
        float x = 0.0F, y = 0.0F, z = 0.0F;
        if (value instanceof float[] arr && arr.length >= 3) {
            x = arr[0];
            y = arr[1];
            z = arr[2];
        } else if (value != null && value.getClass().getName().equals("org.joml.Vector3f")) {
            return value;
        }
        Class<?> vec = Class.forName("org.joml.Vector3f");
        return vec.getConstructor(float.class, float.class, float.class).newInstance(x, y, z);
    }

    private static Object resolveNmsPose(String poseName, boolean modern) throws ReflectiveOperationException {
        String[] candidates = modern
                ? new String[]{"net.minecraft.world.entity.Pose"}
                : new String[]{"net.minecraft.world.entity.EntityPose"};
        for (String name : candidates) {
            try {
                Class<?> enumClass = Class.forName(name);
                for (Object constant : enumClass.getEnumConstants()) {
                    if (constant.toString().equalsIgnoreCase(poseName)) {
                        return constant;
                    }
                }
            } catch (ClassNotFoundException ignored) {
            }
        }
        throw new IllegalStateException("Could not resolve NMS Pose: " + poseName);
    }

    private static Object toNmsComponent(String text, boolean modern) {
        return me.everyone.packetapi.protocol.NmsReflectionCache.toNmsComponent(text);
    }

    private static List<Object> buildLegacyItems(List<EntityDataEntry> entries) {
        List<Object> list = new ArrayList<>(entries.size());
        try {
            Class<?> registryClass = Class.forName("net.minecraft.server.v1_16_R3.DataWatcherRegistry");
            Class<?> serializerClass = Class.forName("net.minecraft.server.v1_16_R3.DataWatcherSerializer");
            Class<?> objectClass = Class.forName("net.minecraft.server.v1_16_R3.DataWatcherObject");
            Class<?> itemClass = Class.forName("net.minecraft.server.v1_16_R3.DataWatcher$Item");
            Constructor<?> objCtor = objectClass.getConstructor(int.class, serializerClass);
            Constructor<?> itemCtor = itemClass.getConstructor(objectClass, Object.class);
            for (EntityDataEntry entry : entries) {
                String legacyField = switch (entry.type()) {
                    case BYTE -> "a";
                    case INT -> "b";
                    case FLOAT -> "c";
                    case STRING -> "d";
                    case COMPONENT -> "e";
                    case OPTIONAL_COMPONENT -> "f";
                    case BOOLEAN -> "i";
                    case POSE -> "s";
                    case VECTOR3F -> "k";
                };
                Object serializer = registryClass.getField(legacyField).get(null);
                Object key = objCtor.newInstance(entry.index(), serializer);
                Object converted = convertValue(entry.type(), entry.value(), false);
                list.add(itemCtor.newInstance(key, converted));
            }
        } catch (Throwable ignored) {
        }
        return list;
    }
}
