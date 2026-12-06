package me.everyone.oculusai.util.ui;

import java.util.UUID;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;

public final class PackSender {

    public static void send(Player player, UUID id, String url, byte[] hash,
                            String prompt, boolean required) {
        if (hash == null) {
            player.setResourcePack(url);
        } else {
            player.setResourcePack(url, hash);
        }
    }

    public static boolean ours(PlayerResourcePackStatusEvent event, UUID id) {
        return true;
    }

    private PackSender() {
    }
}
