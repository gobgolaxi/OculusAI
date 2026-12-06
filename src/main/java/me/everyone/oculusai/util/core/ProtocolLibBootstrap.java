package me.everyone.oculusai.util.core;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.logging.Level;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

public final class ProtocolLibBootstrap {

    private static final String RESOURCE_PATH = "libs/ProtocolLib.jar";
    private static final String TARGET_NAME = "ProtocolLib.jar";

    private ProtocolLibBootstrap() {
    }

    public static boolean ensureLoaded(JavaPlugin plugin) {
        PluginManager pm = plugin.getServer().getPluginManager();
        Plugin existing = pm.getPlugin("ProtocolLib");
        if (existing != null) {
            if (!existing.isEnabled()) {
                pm.enablePlugin(existing);
            }
            return existing.isEnabled();
        }

        Path pluginsDir = plugin.getDataFolder().getAbsoluteFile().toPath().getParent();
        if (pluginsDir == null) {
            plugin.getLogger().severe("Could not resolve plugins directory for embedded ProtocolLib.");
            return false;
        }
        Path target = pluginsDir.resolve(TARGET_NAME);
        if (!Files.isRegularFile(target)) {
            if (!extract(plugin, target)) {
                return false;
            }
        }

        try {
            Plugin loaded = pm.loadPlugin(target.toFile());
            if (loaded != null) {
                loaded.onLoad();
                pm.enablePlugin(loaded);
                if (loaded.isEnabled()) {
                    plugin.getLogger().info("Embedded ProtocolLib loaded and enabled automatically.");
                    return true;
                }
            }
        } catch (Throwable runtimeLoadBlocked) {
            plugin.getLogger().log(Level.WARNING,
                    "Embedded ProtocolLib extracted to " + target.getFileName()
                            + " — restart the server once to activate it.");
            return false;
        }

        plugin.getLogger().warning("Embedded ProtocolLib extracted to " + target.getFileName()
                + " — restart the server once to activate it.");
        return false;
    }

    private static boolean extract(JavaPlugin plugin, Path target) {
        try (InputStream in = plugin.getResource(RESOURCE_PATH)) {
            if (in == null) {
                plugin.getLogger().severe("ProtocolLib is not installed and embedded " + RESOURCE_PATH + " is missing.");
                return false;
            }
            Files.createDirectories(target.getParent());
            Path tmp = Files.createTempFile(target.getParent(), "protocollib-", ".tmp");
            try {
                Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(tmp);
            }
            plugin.getLogger().info("Extracted embedded ProtocolLib to " + target.toAbsolutePath());
            return true;
        } catch (IOException error) {
            plugin.getLogger().log(Level.SEVERE, "Failed to extract embedded ProtocolLib", error);
            return false;
        }
    }
}
