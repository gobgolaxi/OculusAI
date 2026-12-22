package me.everyone.packetapi.packet;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Caches non-static declared fields (including superclass fields) per NMS packet class,
 * pre-bucketed by type and bound to {@link MethodHandle} getters/setters for near-native
 * hot-path reads and writes without per-packet reflection overhead.
 */
public final class PacketFieldCache {

    private static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();
    private static final Map<Class<?>, ClassLayout> CACHE = new ConcurrentHashMap<>();

    private PacketFieldCache() {
    }

    public static ClassLayout layout(Class<?> packetClass) {
        return CACHE.computeIfAbsent(packetClass, ClassLayout::scan);
    }

    public static final class BoundField {
        private final Field field;
        private final MethodHandle getter;
        private final MethodHandle setter;

        private BoundField(Field field) {
            this.field = field;
            MethodHandle g = null;
            MethodHandle s = null;
            try {
                g = LOOKUP.unreflectGetter(field);
            } catch (Throwable ignored) {
            }
            try {
                s = LOOKUP.unreflectSetter(field);
            } catch (Throwable ignored) {
            }
            this.getter = g;
            this.setter = s;
        }

        public Field field() {
            return field;
        }

        public Object get(Object target) {
            if (getter != null) {
                try {
                    return getter.invoke(target);
                } catch (Throwable ignored) {
                }
            }
            try {
                return field.get(target);
            } catch (IllegalAccessException ex) {
                throw new IllegalStateException("Failed to read field " + field.getName(), ex);
            }
        }

        public void set(Object target, Object value) {
            if (setter != null) {
                try {
                    setter.invoke(target, value);
                    return;
                } catch (Throwable ignored) {
                }
            }
            try {
                field.set(target, value);
            } catch (IllegalAccessException ex) {
                throw new IllegalStateException("Failed to write field " + field.getName(), ex);
            }
        }

        public int getInt(Object target) {
            try {
                return field.getInt(target);
            } catch (Throwable ignored) {
                Object v = get(target);
                return v instanceof Number n ? n.intValue() : 0;
            }
        }

        public double getDouble(Object target) {
            try {
                return field.getDouble(target);
            } catch (Throwable ignored) {
                Object v = get(target);
                return v instanceof Number n ? n.doubleValue() : 0.0D;
            }
        }

        public float getFloat(Object target) {
            try {
                return field.getFloat(target);
            } catch (Throwable ignored) {
                Object v = get(target);
                return v instanceof Number n ? n.floatValue() : 0.0F;
            }
        }

        public boolean getBoolean(Object target) {
            try {
                return field.getBoolean(target);
            } catch (Throwable ignored) {
                return Boolean.TRUE.equals(get(target));
            }
        }

        public byte getByte(Object target) {
            try {
                return field.getByte(target);
            } catch (Throwable ignored) {
                Object v = get(target);
                return v instanceof Number n ? n.byteValue() : 0;
            }
        }

        public short getShort(Object target) {
            try {
                return field.getShort(target);
            } catch (Throwable ignored) {
                Object v = get(target);
                return v instanceof Number n ? n.shortValue() : 0;
            }
        }

        public long getLong(Object target) {
            try {
                return field.getLong(target);
            } catch (Throwable ignored) {
                Object v = get(target);
                return v instanceof Number n ? n.longValue() : 0L;
            }
        }
    }

    public static final class ClassLayout {
        private final BoundField[] allFields;
        private final BoundField[] ints;
        private final BoundField[] doubles;
        private final BoundField[] floats;
        private final BoundField[] booleans;
        private final BoundField[] bytes;
        private final BoundField[] shorts;
        private final BoundField[] longs;
        private final BoundField[] strings;
        private final BoundField[] uuids;
        private final BoundField[] lists;

        private ClassLayout(
                BoundField[] allFields,
                BoundField[] ints,
                BoundField[] doubles,
                BoundField[] floats,
                BoundField[] booleans,
                BoundField[] bytes,
                BoundField[] shorts,
                BoundField[] longs,
                BoundField[] strings,
                BoundField[] uuids,
                BoundField[] lists
        ) {
            this.allFields = allFields;
            this.ints = ints;
            this.doubles = doubles;
            this.floats = floats;
            this.booleans = booleans;
            this.bytes = bytes;
            this.shorts = shorts;
            this.longs = longs;
            this.strings = strings;
            this.uuids = uuids;
            this.lists = lists;
        }

        private static ClassLayout scan(Class<?> clazz) {
            List<BoundField> all = new ArrayList<>();
            List<BoundField> ints = new ArrayList<>();
            List<BoundField> doubles = new ArrayList<>();
            List<BoundField> floats = new ArrayList<>();
            List<BoundField> booleans = new ArrayList<>();
            List<BoundField> bytes = new ArrayList<>();
            List<BoundField> shorts = new ArrayList<>();
            List<BoundField> longs = new ArrayList<>();
            List<BoundField> strings = new ArrayList<>();
            List<BoundField> uuids = new ArrayList<>();
            List<BoundField> lists = new ArrayList<>();

            Class<?> current = clazz;
            while (current != null && current != Object.class) {
                for (Field field : current.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers())) {
                        continue;
                    }
                    try {
                        field.setAccessible(true);
                    } catch (Throwable ignored) {
                        continue;
                    }
                    BoundField bound = new BoundField(field);
                    all.add(bound);
                    Class<?> t = field.getType();
                    if (t == int.class || t == Integer.class) {
                        ints.add(bound);
                    } else if (t == double.class || t == Double.class) {
                        doubles.add(bound);
                    } else if (t == float.class || t == Float.class) {
                        floats.add(bound);
                    } else if (t == boolean.class || t == Boolean.class) {
                        booleans.add(bound);
                    } else if (t == byte.class || t == Byte.class) {
                        bytes.add(bound);
                    } else if (t == short.class || t == Short.class) {
                        shorts.add(bound);
                    } else if (t == long.class || t == Long.class) {
                        longs.add(bound);
                    } else if (t == String.class) {
                        strings.add(bound);
                    } else if (t == UUID.class) {
                        uuids.add(bound);
                    } else if (List.class.isAssignableFrom(t)) {
                        lists.add(bound);
                    }
                }
                current = current.getSuperclass();
            }

            return new ClassLayout(
                    all.toArray(BoundField[]::new),
                    ints.toArray(BoundField[]::new),
                    doubles.toArray(BoundField[]::new),
                    floats.toArray(BoundField[]::new),
                    booleans.toArray(BoundField[]::new),
                    bytes.toArray(BoundField[]::new),
                    shorts.toArray(BoundField[]::new),
                    longs.toArray(BoundField[]::new),
                    strings.toArray(BoundField[]::new),
                    uuids.toArray(BoundField[]::new),
                    lists.toArray(BoundField[]::new)
            );
        }

        public BoundField[] allFields() { return allFields; }
        public BoundField[] ints() { return ints; }
        public BoundField[] doubles() { return doubles; }
        public BoundField[] floats() { return floats; }
        public BoundField[] booleans() { return booleans; }
        public BoundField[] bytes() { return bytes; }
        public BoundField[] shorts() { return shorts; }
        public BoundField[] longs() { return longs; }
        public BoundField[] strings() { return strings; }
        public BoundField[] uuids() { return uuids; }
        public BoundField[] lists() { return lists; }
    }
}
