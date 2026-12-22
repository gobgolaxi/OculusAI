package me.everyone.packetapi.netty;

/**
 * Internal marker wrapper used by {@link NettyPacketHandler} to bypass outgoing listeners
 * when sending a packet silently.
 */
public final class SilentPacket {

    private final Object handle;

    public SilentPacket(Object handle) {
        this.handle = handle;
    }

    public Object handle() {
        return handle;
    }
}
