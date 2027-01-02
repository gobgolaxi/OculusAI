package me.everyone.oculusai.check;

import org.bukkit.configuration.ConfigurationSection;

public interface Check {

    String id();

    default String enabledPath() {
        return "checks." + id() + ".enabled";
    }

    /** What a config without this check's line means. */
    default boolean enabledByDefault() {
        return true;
    }

    default boolean enabled(ConfigurationSection config) {
        return config.getBoolean(enabledPath(), enabledByDefault());
    }

    default boolean testOnly() {
        return false;
    }

    default boolean immediate() {
        return false;
    }

    default int confirmations() {
        return -1;
    }

    default long cooldownMs() {
        return -1;
    }

    default boolean reportsToService() {
        return false;
    }

    default boolean showsMetrics() {
        return false;
    }

    default String flag(me.everyone.oculusai.player.PlayerData data) {
        return null;
    }
}
