package me.everyone.packetapi.wrapper;

import java.lang.reflect.Constructor;
import me.everyone.packetapi.packet.PacketContainer;
import me.everyone.packetapi.protocol.NmsClassResolver;
import me.everyone.packetapi.protocol.NmsReflectionCache;
import me.everyone.packetapi.protocol.PacketType;

/**
 * Builds {@code ACTION_BAR} and {@code SYSTEM_CHAT} packets without ProtocolLib.
 */
public final class ChatPackets {

    private ChatPackets() {
    }

    public static PacketContainer actionBar(NmsClassResolver resolver, String text) {
        Class<?> actionBarClass = resolver.nmsClass(PacketType.PLAY_SERVER_ACTION_BAR);
        Object component = NmsReflectionCache.toNmsComponent(text);
        if (actionBarClass != null) {
            for (Constructor<?> ctor : actionBarClass.getConstructors()) {
                if (ctor.getParameterCount() == 1 && ctor.getParameterTypes()[0].isInstance(component)) {
                    try {
                        return new PacketContainer(PacketType.PLAY_SERVER_ACTION_BAR, ctor.newInstance(component));
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        return systemChat(resolver, text, true);
    }

    public static PacketContainer systemChat(NmsClassResolver resolver, String text, boolean overlay) {
        Class<?> chatClass = resolver.nmsClass(PacketType.PLAY_SERVER_SYSTEM_CHAT);
        if (chatClass == null) {
            throw new IllegalStateException("SYSTEM_CHAT packet class not resolved");
        }
        Object component = NmsReflectionCache.toNmsComponent(text);
        for (Constructor<?> ctor : chatClass.getConstructors()) {
            Class<?>[] params = ctor.getParameterTypes();
            if (params.length == 2 && params[0].isInstance(component) && params[1] == boolean.class) {
                try {
                    return new PacketContainer(PacketType.PLAY_SERVER_SYSTEM_CHAT,
                            ctor.newInstance(component, overlay));
                } catch (Throwable ignored) {
                }
            }
        }
        throw new IllegalStateException("No compatible SYSTEM_CHAT constructor found on " + chatClass.getName());
    }
}
