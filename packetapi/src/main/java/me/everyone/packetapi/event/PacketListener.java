package me.everyone.packetapi.event;

import java.util.Set;
import me.everyone.packetapi.protocol.PacketType;

/**
 * Listener for intercepted Minecraft packets.
 */
public interface PacketListener {

    default ListenerPriority priority() {
        return ListenerPriority.NORMAL;
    }

    /**
     * Set of {@link PacketType}s this listener subscribes to.
     * Returning an empty set subscribes to all identified packets.
     */
    Set<PacketType> types();

    default void onPacketReceiving(PacketEvent event) {
    }

    default void onPacketSending(PacketEvent event) {
    }
}
