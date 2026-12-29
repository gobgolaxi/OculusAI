package me.everyone.oculusai.movement;

import java.util.ArrayDeque;
import java.util.Deque;

/** A server-side value together with the older ones the client may still be acting on. */
final class Lagged<T> {

    /** Ticks an old value stays possible after the newer one was acknowledged. */
    private static final int LINGER = 6;

    private static final class Entry<T> {
        final T value;
        final long serial;
        int since;

        Entry(T value, long serial) {
            this.value = value;
            this.serial = serial;
        }
    }

    private final Deque<Entry<T>> entries = new ArrayDeque<>();

    /** Returns true when the value is new. */
    boolean set(T value, long serial) {
        Entry<T> newest = entries.peekFirst();
        if (newest != null && newest.value.equals(value)) {
            return false;
        }
        entries.addFirst(new Entry<>(value, serial));
        while (entries.size() > 6) {
            entries.removeLast();
        }
        return true;
    }

    void tick(long acked) {
        boolean settled = false;
        var each = entries.iterator();
        while (each.hasNext()) {
            Entry<T> entry = each.next();
            if (settled) {
                each.remove();
            } else if (entry.serial <= acked && ++entry.since > LINGER) {
                settled = true;
            }
        }
    }

    T newest() {
        return entries.isEmpty() ? null : entries.peekFirst().value;
    }

    boolean settled() {
        return entries.size() == 1;
    }

    boolean possible(T value) {
        for (Entry<T> entry : entries) {
            if (entry.value.equals(value)) {
                return true;
            }
        }
        return false;
    }

    java.util.List<T> values() {
        java.util.List<T> out = new java.util.ArrayList<>(entries.size());
        for (Entry<T> entry : entries) {
            out.add(entry.value);
        }
        return out;
    }

    void clear() {
        entries.clear();
    }
}
