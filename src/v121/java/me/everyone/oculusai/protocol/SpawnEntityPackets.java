package me.everyone.oculusai.protocol;

import com.comphenix.protocol.PacketType;
import com.comphenix.protocol.ProtocolManager;
import com.comphenix.protocol.events.PacketContainer;
import java.lang.reflect.Constructor;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.EntityType;

public final class SpawnEntityPackets {
    private SpawnEntityPackets() {}

    public static PacketContainer create(ProtocolManager manager, int id, UUID uuid,
                                         EntityType type, Location position) {
        PacketContainer packet = manager.createPacket(PacketType.Play.Server.SPAWN_ENTITY, true);
        if (packet.getEntityTypeModifier().size() == 0) {
            return reflective(id, uuid, type, position);
        }
        packet.getIntegers().write(0, id);
        packet.getUUIDs().write(0, uuid);
        packet.getEntityTypeModifier().write(0, type);
        packet.getDoubles().write(0, position.getX()).write(1, position.getY()).write(2, position.getZ());
        packet.getBytes().write(0, angle(position.getPitch()))
                .write(1, angle(position.getYaw())).write(2, angle(position.getYaw()));
        return packet;
    }

    private static PacketContainer reflective(int id, UUID uuid, EntityType type, Location position) {
        try {
            Class<?> entityType = Class.forName("net.minecraft.world.entity.EntityType");
            Class<?> vector = Class.forName("net.minecraft.world.phys.Vec3");
            Class<?> packet = Class.forName("net.minecraft.network.protocol.game.ClientboundAddEntityPacket");
            Constructor<?> constructor = packet.getConstructor(int.class, UUID.class, double.class,
                    double.class, double.class, float.class, float.class, entityType, int.class,
                    vector, double.class);
            Object nmsType;
            try {
                nmsType = entityType.getField(type.name()).get(null);
            } catch (NoSuchFieldException removedConstants) {
                nmsType = lookupEntityType(type.getKey().toString());
            }
            Object zero = vector.getConstructor(double.class, double.class, double.class)
                    .newInstance(0D, 0D, 0D);
            Object handle = constructor.newInstance(id, uuid, position.getX(), position.getY(),
                    position.getZ(), position.getPitch(), position.getYaw(), nmsType, 0, zero,
                    (double) position.getYaw());
            return new PacketContainer(PacketType.Play.Server.SPAWN_ENTITY, handle);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot build spawn packet for " + type, e);
        }
    }

    private static Object lookupEntityType(String namespacedKey) throws ReflectiveOperationException {
        Object registry = Class.forName("net.minecraft.core.registries.BuiltInRegistries")
                .getField("ENTITY_TYPE").get(null);
        Class<?> registryClass = Class.forName("net.minecraft.core.Registry");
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

    private static byte angle(float degrees) {
        return (byte) (degrees * 256F / 360F);
    }
}
