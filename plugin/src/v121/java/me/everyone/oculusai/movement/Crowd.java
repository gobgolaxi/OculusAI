package me.everyone.oculusai.movement;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** The other players as one client has them. Used on that client's connection thread only. */
final class Crowd {

    private enum What { MOVE, SYNC, TELEPORT, SPAWN, REMOVE, OTHER }

    private static final Map<Class<?>, What> KINDS = new ConcurrentHashMap<>();
    private static final Map<Class<?>, Map<String, MethodHandle>> GETTERS = new ConcurrentHashMap<>();
    private static final Map<Object, Boolean> PLAYERS = new ConcurrentHashMap<>();

    private final Map<Integer, Seen> seen = new HashMap<>();

    /** Learns from a packet to the client; {@code serial} is that of the ping sent next. */
    void sent(Object packet, long serial) {
        What what = KINDS.computeIfAbsent(packet.getClass(), Crowd::kind);
        switch (what) {
            case MOVE -> {
                Seen one = seen.get((int) get(packet, "entityId"));
                if (one != null) {
                    boolean moves = (boolean) get(packet, "hasPos");
                    one.move(serial, moves ? (short) get(packet, "xa") : 0, moves ? (short) get(packet, "ya") : 0,
                            moves ? (short) get(packet, "za") : 0);
                }
            }
            case SYNC -> {
                Seen one = seen.get((int) get(packet, "id"));
                if (one != null) {
                    Object at = get(get(packet, "values"), "position");
                    one.put(serial, (double) get(at, "x"), (double) get(at, "y"), (double) get(at, "z"));
                }
            }
            case TELEPORT -> {
                Seen one = seen.get((int) get(packet, "id"));
                if (one != null) {
                    one.unsure(100);
                }
            }
            case SPAWN -> {
                if (PLAYERS.computeIfAbsent(get(packet, "type"), type -> type.toString().endsWith("player"))) {
                    Seen one = new Seen((double) get(packet, "x"), (double) get(packet, "y"), (double) get(packet, "z"));
                    one.unsure(20);
                    seen.put((int) get(packet, "id"), one);
                }
            }
            case REMOVE -> {
                if (!seen.isEmpty()) {
                    for (Object id : (Iterable<?>) get(packet, "entityIds")) {
                        seen.remove((Integer) id);
                    }
                }
            }
            default -> {
            }
        }
    }

    /** Where the client draws this player right now, or null when unknown. */
    double[] region(int entity, long acked) {
        Seen one = seen.get(entity);
        if (one == null || !one.known()) {
            return null;
        }
        one.arrive(acked);
        return one.region();
    }

    /** Whether exactly one other player surely overlaps with one standing here, off its middle. */
    boolean overlaps(double x, double y, double z) {
        int close = 0;
        boolean surely = false;
        for (Seen one : seen.values()) {
            double[] at = one.region();
            double leastX = at[0] <= x && x <= at[3] ? 0.0D : Math.min(Math.abs(at[0] - x), Math.abs(at[3] - x));
            double leastZ = at[2] <= z && z <= at[5] ? 0.0D : Math.min(Math.abs(at[2] - z), Math.abs(at[5] - z));
            if (Math.max(leastX, leastZ) > 1.0D || at[1] > y + 3.0D || at[4] < y - 3.0D) {
                continue;
            }
            close++;
            double mostX = Math.max(Math.abs(at[0] - x), Math.abs(at[3] - x));
            double mostZ = Math.max(Math.abs(at[2] - z), Math.abs(at[5] - z));
            surely = one.known() && Math.max(mostX, mostZ) < 0.5D && Math.max(leastX, leastZ) > 0.15D
                    && at[1] > y - 1.2D && at[4] < y + 1.2D;
        }
        return close == 1 && surely;
    }

    void tick(long acked) {
        for (Seen one : seen.values()) {
            one.arrive(acked);
            one.tick();
        }
    }

    void clear() {
        seen.clear();
    }

    private static What kind(Class<?> type) {
        String name = type.getName();
        name = name.substring(name.lastIndexOf('.') + 1);
        if (name.startsWith("ClientboundMoveEntityPacket")) {
            return What.MOVE;
        }
        return switch (name) {
            case "ClientboundEntityPositionSyncPacket" -> What.SYNC;
            case "ClientboundTeleportEntityPacket" -> What.TELEPORT;
            case "ClientboundAddEntityPacket" -> What.SPAWN;
            case "ClientboundRemoveEntitiesPacket" -> What.REMOVE;
            default -> What.OTHER;
        };
    }

    private static Object get(Object owner, String field) {
        MethodHandle getter = GETTERS.computeIfAbsent(owner.getClass(), type -> new ConcurrentHashMap<>())
                .computeIfAbsent(field, name -> getter(owner.getClass(), name));
        try {
            return (Object) getter.invokeExact(owner);
        } catch (Throwable failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static MethodHandle getter(Class<?> type, String name) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            try {
                var field = c.getDeclaredField(name);
                field.setAccessible(true);
                return MethodHandles.lookup().unreflectGetter(field)
                        .asType(MethodType.methodType(Object.class, Object.class));
            } catch (NoSuchFieldException above) {
                // Declared further up.
            } catch (IllegalAccessException closed) {
                break;
            }
        }
        throw new IllegalStateException("No field " + name + " in " + type.getName());
    }
}
