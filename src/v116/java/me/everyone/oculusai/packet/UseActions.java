package me.everyone.oculusai.packet;

import com.comphenix.protocol.events.PacketContainer;
import com.comphenix.protocol.PacketType;
import com.comphenix.protocol.wrappers.EnumWrappers;

public final class UseActions {

    public static PacketType[] types() {
        return new PacketType[]{PacketType.Play.Client.USE_ENTITY};
    }

    public static String of(PacketContainer packet) {
        EnumWrappers.EntityUseAction action = packet.getEntityUseActions().readSafely(0);
        return action == null ? null : action.name();
    }

    private UseActions() {
    }
}
