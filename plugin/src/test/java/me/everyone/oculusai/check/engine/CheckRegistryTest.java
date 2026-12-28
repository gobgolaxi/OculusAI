package me.everyone.oculusai.check.engine;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CheckRegistryTest {
    @Test
    void dispatchGroupsPreserveRegistrationOrderAndInstances() {
        var registry = new CheckRegistry(null, null);
        assertEquals(22, registry.all.size());
        assertEquals(registry.all, List.of(registry.allChecksArr));
        assertEquals(registry.all.stream().filter(c -> c.category() == CheckCategory.PACKET_ORDER).toList(),
                List.of(registry.orderChecksArr));
        assertEquals(registry.all.stream().filter(c -> c.category() != CheckCategory.PACKET_ORDER).toList(),
                List.of(registry.nonOrderChecksArr));
        assertEquals(registry.all.stream().filter(c -> c.category() == CheckCategory.BAD_PACKETS).toList(),
                List.of(registry.badPacketChecksArr));
        assertTrue(registry.all.contains(registry.combatReachA));
        assertTrue(CheckRegistry.EMPTY.all.isEmpty());
    }
}
