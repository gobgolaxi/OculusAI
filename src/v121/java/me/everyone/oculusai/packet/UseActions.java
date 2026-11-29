package me.everyone.oculusai.packet;

import com.comphenix.protocol.events.PacketContainer;
import com.comphenix.protocol.PacketType;
import com.comphenix.protocol.wrappers.WrappedEnumEntityUseAction;

public final class UseActions {
    private static final PacketType ATTACK_PACKET = dedicatedAttack();

    private static PacketType dedicatedAttack() {
        try {
            return (PacketType) PacketType.Play.Client.class.getField("ATTACK").get(null);
        } catch (ReflectiveOperationException ignored) {
            return null;
        }
    }

    public static PacketType[] types() {
        return ATTACK_PACKET != null && ATTACK_PACKET.isSupported()
                ? new PacketType[]{PacketType.Play.Client.USE_ENTITY, ATTACK_PACKET}
                : new PacketType[]{PacketType.Play.Client.USE_ENTITY};
    }

    public static boolean matches(PacketType type) {
        return type == PacketType.Play.Client.USE_ENTITY || type == ATTACK_PACKET;
    }


    public static String of(PacketContainer packet) {
        if (packet.getType() == ATTACK_PACKET) return "ATTACK";
        // With split attack packets, USE_ENTITY only represents right-click interaction.
        // Its former action enum no longer exists on 26.2.
        if (ATTACK_PACKET != null && ATTACK_PACKET.isSupported()) return "INTERACT";
        WrappedEnumEntityUseAction wrapped = packet.getEnumEntityUseActions().readSafely(0);
        return wrapped == null || wrapped.getAction() == null ? null : wrapped.getAction().name();
    }

    private UseActions() {
    }
}
