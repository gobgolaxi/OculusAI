package me.everyone.oculusai.movement;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LaggedTest {
    @Test void theOldValueStaysUntilTheClientHasSeenTheNewOne() {
        Lagged<String> value = new Lagged<>();
        assertTrue(value.set("old", 1));
        assertFalse(value.set("old", 2));
        assertTrue(value.set("new", 5));
        for (int i = 0; i < 50; i++) {
            value.tick(4);
        }
        assertEquals(List.of("new", "old"), value.values());
        for (int i = 0; i < 7; i++) {
            value.tick(5);
        }
        assertTrue(value.settled());
        assertTrue(value.possible("new"));
        assertFalse(value.possible("old"));
    }
}
