package me.everyone.packetapi;

/**
 * Packet interception and transmission backend used by {@link PacketManager}.
 */
public enum PacketBackend {
    /** Built-in zero-dependency Netty pipeline interceptor. */
    NATIVE("PacketAPI"),
    /** Delegates packet interception and sending to ProtocolLib. */
    PROTOCOLLIB("ProtocolLib");

    private final String displayName;

    PacketBackend(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }

    public static PacketBackend parse(String raw) {
        if (raw == null) {
            return NATIVE;
        }
        String normalized = raw.trim().toLowerCase(java.util.Locale.ROOT);
        if (normalized.equals("protocollib") || normalized.equals("pl") || normalized.equals("protocol")) {
            return PROTOCOLLIB;
        }
        return NATIVE;
    }
}
