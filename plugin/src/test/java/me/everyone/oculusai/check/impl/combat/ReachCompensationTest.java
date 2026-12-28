package me.everyone.oculusai.check.impl.combat;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.UUID;
import me.everyone.oculusai.player.combat.EntityTracker;
import org.bukkit.World;
import org.bukkit.Location;
import org.bukkit.util.BoundingBox;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ReachCompensationTest {
    private final UUID worldId = UUID.randomUUID();
    private final World world = (World) Proxy.newProxyInstance(World.class.getClassLoader(),
            new Class<?>[]{World.class}, (p, m, args) -> {
                if (m.getName().equals("getUID")) return worldId;
                throw new UnsupportedOperationException(m.getName());
            });
    private final BoundingBox current = new BoundingBox(4.28, 0, -.3, 4.88, 1.8, .3);

    private EntityTracker.Tracked sample(long at, UUID id) {
        return new EntityTracker.Tracked(3.2, 0, 0, .6, 1.8, true, id, at);
    }

    @Test void acceptsRecentReachablePositionOfMovingTarget() {
        assertEquals(2.9, CombatReachA.compensatedDistance(new Location(world, 0, 1.62, 0),
                current, List.of(sample(850, worldId)), 1000, 137), 1e-9);
    }

    @Test void ignoresStaleFutureAndOtherWorldHistory() {
        for (var entry : List.of(sample(600, worldId), sample(1001, worldId),
                sample(850, UUID.randomUUID()))) {
            assertEquals(4.28, CombatReachA.compensatedDistance(new Location(world, 0, 1.62, 0),
                    current, List.of(entry), 1000, 137), 1e-9);
        }
    }
    @Test void onlyPairsRecentAttackerAndTargetPositionsFromTheSameMoment() {
        var origin = new EntityTracker.Tracked(2, 0, 0, .6, 1.8, true, worldId, 960);
        var target = new EntityTracker.Tracked(5.3, 0, 0, .6, 1.8, true, worldId, 955);
        var unrelated = new EntityTracker.Tracked(5.3, 0, 0, .6, 1.8, true, worldId, 850);
        var eye = new Location(world, 0, 1.62, 0);
        assertEquals(3.0, CombatReachA.pairedDistance(eye, 1.62,
                List.of(origin), List.of(target), 1000, 137), 1e-9);
        assertEquals(Double.POSITIVE_INFINITY, CombatReachA.pairedDistance(eye, 1.62,
                List.of(origin), List.of(unrelated), 1000, 137));
    }
}
