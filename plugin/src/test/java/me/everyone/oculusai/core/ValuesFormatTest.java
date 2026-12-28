package me.everyone.oculusai.core;

import me.everyone.oculusai.core.text.Msg;
import me.everyone.oculusai.core.text.Values;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import me.everyone.oculusai.player.PlayerData;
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

    @Test
    void hologramLabelsEachDisplayedResultWithItsOwnModel() {
        List<PlayerData.Reading> readings = List.of(
                new PlayerData.Reading(1, .95, 0, "old-fusion"),
                new PlayerData.Reading(2, .05, 0, "new-fusion"),
                new PlayerData.Reading(3, .10, 0, "new-fast"),
                new PlayerData.Reading(4, .15, 0, "new-fusion"),
                new PlayerData.Reading(5, .20, 0, "new-fast"),
                new PlayerData.Reading(6, .25, 0));
        String accent = "#a855f7";
        assertEquals("<#a855f7>15%", Values.hologramAverage(readings, accent));
        String recent = Values.hologramRecent(readings, accent);
        assertEquals("Fu5% F10% Fu15% F20% Aim25%", plain(recent));
        assertTrue(recent.startsWith("<#a855f7>Fu"));
        assertEquals("--", plain(Values.hologramAverage(List.of(), accent)));
    }
}
