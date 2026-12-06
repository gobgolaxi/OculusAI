package me.everyone.oculusai.npc;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.bukkit.Location;
import org.junit.jupiter.api.Test;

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
}
