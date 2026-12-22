package me.everyone.packetapi;

import org.bukkit.plugin.java.JavaPlugin;

/**
 * Standalone Paper/Folia plugin entrypoint for OculusPacketAPI.
 */
public final class PacketApiPlugin extends JavaPlugin {

    @Override
    public void onEnable() {
        PacketManager manager = PacketAPI.init(this);
        getLogger().info("OculusPacketAPI v" + getDescription().getVersion()
                + " enabled (MC " + manager.version() + ").");
    }

    @Override
    public void onDisable() {
        PacketAPI.shutdown();
    }
}
