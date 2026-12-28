package me.everyone.packetapi.protocol;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;

/**
 * Central cache for frequently used NMS/CraftBukkit classes, constructors, and helper methods
 * to avoid repeated {@code Class.forName} and reflection lookups on packet construction paths.
 */
public final class NmsReflectionCache {

    private static final Map<String, Class<?>> CLASS_CACHE = new ConcurrentHashMap<>();
    private static volatile Method craftChatFromString;
    private static volatile Method modernComponentLiteral;
    private static volatile Constructor<?> legacyChatTextCtor;
    private static volatile boolean chatResolved;

    private NmsReflectionCache() {
    }

    public static Class<?> findClass(String name) {
        return CLASS_CACHE.computeIfAbsent(name, key -> {
            try {
                return Class.forName(key);
            } catch (ClassNotFoundException | LinkageError ignored) {
                return Void.class;
            }
        });
    }

    public static Class<?> findClassOrNull(String name) {
        Class<?> found = findClass(name);
        return found == Void.class ? null : found;
    }

    public static Object toNmsComponent(String text) {
        String safe = text == null ? "" : text;
        if (!chatResolved) {
            resolveChatHelpers();
        }
        Method craft = craftChatFromString;
        if (craft != null) {
            try {
                Object res = craft.invoke(null, safe);
                if (res != null) {
                    return res;
                }
            } catch (Throwable ignored) {
            }
        }
        Method literal = modernComponentLiteral;
        if (literal != null) {
            try {
                return literal.invoke(null, safe);
            } catch (Throwable ignored) {
            }
        }
        Constructor<?> legacy = legacyChatTextCtor;
        if (legacy != null) {
            try {
                return legacy.newInstance(safe);
            } catch (Throwable ignored) {
            }
        }
        throw new IllegalStateException("Could not convert string to NMS Component");
    }

    private static synchronized void resolveChatHelpers() {
        if (chatResolved) {
            return;
        }
        try {
            String obcPkg = Bukkit.getServer() != null
                    ? Bukkit.getServer().getClass().getPackage().getName()
                    : "org.bukkit.craftbukkit";
            Class<?> craftChat = findClassOrNull(obcPkg + ".util.CraftChatMessage");
            if (craftChat != null) {
                craftChatFromString = craftChat.getMethod("fromStringOrNull", String.class);
            }
        } catch (Throwable ignored) {
        }
        try {
            Class<?> comp = findClassOrNull("net.minecraft.network.chat.Component");
            if (comp != null) {
                modernComponentLiteral = comp.getMethod("literal", String.class);
            }
        } catch (Throwable ignored) {
        }
        try {
            Class<?> legacy = findClassOrNull("net.minecraft.server.v1_16_R3.ChatComponentText");
            if (legacy != null) {
                legacyChatTextCtor = legacy.getConstructor(String.class);
            }
        } catch (Throwable ignored) {
        }
        chatResolved = true;
    }
}
