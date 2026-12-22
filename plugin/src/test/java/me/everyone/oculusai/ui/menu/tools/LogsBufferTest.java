package me.everyone.oculusai.ui.menu.tools;

import java.util.logging.Level;
import java.util.logging.LogRecord;
import me.everyone.oculusai.network.ApiDiagnostic;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LogsBufferTest {
    @Test
    void diagnosticsIncludeTimeoutAndRecoveryWithoutExposingRawMessages() {
        var buffer = new LogsMenu.Buffer();
        buffer.publish(new ApiDiagnostic(Level.WARNING, "API /predict; TIMEOUT; timeout=5000ms"));
        buffer.publish(new ApiDiagnostic(Level.INFO, "API recovered; analysis resumed"));
        var raw = new LogRecord(Level.WARNING, "key=secret-token");
        raw.setThrown(new IllegalStateException("https://host/private?token=secret-token"));
        buffer.publish(raw);
        var entries = buffer.snapshot();
        assertEquals(3, entries.size());
        assertTrue(entries.toString().contains("TIMEOUT"));
        assertTrue(entries.toString().contains("recovered"));
        assertFalse(entries.toString().contains("secret-token"));
    }

    @Test
    void ordinaryWarningsAreRecordedAndHistoryIsBounded() {
        var buffer = new LogsMenu.Buffer();
        for (int i = 0; i < 100; i++) buffer.publish(new LogRecord(Level.WARNING, "warning"));
        assertEquals(84, buffer.snapshot().size());
    }
}
