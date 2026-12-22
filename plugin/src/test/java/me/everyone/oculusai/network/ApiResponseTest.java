package me.everyone.oculusai.network;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ApiResponseTest {
    @Test
    void retryAfterIsBoundedAndSupportsHttpDates() {
        assertEquals(2000, ApiClient.retryAfterMs("2"));
        assertEquals(1000, ApiClient.retryAfterMs("-1"));
        assertEquals(300000, ApiClient.retryAfterMs(Long.toString(Long.MAX_VALUE)));
        assertEquals(15000, ApiClient.retryAfterMs("invalid"));
        long dateDelay = ApiClient.retryAfterMs(ZonedDateTime.now(java.time.ZoneOffset.UTC)
                .plusSeconds(60).format(DateTimeFormatter.RFC_1123_DATE_TIME));
        assertTrue(dateDelay > 55000 && dateDelay <= 60000);
    }

    @Test
    void malformedPredictionsCannotReachChecks() {
        for (String invalid : new String[]{"{}", "{\"probability\":null}", "{\"probability\":\"NaN\"}",
                "{\"probability\":-0.1}", "{\"probability\":1.1}", "{\"probability\":true}"}) {
            assertFalse(ApiClient.validProbability(JsonParser.parseString(invalid).getAsJsonObject()), invalid);
        }
        JsonObject response = new JsonObject();
        response.addProperty("probability", Double.POSITIVE_INFINITY);
        assertFalse(ApiClient.validProbability(response));
        for (double probability : new double[]{0, .5, 1}) {
            response.addProperty("probability", probability);
            assertTrue(ApiClient.validProbability(response));
        }
    }
}
