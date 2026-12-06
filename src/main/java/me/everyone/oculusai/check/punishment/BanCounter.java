package me.everyone.oculusai.check.punishment;

import java.io.File;
import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.util.core.Service;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

public final class BanCounter implements Service {

    private final OculusAI plugin;
    private final Map<UUID, Integer> counts = new ConcurrentHashMap<>();
    private final Set<UUID> bannedByUs = ConcurrentHashMap.newKeySet();

    public BanCounter(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        reload();
    }

    @Override
    public void disable() {
        counts.clear();
        bannedByUs.clear();
    }

    @Override
    public void reload() {
        counts.clear();
        bannedByUs.clear();
        File file = file();
        if (!file.isFile()) {
            return;
        }
        YamlConfiguration stored = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection section = stored.getConfigurationSection("counts");
        if (section != null) {
            for (String key : section.getKeys(false)) {
                UUID uuid = parse(key);
                if (uuid != null) {
                    counts.put(uuid, Math.max(0, section.getInt(key)));
                }
            }
        }
        for (String key : stored.getStringList("banned")) {
            UUID uuid = parse(key);
            if (uuid != null) {
                bannedByUs.add(uuid);
            }
        }
    }

    public int record(UUID uuid) {
        int next = counts.merge(uuid, 1, Integer::sum);
        save();
        return next;
    }

    public int count(UUID uuid) {
        return counts.getOrDefault(uuid, 0);
    }

    public void banned(UUID uuid) {
        counts.remove(uuid);
        bannedByUs.add(uuid);
        save();
    }

    public void seen(UUID uuid) {
        if (bannedByUs.remove(uuid)) {
            counts.remove(uuid);
            save();
            plugin.getLogger().info("Ban lifted for " + uuid
                    + " - their punishment count starts again.");
        }
    }

    public boolean bannedByUs(UUID uuid) {
        return bannedByUs.contains(uuid);
    }

    public void forget(UUID uuid) {
        boolean changed = counts.remove(uuid) != null;
        changed |= bannedByUs.remove(uuid);
        if (changed) {
            save();
        }
    }

    private UUID parse(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException malformed) {
            plugin.getLogger().warning("Ignoring a malformed UUID in bans.yml: " + value);
            return null;
        }
    }

    private void save() {
        YamlConfiguration out = new YamlConfiguration();
        for (Map.Entry<UUID, Integer> entry : counts.entrySet()) {
            out.set("counts." + entry.getKey(), entry.getValue());
        }
        out.set("banned", bannedByUs.stream().map(UUID::toString).toList());
        try {
            out.save(file());
        } catch (IOException failure) {
            plugin.getLogger().log(Level.WARNING,
                    "Could not save bans.yml: the ban counts will reset after a restart.",
                    failure);
        }
    }

    private File file() {
        return new File(plugin.getDataFolder(), "bans.yml");
    }
}
