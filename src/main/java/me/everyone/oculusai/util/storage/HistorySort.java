package me.everyone.oculusai.util.storage;

import java.util.Locale;

public enum HistorySort {

    FRESHNESS,
    SUSPICION;

    public HistorySort next() {
        return this == FRESHNESS ? SUSPICION : FRESHNESS;
    }

    public String langKey() {
        return "history.sort." + name().toLowerCase(Locale.ROOT);
    }
}
