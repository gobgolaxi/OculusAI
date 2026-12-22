package me.everyone.oculusai.npc.arena;

import java.util.List;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.TextDisplay;

final class ArenaGuide {
    private ArenaGuide() {}

    static List<Entity> spawn(Location position, List<String> lines) {
        return List.of(position.getWorld().spawn(position, TextDisplay.class, display -> {
            display.setText(String.join("\n", lines));
            display.setBillboard(Display.Billboard.CENTER);
            display.setLineWidth(360);
            display.setViewRange(2.0F);
            display.setSeeThrough(true);
            display.setShadowed(true);
            display.setBackgroundColor(Color.fromARGB(210, 25, 20, 19));
            display.setPersistent(false);
            display.setInvulnerable(true);
        }));
    }
}
