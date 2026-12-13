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
import me.everyone.oculusai.detection.sentinel.SentinelSchema;
import me.everyone.oculusai.util.core.Service;
import me.everyone.oculusai.util.core.TickLoop;
import me.everyone.oculusai.util.network.UploadQueue;
import me.everyone.oculusai.util.player.PlayerData;

public final class SentinelDataset implements Service {

    public record Entry(UUID uuid, String name, String label) {
    }

    private final OculusAI plugin;
    private final Map<UUID, Entry> roster = new ConcurrentHashMap<>();
    private final Map<UUID, List<double[]>> captured = new ConcurrentHashMap<>();
    private volatile boolean collecting;
    private volatile long collectingSinceMs;
    private TickLoop.Handle task;

    public SentinelDataset(OculusAI plugin) {
        this.plugin = plugin;
    }

    @Override
    public void enable() {
        task = plugin.ticks().every(40L, this::sample);
    }

    @Override
    public void disable() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        collecting = false;
        captured.clear();
    }

    private void sample() {
        if (!collecting || plugin.sentinel() == null) {
            return;
        }
        for (Entry entry : roster.values()) {
            PlayerData data = plugin.data().get(entry.uuid());
            if (data == null || data.player() == null || !data.player().isOnline()) {
                continue;
            }
            double[] row = plugin.sentinel().snapshot(entry.uuid());
            List<double[]> rows = captured.computeIfAbsent(entry.uuid(), ignored -> new ArrayList<>());
            synchronized (rows) {
                rows.add(row);
            }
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

    public Entry entry(UUID uuid) {
        return roster.get(uuid);
    }

    public boolean collecting() {
        return collecting;
    }

    public long collectingSinceMs() {
        return collectingSinceMs;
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
                captured.computeIfAbsent(entry.uuid(), ignored -> new ArrayList<>());
                started++;
            }
        }
        return started;
    }

    public boolean serviceAccepts() {
        if (!plugin.api().datasetAccess()) return true;
        Set<Integer> offered = plugin.api().serviceSchemas();
        return offered.isEmpty() || offered.contains(SentinelSchema.VERSION);
    }

    public Map<String, CompletableFuture<Integer>> stop() {
        collecting = false;
        Map<String, CompletableFuture<Integer>> results = new LinkedHashMap<>();
        for (Entry entry : roster.values()) {
            List<double[]> bucket = captured.remove(entry.uuid());
            List<double[]> rows = new ArrayList<>();
            if (bucket != null) {
                synchronized (bucket) {
                    rows.addAll(bucket);
                }
            }
            if (rows.isEmpty()) {
                continue;
            }
            UploadQueue.Batch batch = new UploadQueue.Batch(
                    entry.label(),
                    entry.name(),
                    entry.uuid().toString(),
                    SentinelSchema.COLUMNS,
                    rows,
                    true,
                    "sentinel",
                    entry.uuid().toString(),
                    List.of(),
                    SentinelSchema.VERSION
            );
            results.put(entry.name(), plugin.uploads().submit(batch));
        }
        return results;
    }
}
