package me.everyone.packetapi.wrapper;

import java.lang.reflect.Constructor;
import me.everyone.packetapi.packet.PacketContainer;
import me.everyone.packetapi.protocol.NmsClassResolver;
import me.everyone.packetapi.protocol.PacketAllocator;
import me.everyone.packetapi.protocol.PacketType;

/**
 * Builds transaction/ping packets ({@code ClientboundPingPacket} on 1.17+ and
 * {@code PacketPlayOutTransaction} on 1.16.5) for tick-aligned RTT & lag compensation.
 */
public final class PingPackets {

    private PingPackets() {
    }

    public static PacketContainer create(NmsClassResolver resolver, int id) {
        Class<?> packetClass = resolver.nmsClass(PacketType.PLAY_SERVER_PING);
        if (packetClass == null) {
            throw new IllegalStateException("PING/TRANSACTION packet class not resolved");
        }
        // Modern 1.17–26.2+: ClientboundPingPacket(int id)
        try {
            Constructor<?> ctor = packetClass.getDeclaredConstructor(int.class);
            ctor.setAccessible(true);
            return new PacketContainer(PacketType.PLAY_SERVER_PING, ctor.newInstance(id));
        } catch (Throwable ignored) {
        }
        // Legacy 1.16.5: PacketPlayOutTransaction(int windowId, short actionNumber, boolean accepted)
        try {
            Constructor<?> legacy = packetClass.getDeclaredConstructor(int.class, short.class, boolean.class);
            legacy.setAccessible(true);
            return new PacketContainer(PacketType.PLAY_SERVER_PING,
                    legacy.newInstance(0, (short) id, false));
        } catch (Throwable ignored) {
        }
        PacketContainer fallback = new PacketContainer(PacketType.PLAY_SERVER_PING,
                PacketAllocator.allocate(packetClass));
        fallback.ints().writeSafely(0, id);
        fallback.shorts().writeSafely(0, (short) id);
        return fallback;
    }
}
