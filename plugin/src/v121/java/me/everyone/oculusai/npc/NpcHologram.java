package me.everyone.oculusai.npc;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.TextDisplay;

/** Modern (1.21+) floating hologram above an OculusBot NPC using TextDisplay. */
final class NpcHologram {

    static final double HEIGHT_OFFSET = 2.15D;

    private final TextDisplay display;
    private String lastText;
    private double lastX;
    private double lastY;
    private double lastZ;

    private NpcHologram(TextDisplay display, String initialText, Location loc) {
        this.display = display;
        this.lastText = initialText;
        this.lastX = loc.getX();
        this.lastY = loc.getY();
        this.lastZ = loc.getZ();
    }

    static NpcHologram spawn(Location npcLoc, String text) {
        if (npcLoc == null || npcLoc.getWorld() == null) {
            return null;
        }
        Location pos = npcLoc.clone().add(0.0D, HEIGHT_OFFSET, 0.0D);
        TextDisplay entity = pos.getWorld().spawn(pos, TextDisplay.class, d -> {
            d.setText(text);
            d.setBillboard(Display.Billboard.CENTER);
            d.setShadowed(true);
            d.setSeeThrough(false);
            d.setLineWidth(260);
            d.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
            d.setTeleportDuration(1);
            d.setPersistent(false);
            d.setInvulnerable(true);
        });
        return new NpcHologram(entity, text, pos);
    }

    void updateText(String text) {
        if (!display.isValid() || text == null || text.equals(lastText)) {
            return;
        }
        lastText = text;
        display.setText(text);
    }

    void moveTo(double npcX, double npcY, double npcZ) {
        if (!display.isValid()) {
            return;
        }
        double targetY = npcY + HEIGHT_OFFSET;
        double dx = npcX - lastX;
        double dy = targetY - lastY;
        double dz = npcZ - lastZ;
        if (dx * dx + dy * dy + dz * dz < 4.0e-6D) {
            return;
        }
        lastX = npcX;
        lastY = targetY;
        lastZ = npcZ;
        display.teleport(new Location(display.getWorld(), npcX, targetY, npcZ));
    }

    boolean isValid() {
        return display.isValid();
    }

    void remove() {
        if (display.isValid()) {
            display.remove();
        }
    }
}
