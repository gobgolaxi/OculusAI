package me.everyone.oculusai.util.storage;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ModNotesStoreTest {

    @Test
    void savesAndLoadsWithNonFiniteNumbersAndUnicode(@TempDir Path dir) {
        Path file = dir.resolve("mod-notes.json");
        ModNotesStore store = new ModNotesStore(null, file);
        store.enable();
        store.add("lo4nolim", "00000000-0000-0000-0000-000000000001", "admin",
                "подозрение на killaura", Double.NaN, Double.POSITIVE_INFINITY, "SUSPECT");

        ModNotesStore reloaded = new ModNotesStore(null, file);
        reloaded.enable();
        List<ModNotesStore.NoteEntry> list = reloaded.forTarget("lo4nolim", 10);
        assertEquals(1, list.size());
        assertEquals("lo4nolim", list.get(0).target());
        assertEquals("подозрение на killaura", list.get(0).text());
        assertEquals(0.0D, list.get(0).score());
        assertEquals(0.0D, list.get(0).buffer());
        assertEquals("SUSPECT", list.get(0).sentinel());
    }
}
