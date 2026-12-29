package me.everyone.oculusai.movement;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FlagsTest {
    private final UUID player = UUID.randomUUID();
    private final Flags flags = new Flags();

    @Test void eachKindHasItsOwnLevel() {
        flags.add(player, Flags.Kind.TIMER, List.of(), 0L);
        assertEquals(2, flags.add(player, Flags.Kind.TIMER, List.of(), 0L).level());
        assertEquals(1, flags.add(player, Flags.Kind.GROUND, List.of(), 0L).level());
        assertEquals(1, flags.add(UUID.randomUUID(), Flags.Kind.TIMER, List.of(), 0L).level());
    }

    @Test void levelsFadeAndAreForgotten() {
        flags.fade(10);
        for (int i = 0; i < 3; i++) {
            flags.add(player, Flags.Kind.SIMULATION, List.of(), 0L);
        }
        assertEquals(2, flags.level(player, Flags.Kind.SIMULATION, 10_000L));
        flags.sweep(29_000L);
        assertEquals(1, flags.size());
        flags.sweep(30_000L);
        assertEquals(0, flags.size());
    }

    @Test void anActionRunsOnceWhenItsLevelIsReached() {
        var actions = List.of(new Flags.Action(3, "kick %player%"));
        int runs = 0;
        for (int i = 1; i <= 6; i++) {
            var raised = flags.add(player, Flags.Kind.SIMULATION, actions, i * 100L);
            runs += raised.reached().size();
            assertEquals(i >= 3 ? 1 : 0, runs);
        }
    }

    @Test void actionsAreReadFromText() {
        assertEquals("kick Steve Timer 20",
                Flags.Action.parse("20: /kick %player% %check% %vl%").fill("Steve", "Timer", 20));
        assertEquals("say a:b", Flags.Action.parse("5: say a:b").command());
        for (String bad : new String[] {null, "", "kick", "x: kick", "0: kick", "5:", ": kick"}) {
            assertNull(Flags.Action.parse(bad));
        }
        assertTrue(Flags.Action.parse(" 7 : kick").at() == 7);
    }
}
