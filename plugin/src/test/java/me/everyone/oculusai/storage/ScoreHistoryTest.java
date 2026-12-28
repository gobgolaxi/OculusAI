package me.everyone.oculusai.storage;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ScoreHistoryTest {
    @Test void reloadKeepsSeparateBoundedScoresAndAcceptsOldFiles() {
        JsonObject file = new JsonObject();
        file.add("readings", new com.google.gson.JsonArray());
        ScoreHistory scores = new ScoreHistory();
        scores.read(file, "hits");
        assertTrue(scores.snapshot().isEmpty());
        for (int i = 0; i <= 240; i++) scores.add(i / 240.0);
        scores.add(Double.NaN);
        var hits = scores.snapshot();
        assertEquals(240, hits.size());
        assertEquals(1.0 / 240, hits.get(0));
        file.add("hits", ScoreHistory.encode(hits));
        scores.read(file, "crystal");
        assertTrue(scores.snapshot().isEmpty());
        scores.add(0.78);
        file.add("crystal", ScoreHistory.encode(scores.snapshot()));
        var saved = JsonParser.parseString(file.toString()).getAsJsonObject();
        ScoreHistory restored = new ScoreHistory();
        restored.read(saved, "hits");
        assertEquals(hits, restored.snapshot());
        restored.read(saved, "crystal");
        assertEquals(java.util.List.of(0.78), restored.snapshot());
    }
}
