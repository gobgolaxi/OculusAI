package me.everyone.packetapi.protocol;

import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.Bukkit;

/**
 * Resolves NMS packet classes and maps runtime NMS packet classes to canonical {@link PacketType}s
 * across Mojang-mapped Paper (1.20.5+ / 1.21.x / 26.2+) and legacy versioned Spigot/Paper (1.16.5).
 */
public final class NmsClassResolver {

    private final String legacyNmsPrefix;
    private final Map<PacketType, Class<?>> typeToClass = new EnumMap<>(PacketType.class);
    private final Map<Class<?>, PacketType> classToType = new ConcurrentHashMap<>();

    public NmsClassResolver() {
        this(detectLegacyNmsPrefix());
    }

    public NmsClassResolver(String legacyNmsPrefix) {
        this.legacyNmsPrefix = legacyNmsPrefix;
        preloadAll();
    }

    private void preloadAll() {
        for (PacketType type : PacketType.values()) {
            if (type == PacketType.UNKNOWN) {
                continue;
            }
            Class<?> resolved = resolveClass(type);
            if (resolved != null) {
                typeToClass.put(type, resolved);
                classToType.putIfAbsent(resolved, type);
            }
        }
    }

    private Class<?> resolveClass(PacketType type) {
        for (String candidate : type.candidateClassNames()) {
            Class<?> found = tryLoad(candidate);
            if (found != null) {
                return found;
            }
            if (!candidate.contains(".") && legacyNmsPrefix != null) {
                found = tryLoad(legacyNmsPrefix + candidate);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /**
     * Registers a custom or test class mapping (useful in unit tests or future protocol versions).
     */
    public void register(PacketType type, Class<?> packetClass) {
        if (type == null || packetClass == null) {
            return;
        }
        typeToClass.put(type, packetClass);
        classToType.put(packetClass, type);
    }

    /**
     * Returns the resolved NMS class for the given {@link PacketType}, or {@code null} if not present
     * on the running Minecraft server version.
     */
    public Class<?> nmsClass(PacketType type) {
        return typeToClass.get(type);
    }

    public boolean isSupported(PacketType type) {
        return typeToClass.containsKey(type);
    }

    /**
     * Fast O(1) lookup from a runtime packet instance's class to its {@link PacketType}.
     */
    public PacketType identify(Object nmsPacket) {
        if (nmsPacket == null) {
            return PacketType.UNKNOWN;
        }
        return identify(nmsPacket.getClass());
    }

    public PacketType identify(Class<?> packetClass) {
        if (packetClass == null) {
            return PacketType.UNKNOWN;
        }
        PacketType cached = classToType.get(packetClass);
        if (cached != null) {
            return cached;
        }
        // Check superclass chain once (e.g., anonymous or subclassed NMS packet)
        Class<?> current = packetClass.getSuperclass();
        while (current != null && current != Object.class) {
            PacketType parentType = classToType.get(current);
            if (parentType != null) {
                classToType.put(packetClass, parentType);
                return parentType;
            }
            current = current.getSuperclass();
        }
        classToType.put(packetClass, PacketType.UNKNOWN);
        return PacketType.UNKNOWN;
    }

    private static Class<?> tryLoad(String name) {
        try {
            return Class.forName(name, false, NmsClassResolver.class.getClassLoader());
        } catch (ClassNotFoundException | LinkageError ignored) {
            return null;
        }
    }

    private static String detectLegacyNmsPrefix() {
        try {
            if (Bukkit.getServer() == null) {
                return null;
            }
            String pkg = Bukkit.getServer().getClass().getPackage().getName();
            // Legacy CraftBukkit package format: org.bukkit.craftbukkit.v1_16_R3
            String[] parts = pkg.split("\\.");
            if (parts.length >= 4 && parts[3].startsWith("v1_")) {
                return "net.minecraft.server." + parts[3] + ".";
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
}
