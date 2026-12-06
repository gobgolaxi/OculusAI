package me.everyone.oculusai.detection.crystal;

import me.everyone.oculusai.OculusAI;
import me.everyone.oculusai.util.player.EntityTracker;
import me.everyone.oculusai.util.player.PlayerData;
import org.bukkit.entity.Player;

public final class CrystalLook {

    private static final double EYE_RATIO = 1.62D / 1.8D;

    private CrystalLook() {
    }

    public static void update(OculusAI plugin, Player player, PlayerData data,
                              float yaw, float pitch) {
        EntityTracker.Tracked self = plugin.tracker().get(data.entityId());
        if (self == null) {
            return;
        }
        data.crystal().look(player.getWorld().getName(),
                self.x(), self.y() + self.height() * EYE_RATIO, self.z(), yaw, pitch);
    }
}
