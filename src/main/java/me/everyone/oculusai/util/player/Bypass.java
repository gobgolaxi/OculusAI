package me.everyone.oculusai.util.player;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.util.core.Service;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

public final class Bypass implements Service {

    private static final String PERMISSION = "oculusai.bypass";

    public record Toggle(boolean enabled, boolean saved) {
    }

    private final OculusAI plugin;
    private final Set<UUID> bypassed = ConcurrentHashMap.newKeySet();

    public Bypass(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        reload();
    }

    @Override
    public void disable() {
        bypassed.clear();
    }

    @Override
    public void reload() {
        bypassed.clear();
        File file = file();
        if (!file.isFile()) {
            return;
        }

        YamlConfiguration config = YamlConfiguration.loadConfiguration(file);
        for (String value : config.getStringList("players")) {
            try {
                bypassed.add(UUID.fromString(value));
            } catch (IllegalArgumentException malformed) {
                plugin.getLogger().warning("Ignoring a malformed UUID in bypass.yml: " + value);
            }
        }
    }

    public boolean isBypassed(Player player) {
        return player != null
                && (player.hasPermission(PERMISSION) || bypassed.contains(player.getUniqueId()));
    }

    public boolean managed(UUID uuid) {
        return uuid != null && bypassed.contains(uuid);
    }

    public Toggle toggle(UUID uuid) {
        boolean enabled = !bypassed.contains(uuid);
        Set<UUID> updated = new HashSet<>(bypassed);
        if (enabled) {
            updated.add(uuid);
        } else {
            updated.remove(uuid);
        }

        boolean saved = save(updated);
        bypassed.clear();
        bypassed.addAll(updated);
        clearState(uuid);
        return new Toggle(enabled, saved);
    }

    private void clearState(UUID uuid) {
        PlayerData data = plugin.data().get(uuid);
        if (data != null) {
            data.resetAfterDeath();
        }
        plugin.alerts().forget(uuid);
        plugin.punishments().forget(uuid);
    }

    private boolean save(Set<UUID> values) {
        List<String> ids = new ArrayList<>(values.size());
        for (UUID uuid : values) {
            ids.add(uuid.toString());
        }
        Collections.sort(ids);

        StringBuilder content = new StringBuilder();
        content.append("# Players exempted from analysis by /oai bypass.\n");
        content.append("# UUIDs are used so a name change does not lose the exemption.\n");
        if (ids.isEmpty()) {
            content.append("players: []\n");
        } else {
            content.append("players:\n");
            for (String id : ids) {
                content.append("- ").append(id).append('\n');
            }
        }

        try {
            Files.writeString(file().toPath(), content.toString(), StandardCharsets.UTF_8);
            return true;
        } catch (IOException exception) {
            plugin.getLogger().log(Level.WARNING, "Could not save bypass.yml", exception);
            return false;
        }
    }

    private File file() {
        return new File(plugin.getDataFolder(), "bypass.yml");
    }
}
