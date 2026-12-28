package me.everyone.oculusai.check.engine;

public enum CheckCategory {
    COMBAT("combat", "Combat"),
    BAD_PACKETS("badpackets", "BadPackets"),
    PACKET_ORDER("packetorder", "PacketOrder"),
    SIMULATION("simulation", "Simulation"),
    PLAYER("player", "Player");

    private final String key;
    private final String displayName;

    CheckCategory(String key, String displayName) {
        this.key = key;
        this.displayName = displayName;
    }

    public String key() {
        return key;
    }

    public String displayName() {
        return displayName;
    }
}
