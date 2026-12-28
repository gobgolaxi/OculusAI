package me.everyone.oculusai.npc;

import org.bukkit.Location;
import org.bukkit.entity.ArmorStand;

/** Legacy (1.16.5) floating hologram above an OculusBot NPC using an invisible marker ArmorStand. */
final class NpcHologram {

    static final double HEIGHT_OFFSET = 2.05D;

    private final ArmorStand stand;
    private String lastText;
    private double lastX;
    private double lastY;
    private double lastZ;

    private NpcHologram(ArmorStand stand, String initialText, Location loc) {
        this.stand = stand;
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
        ArmorStand entity = pos.getWorld().spawn(pos, ArmorStand.class, s -> {
            s.setVisible(false);
            s.setMarker(true);
            s.setGravity(false);
            s.setInvulnerable(true);
            s.setPersistent(false);
            s.setCustomName(text);
            s.setCustomNameVisible(true);
        });
        return new NpcHologram(entity, text, pos);
    }

    void updateText(String text) {
        if (!stand.isValid() || text == null || text.equals(lastText)) {
            return;
        }
        lastText = text;
        stand.setCustomName(text);
    }

    void moveTo(double npcX, double npcY, double npcZ) {
        if (!stand.isValid()) {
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
        stand.teleport(new Location(stand.getWorld(), npcX, targetY, npcZ));
    }

    boolean isValid() {
        return stand.isValid();
    }

    void remove() {
        if (stand.isValid()) {
            stand.remove();
        }
    }
}
