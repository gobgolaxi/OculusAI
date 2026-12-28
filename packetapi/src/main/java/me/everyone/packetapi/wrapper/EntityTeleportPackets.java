package me.everyone.packetapi.wrapper;

import java.lang.reflect.Constructor;
import me.everyone.packetapi.packet.PacketContainer;
import me.everyone.packetapi.protocol.NmsClassResolver;
import me.everyone.packetapi.protocol.NmsPacketFactory;
import me.everyone.packetapi.protocol.PacketAllocator;
import me.everyone.packetapi.protocol.PacketType;
import org.bukkit.Location;

/**
 * Builds entity teleport/position-sync packets across:
 * <ul>
 *   <li>1.21.2+ / 26.2+: {@code ClientboundEntityPositionSyncPacket(int, PositionMoveRotation, boolean)}</li>
 *   <li>1.16.5 – 1.21.1: {@code ClientboundTeleportEntityPacket} / {@code PacketPlayOutEntityTeleport}</li>
 * </ul>
 */
public final class EntityTeleportPackets {

    private EntityTeleportPackets() {
    }

    public static PacketContainer create(NmsClassResolver resolver, int entityId, Location pos, boolean onGround) {
        // 1.21.2+ ClientboundEntityPositionSyncPacket
        Class<?> syncClass = resolver.nmsClass(PacketType.PLAY_SERVER_ENTITY_POS_SYNC);
        if (syncClass != null) {
            try {
                Class<?> pmrClass = Class.forName("net.minecraft.world.entity.PositionMoveRotation");
                Class<?> vec3Class = Class.forName("net.minecraft.world.phys.Vec3");
                Constructor<?> vecCtor = vec3Class.getConstructor(double.class, double.class, double.class);
                Object position = vecCtor.newInstance(pos.getX(), pos.getY(), pos.getZ());
                Object zeroDelta = vecCtor.newInstance(0.0D, 0.0D, 0.0D);
                Constructor<?> pmrCtor = pmrClass.getConstructor(vec3Class, vec3Class, float.class, float.class);
                Object pmr = pmrCtor.newInstance(position, zeroDelta, pos.getYaw(), pos.getPitch());
                Constructor<?> pktCtor = syncClass.getConstructor(int.class, pmrClass, boolean.class);
                return new PacketContainer(PacketType.PLAY_SERVER_ENTITY_POS_SYNC,
                        pktCtor.newInstance(entityId, pmr, onGround));
            } catch (Throwable ignored) {
            }
        }

        // Legacy 1.16.5 – 1.21.1 ENTITY_TELEPORT
        Class<?> teleportClass = resolver.nmsClass(PacketType.PLAY_SERVER_ENTITY_TELEPORT);
        if (teleportClass == null) {
            throw new IllegalStateException("Neither ENTITY_POS_SYNC nor ENTITY_TELEPORT packet class resolved");
        }
        PacketContainer container = new PacketContainer(
                PacketType.PLAY_SERVER_ENTITY_TELEPORT,
                PacketAllocator.allocate(teleportClass));
        container.ints().writeSafely(0, entityId);
        container.doubles()
                .writeSafely(0, pos.getX())
                .writeSafely(1, pos.getY())
                .writeSafely(2, pos.getZ());
        container.bytes()
                .writeSafely(0, NmsPacketFactory.angleByte(pos.getYaw()))
                .writeSafely(1, NmsPacketFactory.angleByte(pos.getPitch()));
        container.booleans().writeSafely(0, onGround);
        return container;
    }
}
