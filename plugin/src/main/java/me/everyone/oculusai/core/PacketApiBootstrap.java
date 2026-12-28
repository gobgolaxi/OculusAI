package me.everyone.oculusai.core;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.logging.Level;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Ensures the standalone {@code OculusPacketAPI} plugin is installed and enabled.
 * If missing from {@code plugins/}, extracts the bundled {@code libs/OculusPacketAPI.jar}
 * and loads it live without requiring a restart.
 */
public final class PacketApiBootstrap {

    private static final String PLUGIN_NAME = "OculusPacketAPI";
    private static final String BUNDLED_VERSION = "1.0.3";
    private static final String RESOURCE_PATH = "libs/OculusPacketAPI.jar";
    private static final String TARGET_NAME = "OculusPacketAPI.jar";

    private PacketApiBootstrap() {
    }

    public static boolean supportsBundleUnwrap(JavaPlugin plugin) {
        Plugin existing = plugin.getServer().getPluginManager().getPlugin(PLUGIN_NAME);
        if (existing == null || !existing.isEnabled()) {
            return false;
        }
        String ver = existing.getDescription().getVersion();
        return ver != null && !ver.equals("1.0.0");
    }

    public static boolean ensureLoaded(JavaPlugin plugin) {
        PluginManager pm = plugin.getServer().getPluginManager();
        Plugin existing = pm.getPlugin(PLUGIN_NAME);
        if (existing != null) {
            if (!existing.isEnabled()) {
                pm.enablePlugin(existing);
            }
            stageUpdateIfOutdated(plugin, existing);
            return existing.isEnabled();
        }

        Path pluginsDir = plugin.getDataFolder().getAbsoluteFile().toPath().getParent();
        if (pluginsDir == null) {
            plugin.getLogger().severe("Could not resolve plugins directory for OculusPacketAPI.");
            return false;
        }
        Path target = pluginsDir.resolve(TARGET_NAME);
        if (!Files.isRegularFile(target)) {
            if (!extract(plugin, target)) {
                plugin.getLogger().severe("The bundled OculusPacketAPI is missing from this build.");
                return false;
            }
        }

        try {
            Plugin loaded = pm.loadPlugin(target.toFile());
            if (loaded != null) {
                loaded.onLoad();
                pm.enablePlugin(loaded);
                if (loaded.isEnabled()) {
                    plugin.getLogger().info("OculusPacketAPI installed and enabled automatically.");
                    return true;
                }
            }
        } catch (Throwable runtimeLoadBlocked) {
            plugin.getLogger().log(Level.WARNING,
                    "OculusPacketAPI installed to " + target.getFileName()
                            + " — restart the server once to activate it.", runtimeLoadBlocked);
            return false;
        }

        plugin.getLogger().warning("OculusPacketAPI installed to " + target.getFileName()
                + " — restart the server once to activate it.");
        return false;
    }

    private static void stageUpdateIfOutdated(JavaPlugin plugin, Plugin existing) {
        String installed = existing.getDescription().getVersion();
        if (BUNDLED_VERSION.equals(installed)) {
            return;
        }
        Path pluginsDir = plugin.getDataFolder().getAbsoluteFile().toPath().getParent();
        if (pluginsDir == null) {
            return;
        }
        Path staged = pluginsDir.resolve("update").resolve(TARGET_NAME);
        if (extract(plugin, staged)) {
            plugin.getLogger().info("Staged OculusPacketAPI " + BUNDLED_VERSION
                    + " update in plugins/update/" + TARGET_NAME
                    + " (currently " + installed + "; applies on next restart).");
        }
    }

    private static boolean extract(JavaPlugin plugin, Path target) {
        try (InputStream in = plugin.getResource(RESOURCE_PATH)) {
            if (in == null) {
                return false;
            }
            Files.createDirectories(target.getParent());
            Path tmp = Files.createTempFile(target.getParent(), "oculus-packetapi-", ".tmp");
            try {
                Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(tmp);
            }
            plugin.getLogger().info("Extracted bundled OculusPacketAPI to " + target.toAbsolutePath());
            return true;
        } catch (IOException failure) {
            plugin.getLogger().log(Level.WARNING, "Failed to extract bundled OculusPacketAPI", failure);
            return false;
        }
    }
}
