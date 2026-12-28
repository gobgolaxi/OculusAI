package me.everyone.oculusai.check.punishment;

import java.util.logging.Level;
import java.util.logging.Logger;
import me.everyone.packetapi.PacketAPI;
import me.everyone.packetapi.packet.PacketContainer;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

final class KickCamera {

    private float yaw;
    private float pitch;
    private boolean active;

    void start(Player player, Logger logger) {
        Location view = player.getLocation();
        yaw = view.getYaw();
        pitch = view.getPitch();
        active = true;
        frame(player, logger, 0, 1);
    }

    void frame(Player player, Logger logger, int tick, int total) {
        if (!active || !player.isOnline() || player.isDead()) {
            return;
        }
        double progress = Math.min(1.0D, (double) tick / total);
        double drift = Math.sin(Math.PI * progress);
        float angle = yaw + (float) (2.5D * drift);
        float tilt = (float) Math.max(-90.0D, Math.min(90.0D, pitch + 8.0D * drift));

        Location view = player.getEyeLocation();
        view.setYaw(angle);
        view.setPitch(tilt);
        Vector target = view.toVector().add(view.getDirection().multiply(64.0D));
        try {
            sendLookAt(player, target);
        } catch (RuntimeException unavailable) {
            active = false;
            logger.log(Level.WARNING, "Could not lock the player's view for the kick animation", unavailable);
        }
    }

    private static void sendLookAt(Player player, Vector target) {
        var api = PacketAPI.get();
        PacketContainer packet = api.packets().lookAt(target.getX(), target.getY(), target.getZ(), true);
        api.sendPacketSilently(player, packet);
    }
}
