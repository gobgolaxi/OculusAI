package me.everyone.packetapi.netty;

import io.netty.channel.Channel;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import org.bukkit.entity.Player;

/**
 * Resolves a Bukkit {@link Player}'s underlying Netty {@link Channel} across
 * 1.16.5 (v1_16_R3), 1.20.5–1.21.11, and 26.2+ Paper/Folia servers using cached reflection.
 */
public final class ChannelResolver {

    private volatile Method getHandleMethod;
    private volatile Field connectionField;
    private volatile Field networkManagerField;
    private volatile Field channelField;

    public Channel resolve(Player player) {
        if (player == null) {
            return null;
        }
        try {
            Object handle = invokeGetHandle(player);
            if (handle == null) {
                return null;
            }
            Object connection = readConnection(handle);
            if (connection == null) {
                return null;
            }
            Object networkManager = readNetworkManager(connection);
            if (networkManager == null) {
                return null;
            }
            return readChannel(networkManager);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private Object invokeGetHandle(Player player) throws ReflectiveOperationException {
        Method method = this.getHandleMethod;
        if (method == null || !method.getDeclaringClass().isInstance(player)) {
            method = player.getClass().getMethod("getHandle");
            method.setAccessible(true);
            this.getHandleMethod = method;
        }
        return method.invoke(player);
    }

    private Object readConnection(Object serverPlayer) throws IllegalAccessException {
        Field f = this.connectionField;
        if (f != null && f.getDeclaringClass().isInstance(serverPlayer)) {
            return f.get(serverPlayer);
        }
        // Try known field names first, then fall back to type name matching
        f = findFieldByNames(serverPlayer.getClass(), "connection", "playerConnection");
        if (f == null) {
            f = findFieldByTypeName(serverPlayer.getClass(), "ServerGamePacketListenerImpl", "PlayerConnection");
        }
        if (f == null) {
            return null;
        }
        this.connectionField = f;
        return f.get(serverPlayer);
    }

    private Object readNetworkManager(Object listenerImpl) throws IllegalAccessException {
        Field f = this.networkManagerField;
        if (f != null && f.getDeclaringClass().isInstance(listenerImpl)) {
            return f.get(listenerImpl);
        }
        // In 1.20.2+, Connection lives on ServerCommonPacketListenerImpl (superclass of ServerGamePacketListenerImpl)
        f = findFieldByTypeName(listenerImpl.getClass(), "Connection", "NetworkManager");
        if (f == null) {
            f = findFieldByNames(listenerImpl.getClass(), "connection", "networkManager");
        }
        if (f == null) {
            return null;
        }
        this.networkManagerField = f;
        return f.get(listenerImpl);
    }

    private Channel readChannel(Object networkManager) throws IllegalAccessException {
        Field f = this.channelField;
        if (f != null && f.getDeclaringClass().isInstance(networkManager)) {
            return (Channel) f.get(networkManager);
        }
        f = findFieldByType(networkManager.getClass(), Channel.class);
        if (f == null) {
            return null;
        }
        this.channelField = f;
        return (Channel) f.get(networkManager);
    }

    private static Field findFieldByNames(Class<?> clazz, String... names) {
        Class<?> current = clazz;
        while (current != null && current != Object.class) {
            for (String name : names) {
                try {
                    Field f = current.getDeclaredField(name);
                    if (!Modifier.isStatic(f.getModifiers())) {
                        f.setAccessible(true);
                        return f;
                    }
                } catch (NoSuchFieldException ignored) {
                }
            }
            current = current.getSuperclass();
        }
        return null;
    }

    private static Field findFieldByTypeName(Class<?> clazz, String... simpleNames) {
        Class<?> current = clazz;
        while (current != null && current != Object.class) {
            for (Field f : current.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) {
                    continue;
                }
                String simple = f.getType().getSimpleName();
                for (String target : simpleNames) {
                    if (simple.equals(target)) {
                        f.setAccessible(true);
                        return f;
                    }
                }
            }
            current = current.getSuperclass();
        }
        return null;
    }

    private static Field findFieldByType(Class<?> clazz, Class<?> targetType) {
        Class<?> current = clazz;
        while (current != null && current != Object.class) {
            for (Field f : current.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers()) && targetType.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    return f;
                }
            }
            current = current.getSuperclass();
        }
        return null;
    }
}
