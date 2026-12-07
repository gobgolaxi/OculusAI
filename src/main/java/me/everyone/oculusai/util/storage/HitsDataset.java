package me.everyone.oculusai.util.storage;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.detection.hits.HitsSchema;
import me.everyone.oculusai.util.core.Service;
import me.everyone.oculusai.util.network.UploadQueue;
import me.everyone.oculusai.util.player.PlayerData;

public final class HitsDataset implements Service {

    public record Entry(UUID uuid, String name, String label) {
    }

    private final OculusAI plugin;
    private final Map<UUID, Entry> roster = new ConcurrentHashMap<>();
    private final Map<UUID, List<double[]>> captured = new ConcurrentHashMap<>();
    private volatile boolean collecting;
    private volatile long collectingSinceMs;

    public HitsDataset(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
    }

    @Override
    public void disable() {
        collecting = false;
        captured.clear();
    }

    public void recordWindow(UUID uuid, double[] row) {
        if (!collecting || uuid == null || row == null || !roster.containsKey(uuid)) {
            return;
        }
        List<double[]> rows = captured.computeIfAbsent(uuid, ignored -> new ArrayList<>());
        synchronized (rows) {
            rows.add(row.clone());
        }
    }

    public void enrol(PlayerData data, String label) {
        roster.put(data.uuid(), new Entry(data.uuid(), data.name(), label));
        captured.computeIfAbsent(data.uuid(), ignored -> new ArrayList<>());
    }

    public boolean unenrol(UUID uuid) {
        Entry removed = roster.remove(uuid);
        captured.remove(uuid);
        return removed != null;
    }

    public Entry byName(String name) {
        for (Entry entry : roster.values()) {
            if (entry.name().equalsIgnoreCase(name)) {
                return entry;
            }
        }
        return null;
    }

    public Collection<Entry> roster() {
        return roster.values();
    }

    public boolean collecting() {
        return collecting;
    }

    public int recorded(UUID uuid) {
        PlayerData data = plugin.data().get(uuid);
        List<double[]> rows = captured.get(uuid);
        if (rows == null) {
            return data == null ? -1 : 0;
        }
        synchronized (rows) {
            return rows.size();
        }
    }

    public int start() {
        if (!collecting) {
            collectingSinceMs = System.currentTimeMillis();
        }
        collecting = true;
        int started = 0;
        for (Entry entry : roster.values()) {
            PlayerData data = plugin.data().get(entry.uuid());
            if (data != null && data.player() != null && data.player().isOnline()) {
                started++;
            }
        }
        return started;
    }

    public boolean serviceAccepts() {
        Set<Integer> accepted = plugin.api().serviceSchemas();
        return accepted.isEmpty() || accepted.contains(HitsSchema.SCHEMA);
    }

    public Map<String, CompletableFuture<Integer>> stop() {
        collecting = false;
        collectingSinceMs = 0L;
        Map<String, CompletableFuture<Integer>> results = new LinkedHashMap<>();
        for (Entry entry : roster.values()) {
            List<double[]> rows = captured.remove(entry.uuid());
            if (rows == null) {
                continue;
            }
            List<double[]> snapshot;
            synchronized (rows) {
                if (rows.isEmpty()) {
                    continue;
                }
                snapshot = new ArrayList<>(rows);
                rows.clear();
            }
            UploadQueue.Batch batch = new UploadQueue.Batch(
                    entry.label(),
                    entry.name(),
                    entry.uuid().toString(),
                    HitsSchema.FEATURES,
                    snapshot,
                    true,
                    "hits",
                    entry.uuid().toString(),
                    List.of(),
                    HitsSchema.SCHEMA
            );
            results.put(entry.name(), plugin.uploads().submit(batch));
        }
        return results;
    }
}
