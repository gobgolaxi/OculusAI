package me.everyone.oculusai.npc.arena;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;

final class ArenaGuide {
    private ArenaGuide() {}

    static List<Entity> spawn(Location position, List<String> lines) {
        List<Entity> stands = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            Location at = position.clone().add(0, (lines.size() - 1 - i) * 0.27D, 0);
            stands.add(at.getWorld().spawn(at, ArmorStand.class, stand -> {
                stand.setVisible(false);
                stand.setMarker(true);
                stand.setGravity(false);
                stand.setInvulnerable(true);
                stand.setPersistent(false);
                stand.setCustomName(line);
                stand.setCustomNameVisible(true);
            }));
        }
        return stands;
    }
}
