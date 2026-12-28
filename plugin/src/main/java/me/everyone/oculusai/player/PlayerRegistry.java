package me.everyone.oculusai.player;

import me.everyone.oculusai.core.Service;
import me.everyone.oculusai.core.threading.TickLoop;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import me.everyone.oculusai.OculusAI;
import org.bukkit.entity.Player;

public final class PlayerRegistry implements Service {

    private final OculusAI plugin;
    private volatile TickLoop.Handle onlineSync;
    private final Map<UUID, PlayerData> players = new ConcurrentHashMap<>();
    private final Map<UUID, java.util.List<PlayerData.Reading>> cachedReadings = new ConcurrentHashMap<>();

    private final Collection<PlayerData> view = Collections.unmodifiableCollection(players.values());

    public PlayerRegistry(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        plugin.getServer().getPluginManager().registerEvents(new PlayerListener(plugin), plugin);
        onlineSync = plugin.ticks().every(1L, 20L, this::reconcileOnlinePlayers);
    }

    private void reconcileOnlinePlayers() {
        for (Player player : plugin.getServer().getOnlinePlayers()) {
            PlayerData data = get(player);
            if (data != null && data.player() == player) {
                continue;
            }
            plugin.platform().onEntity(player, () -> {
                if (onlineSync == null || !player.isOnline()) {
                    return;
                }
                PlayerData current = get(player);
                if (current == null || current.player() != player) {
                    add(player);
                    plugin.tracker().follow(player);
                    plugin.replays().follow(player);
                }
            });
        }
    }

    @Override
    public void disable() {
        if (onlineSync != null) {
            onlineSync.cancel();
            onlineSync = null;
        }
        players.clear();
    }

    public PlayerData add(Player player) {
        return players.compute(player.getUniqueId(), (uuid, existing) -> {
            if (existing == null) {
                PlayerData fresh = new PlayerData(player, plugin.config().runningHorizon(),
                        plugin.config().checkAimSmoothWindows());
                java.util.List<PlayerData.Reading> saved = cachedReadings.remove(uuid);
                if ((saved == null || saved.isEmpty()) && plugin.history() != null) {
                    saved = plugin.history().readings(uuid);
                }
                fresh.restoreReadings(saved);
                return fresh;
            }
            existing.bind(player);
            return existing;
        });
    }

    public void remove(UUID uuid) {
        PlayerData removed = players.remove(uuid);
        if (removed != null) {
            java.util.List<PlayerData.Reading> snap = removed.readings();
            if (!snap.isEmpty()) {
                if (cachedReadings.size() > 2000) {
                    cachedReadings.clear();
                }
                cachedReadings.put(uuid, snap);
            }
        }
    }

    public void reconfigure() {
        int smoothWindows = plugin.config().checkAimSmoothWindows();
        for (PlayerData data : players.values()) {
            data.smoothWindows(smoothWindows);
        }
    }

    public PlayerData get(UUID uuid) {
        return players.get(uuid);
    }

    public PlayerData get(Player player) {
        return player == null ? null : players.get(player.getUniqueId());
    }

    public PlayerData byName(String name) {
        String nickname = name.startsWith("@") ? name.substring(1) : name;
        Player player = plugin.getServer().getPlayerExact(nickname);
        if (player == null) {
            for (Player online : plugin.getServer().getOnlinePlayers()) {
                if (online.getName().equalsIgnoreCase(nickname)) {
                    player = online;
                    break;
                }
            }
        }
        if (player == null || !player.isOnline()) {
            return null;
        }
        return get(player);
    }

    public Collection<PlayerData> all() {
        return view;
    }

    public int size() {
        return players.size();
    }
}
