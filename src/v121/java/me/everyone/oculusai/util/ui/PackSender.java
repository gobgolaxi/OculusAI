package me.everyone.oculusai.util.ui;

import java.util.UUID;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;

public final class PackSender {

    public static void send(Player player, UUID id, String url, byte[] hash,
                            String prompt, boolean required) {
        player.addResourcePack(id, url, hash, prompt, required);
    }

    public static boolean ours(PlayerResourcePackStatusEvent event, UUID id) {
        return id.equals(event.getID());
    }

    private PackSender() {
    }
}
