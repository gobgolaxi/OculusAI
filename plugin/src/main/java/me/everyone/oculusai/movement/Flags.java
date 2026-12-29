package me.everyone.oculusai.movement;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Counts how often each kind of movement was flagged. Levels fade with time and survive a rejoin. */
public final class Flags {

    public enum Kind {
        SIMULATION("simulation"), TIMER("timer"), GROUND("groundspoof"),
        INVENTORY("inventorymove"), SWAP("inventoryswap"), ACTIONS("multiactions"), BLINK("blink"),
        PACKETS("badpackets"), VELOCITY("velocity"), HITBOX("hitbox"), REACH("reach"), WALL("wallhit"),
        BLOCKS("blockreach"), VEHICLE("vehicle"), PUSH("nopush"), BREAK("fastbreak"), PLACE("fastplace"),
        USE("fastuse"), CRITICALS("criticals"), SPRINT("keepsprint"), TOTEM("autototem"), BACKTRACK("backtrack"),
        STRAFE("strafe"), DIRECTION("direction"), AIRSTUCK("airstuck");

        public final String id;

        Kind(String id) {
            this.id = id;
        }
    }

    /** A console command that runs when a level reaches {@code at}. */
    public record Action(int at, String command) {

        /** Reads "20: kick %player%"; null when it is not of that form. */
        public static Action parse(String line) {
            int colon = line == null ? -1 : line.indexOf(':');
            if (colon < 1) {
                return null;
            }
            String command = line.substring(colon + 1).trim();
            if (command.startsWith("/")) {
                command = command.substring(1).trim();
            }
            try {
                int at = Integer.parseInt(line.substring(0, colon).trim());
                return at < 1 || command.isEmpty() ? null : new Action(at, command);
            } catch (NumberFormatException notALevel) {
                return null;
            }
        }

        public String fill(String player, String check, int level) {
            return command.replace("%player%", player).replace("%check%", check)
                    .replace("%vl%", Integer.toString(level));
        }
    }

    /** The level after a flag, and the actions it has just reached. */
    public record Raised(int level, List<Action> reached) {
    }

    private record Key(UUID player, Kind kind) {
    }

    private record Level(double value, long atMillis) {
    }

    private final Map<Key, Level> levels = new ConcurrentHashMap<>();
    private volatile long fadeMillis = 30_000L;

    /** One level is lost every {@code seconds}. */
    public void fade(double seconds) {
        fadeMillis = Math.max(1L, (long) (seconds * 1000.0D));
    }

    public Raised add(UUID player, Kind kind, List<Action> actions, long nowMillis) {
        int[] level = new int[2];
        levels.compute(new Key(player, kind), (key, old) -> {
            double faded = faded(old, nowMillis);
            level[0] = (int) Math.ceil(faded);
            level[1] = (int) Math.ceil(faded + 1.0D);
            return new Level(faded + 1.0D, nowMillis);
        });
        List<Action> reached = new ArrayList<>(0);
        for (Action action : actions) {
            if (level[0] < action.at() && level[1] >= action.at()) {
                reached.add(action);
            }
        }
        return new Raised(level[1], reached);
    }

    public int level(UUID player, Kind kind, long nowMillis) {
        return (int) Math.ceil(faded(levels.get(new Key(player, kind)), nowMillis));
    }

    /** Drops what has faded away entirely. */
    public void sweep(long nowMillis) {
        levels.values().removeIf(level -> faded(level, nowMillis) <= 0.0D);
    }

    int size() {
        return levels.size();
    }

    private double faded(Level level, long nowMillis) {
        return level == null ? 0.0D
                : Math.max(0.0D, level.value() - (double) (nowMillis - level.atMillis()) / fadeMillis);
    }
}
