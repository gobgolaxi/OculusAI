package me.everyone.oculusai.util.core;

public interface Service {

    default void enable() {
    }

    default void disable() {
    }

    default void reload() {
    }

    default String name() {
        return getClass().getSimpleName();
    }
}
