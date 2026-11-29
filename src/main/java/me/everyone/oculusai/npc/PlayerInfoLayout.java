package me.everyone.oculusai.npc;

/** Selects player entries across the old collection and new list-only ProtocolLib modifiers. */
public final class PlayerInfoLayout {
    private PlayerInfoLayout() {}

    public static int entriesIndex(int fields) {
        if (fields == 1 || fields == 2) {
            return fields - 1;
        }
        throw new IllegalStateException("Unsupported PlayerInfo layout (" + fields
                + " list fields). Install the ProtocolLib build supplied for this server version.");
    }
}
