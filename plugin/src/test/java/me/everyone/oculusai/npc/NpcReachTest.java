package me.everyone.oculusai.npc;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.bukkit.Location;
import org.junit.jupiter.api.Test;
import me.everyone.oculusai.player.combat.MeleeHitbox;
import org.bukkit.util.Vector;

final class NpcReachTest {
    @Test
    void rejectsTheOldFourBlockDummyHit() {
        Npc npc = dummyAt(4.0D, 0, 0);
        assertFalse(npc.withinMeleeReach(new Location(null, 0, 1.62D, 0)));
    }

    @Test
    void allowsThreeBlocksToTheFrontOfTheDummyHitbox() {
        Npc npc = dummyAt(3.3D, 0, 0);
        assertTrue(npc.withinMeleeReach(new Location(null, 0, 1.62D, 0)));
        assertFalse(dummyAt(3.301D, 0, 0)
                .withinMeleeReach(new Location(null, 0, 1.62D, 0)));
    }

    @Test
    void usesTheActualEyeHeightForVerticalAttacks() {
        Npc npc = dummyAt(0, 0, 0);
        assertTrue(npc.withinMeleeReach(new Location(null, 0, 4.8D, 0)));
        assertFalse(npc.withinMeleeReach(new Location(null, 0, 4.801D, 0)));
    }

    private static Npc dummyAt(double x, double y, double z) {
        return new Npc(1, UUID.randomUUID(), "Dummy", null, null,
                new Location(null, x, y, z), NpcOptions.DEFAULT);
    }

    @Test
    void dummyHitboxRejectsLookingBesideItOrAway() {
        Npc npc = dummyAt(0, 0, 2.7D);
        assertTrue(MeleeHitbox.intersects(new Location(null, 0, 1.62D, 0), npc.boundingBox(), 0.03D));
        assertTrue(MeleeHitbox.intersects(new Location(null, 0.329D, 1.62D, 0), npc.boundingBox(), 0.03D));
        assertFalse(MeleeHitbox.intersects(new Location(null, 0.331D, 1.62D, 0), npc.boundingBox(), 0.03D));
        Location away = new Location(null, 0, 1.62D, 0);
        away.setDirection(new Vector(0, 0, -1));
        assertFalse(MeleeHitbox.intersects(away, npc.boundingBox(), 0.03D));
    }
}
