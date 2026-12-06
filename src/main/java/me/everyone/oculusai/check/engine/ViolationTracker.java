package me.everyone.oculusai.check.engine;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class ViolationTracker {

    private static final class Entry {
        double buffer;
        int vl;
        long lastFlagMs;
    }

    private final Map<String, Entry> entries = new ConcurrentHashMap<>();

    private static String key(UUID uuid, String checkId) {
        return uuid.toString() + "|" + checkId;
    }

    public synchronized double addBuffer(UUID uuid, String checkId, double amount, double cap) {
        Entry e = entries.computeIfAbsent(key(uuid, checkId), ignored -> new Entry());
        e.buffer = Math.min(cap, Math.max(0.0D, e.buffer + amount));
        return e.buffer;
    }

    public synchronized double decayBuffer(UUID uuid, String checkId, double amount) {
        Entry e = entries.get(key(uuid, checkId));
        if (e == null) {
            return 0.0D;
        }
        e.buffer = Math.max(0.0D, e.buffer - Math.abs(amount));
        return e.buffer;
    }

    public synchronized void resetBuffer(UUID uuid, String checkId) {
        Entry e = entries.get(key(uuid, checkId));
        if (e != null) {
            e.buffer = 0.0D;
        }
    }

    public synchronized double buffer(UUID uuid, String checkId) {
        Entry e = entries.get(key(uuid, checkId));
        return e == null ? 0.0D : e.buffer;
    }

    public synchronized int incrementVl(UUID uuid, String checkId) {
        Entry e = entries.computeIfAbsent(key(uuid, checkId), ignored -> new Entry());
        e.vl++;
        e.lastFlagMs = System.currentTimeMillis();
        return e.vl;
    }

    public synchronized int vl(UUID uuid, String checkId) {
        Entry e = entries.get(key(uuid, checkId));
        return e == null ? 0 : e.vl;
    }

    public synchronized long lastFlagMs(UUID uuid, String checkId) {
        Entry e = entries.get(key(uuid, checkId));
        return e == null ? 0L : e.lastFlagMs;
    }

    public synchronized void decayIdle(long idleMs) {
        long now = System.currentTimeMillis();
        entries.values().forEach(e -> {
            if (e.vl > 0 && now - e.lastFlagMs >= idleMs) {
                e.vl = Math.max(0, e.vl - 1);
                e.lastFlagMs = now;
            }
        });
    }

    public synchronized void forget(UUID uuid) {
        String prefix = uuid.toString() + "|";
        entries.keySet().removeIf(k -> k.startsWith(prefix));
    }

    public synchronized void clear() {
        entries.clear();
    }
}
