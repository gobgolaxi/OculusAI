package me.everyone.oculusai.network;

import java.util.logging.Level;
import java.util.logging.LogRecord;

/** Only locally generated metadata: never response bodies, keys, or exception messages. */
public final class ApiDiagnostic extends LogRecord {
    public ApiDiagnostic(Level level, String message) {
        super(level, message);
    }
}
