package me.everyone.oculusai.util.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import me.everyone.oculusai.util.player.PlayerData;
import org.junit.jupiter.api.Test;

class ValuesFormatTest {

    private static String plain(String miniMessage) {
        return Msg.strip(miniMessage);
    }

    @Test
    void recentListsTheLastFiveOldestFirstAndAveragesThem() {
        List<PlayerData.Reading> readings = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            readings.add(new PlayerData.Reading(i, i / 10.0D, 0.0D));
        }
        String recent = plain(Values.recent(readings));
        assertEquals(".20 .30 .40 .50 .60", recent);
        assertEquals("0.40", plain(Values.average(readings)));
        assertTrue(plain(Values.recent(List.of())).equals("-"));
    }
}
