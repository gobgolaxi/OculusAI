package me.everyone.oculusai.network;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class PresenceQueryTest {
    @Test
    void reportsTheEncodedPluginVersion() {
        assertEquals("?players=3&analysing=1&version=2.13.2", ApiClient.presenceQuery(3, 1, "2.13.2"));
        assertEquals("?players=0&analysing=0&version=2.13.2%2Bfix%261", ApiClient.presenceQuery(0, 0, "2.13.2+fix&1"));
        assertEquals("?players=0&analysing=0&version=", ApiClient.presenceQuery(0, 0, null));
    }
}
