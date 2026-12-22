package me.everyone.packetapi.protocol;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Allocates raw NMS packet instances when a packet class has no public no-arg constructor
 * (for example packets whose constructors require a live NMS Entity handle).
 */
public final class PacketAllocator {

    private static final Object UNSAFE;
    private static final Method ALLOCATE_INSTANCE;

    static {
        Object unsafe = null;
        Method alloc = null;
        try {
            Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
            Field f = unsafeClass.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            unsafe = f.get(null);
            alloc = unsafeClass.getMethod("allocateInstance", Class.class);
        } catch (Throwable ignored) {
        }
        UNSAFE = unsafe;
        ALLOCATE_INSTANCE = alloc;
    }

    private PacketAllocator() {
    }

    @SuppressWarnings("unchecked")
    public static <T> T allocate(Class<T> type) {
        try {
            Constructor<T> noArg = type.getDeclaredConstructor();
            noArg.setAccessible(true);
            return noArg.newInstance();
        } catch (Throwable ignored) {
        }
        if (UNSAFE != null && ALLOCATE_INSTANCE != null) {
            try {
                return (T) ALLOCATE_INSTANCE.invoke(UNSAFE, type);
            } catch (Throwable failure) {
                throw new IllegalStateException("Failed to allocate instance of " + type.getName(), failure);
            }
        }
        throw new IllegalStateException("No allocator available for " + type.getName());
    }
}
