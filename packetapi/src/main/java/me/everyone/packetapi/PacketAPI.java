package me.everyone.packetapi;

import java.util.Objects;
import org.bukkit.plugin.Plugin;

/**
 * Global static facade for OculusPacketAPI (analogous to {@code PacketEvents.getAPI()}
 * and {@code ProtocolLibrary.getProtocolManager()}).
 */
public final class PacketAPI {

    private static volatile PacketManager instance;

    private PacketAPI() {
    }

    public static synchronized PacketManager init(Plugin plugin) {
        Objects.requireNonNull(plugin, "plugin");
        if (instance != null) {
            instance.disable();
        }
        PacketManager manager = new PacketManager(plugin);
        manager.enable();
        instance = manager;
        return manager;
    }

    public static PacketManager get() {
        PacketManager current = instance;
        if (current == null) {
            throw new IllegalStateException("PacketAPI is not initialized; call PacketAPI.init(plugin) in onEnable()");
        }
        return current;
    }

    public static boolean isInitialized() {
        return instance != null;
    }

    public static synchronized void shutdown() {
        PacketManager current = instance;
        instance = null;
        if (current != null) {
            current.disable();
        }
    }
}
