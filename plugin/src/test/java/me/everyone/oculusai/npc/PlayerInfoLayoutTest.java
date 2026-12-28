package me.everyone.oculusai.npc;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class PlayerInfoLayoutTest {
    @Test void legacyModifierSkipsTheActionSet() { assertEquals(1, PlayerInfoLayout.entriesIndex(2)); }
    @Test void modernModifierSelectsTheOnlyEntryList() { assertEquals(0, PlayerInfoLayout.entriesIndex(1)); }
    @Test void unknownLayoutsFailBeforeWritingTheWrongField() {
        assertThrows(IllegalStateException.class, () -> PlayerInfoLayout.entriesIndex(0));
        assertThrows(IllegalStateException.class, () -> PlayerInfoLayout.entriesIndex(3));
    }
}
