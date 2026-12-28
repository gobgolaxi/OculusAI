package me.everyone.packetapi.packet;

import me.everyone.packetapi.packet.PacketFieldCache.BoundField;

/**
 * Indexed typed view over a slice of {@link BoundField}s on an NMS packet instance.
 */
public final class FieldAccessor<T> {

    private final Object target;
    private final BoundField[] fields;

    public FieldAccessor(Object target, BoundField[] fields) {
        this.target = target;
        this.fields = fields;
    }

    public int size() {
        return fields.length;
    }

    @SuppressWarnings("unchecked")
    public T read(int index) {
        if (index < 0 || index >= fields.length) {
            throw new IndexOutOfBoundsException("Field index " + index + " out of bounds for size " + fields.length);
        }
        return (T) fields[index].get(target);
    }

    @SuppressWarnings("unchecked")
    public T readSafely(int index) {
        if (index < 0 || index >= fields.length) {
            return null;
        }
        try {
            return (T) fields[index].get(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public FieldAccessor<T> write(int index, T value) {
        if (index < 0 || index >= fields.length) {
            throw new IndexOutOfBoundsException("Field index " + index + " out of bounds for size " + fields.length);
        }
        fields[index].set(target, value);
        return this;
    }

    public FieldAccessor<T> writeSafely(int index, T value) {
        if (index < 0 || index >= fields.length) {
            return this;
        }
        try {
            fields[index].set(target, value);
        } catch (Throwable ignored) {
        }
        return this;
    }
}
