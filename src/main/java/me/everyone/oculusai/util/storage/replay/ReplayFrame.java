package me.everyone.oculusai.util.storage.replay;

import java.util.List;

public record ReplayFrame(int tick,
                          double x, double y, double z,
                          float yaw, float pitch,
                          int flags,
                          double probability, double buffer,
                          List<Actor> actors,
                          List<Hit> hits) {

    public static final int FLAG_SPRINTING = 1;
    public static final int FLAG_SNEAKING = 1 << 1;
    public static final int FLAG_ON_GROUND = 1 << 2;
    public static final int FLAG_IN_WATER = 1 << 3;

    public record Actor(int id, int type, double x, double y, double z,
                        float yaw, float pitch, double health) {
    }

    public record Hit(int attacker, int victim, boolean crit, double damage) {
    }
}
