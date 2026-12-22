package me.everyone.packetapi.packet;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import me.everyone.packetapi.protocol.PacketType;

/**
 * Lightweight wrapper around a raw NMS packet object, providing both zero-allocation
 * primitive fast-path accessors and ergonomic indexed {@link FieldAccessor} views.
 */
public final class PacketContainer {

    private final PacketType type;
    private final Object handle;
    private final PacketFieldCache.ClassLayout layout;

    public PacketContainer(PacketType type, Object handle) {
        this.type = Objects.requireNonNull(type, "type");
        this.handle = Objects.requireNonNull(handle, "handle");
        this.layout = PacketFieldCache.layout(handle.getClass());
    }

    public PacketType type() {
        return type;
    }

    public Object handle() {
        return handle;
    }

    // ── Zero-allocation primitive fast paths ──────────────────────────────────

    public int readInt(int index, int fallback) {
        var arr = layout.ints();
        return index >= 0 && index < arr.length ? arr[index].getInt(handle) : fallback;
    }

    public double readDouble(int index, double fallback) {
        var arr = layout.doubles();
        return index >= 0 && index < arr.length ? arr[index].getDouble(handle) : fallback;
    }

    public float readFloat(int index, float fallback) {
        var arr = layout.floats();
        return index >= 0 && index < arr.length ? arr[index].getFloat(handle) : fallback;
    }

    public boolean readBoolean(int index, boolean fallback) {
        var arr = layout.booleans();
        return index >= 0 && index < arr.length ? arr[index].getBoolean(handle) : fallback;
    }

    public byte readByte(int index, byte fallback) {
        var arr = layout.bytes();
        return index >= 0 && index < arr.length ? arr[index].getByte(handle) : fallback;
    }

    public short readShort(int index, short fallback) {
        var arr = layout.shorts();
        return index >= 0 && index < arr.length ? arr[index].getShort(handle) : fallback;
    }

    public long readLong(int index, long fallback) {
        var arr = layout.longs();
        return index >= 0 && index < arr.length ? arr[index].getLong(handle) : fallback;
    }

    // ── Indexed FieldAccessor views ───────────────────────────────────────────

    public FieldAccessor<Integer> ints() {
        return new FieldAccessor<>(handle, layout.ints());
    }

    public FieldAccessor<Double> doubles() {
        return new FieldAccessor<>(handle, layout.doubles());
    }

    public FieldAccessor<Float> floats() {
        return new FieldAccessor<>(handle, layout.floats());
    }

    public FieldAccessor<Boolean> booleans() {
        return new FieldAccessor<>(handle, layout.booleans());
    }

    public FieldAccessor<Byte> bytes() {
        return new FieldAccessor<>(handle, layout.bytes());
    }

    public FieldAccessor<Short> shorts() {
        return new FieldAccessor<>(handle, layout.shorts());
    }

    public FieldAccessor<Long> longs() {
        return new FieldAccessor<>(handle, layout.longs());
    }

    public FieldAccessor<String> strings() {
        return new FieldAccessor<>(handle, layout.strings());
    }

    public FieldAccessor<UUID> uuids() {
        return new FieldAccessor<>(handle, layout.uuids());
    }

    @SuppressWarnings("rawtypes")
    public FieldAccessor<List> lists() {
        return new FieldAccessor<>(handle, layout.lists());
    }

    public FieldAccessor<Object> fields() {
        return new FieldAccessor<>(handle, layout.allFields());
    }
}
