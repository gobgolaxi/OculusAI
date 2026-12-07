package me.everyone.oculusai.detection;

import java.util.List;

final class AimTiming {
    static final long STALE_MS = 400L;
    private static final long LONG_GAP_MS = 350L;
    private static final long BURST_GAP_MS = 200L;
    private static final long BUNCHED_MS = 10L;

    private AimTiming() {}

    static boolean unstable(List<RotationSample> window) {
        for (int i = 1; i < window.size(); i++) {
            long gap = window.get(i).sinceLastMs();
            if (gap >= LONG_GAP_MS) {
                return true;
            }
            if (gap >= BURST_GAP_MS) {
                for (int j = i + 1; j <= i + 2 && j < window.size(); j++) {
                    if (window.get(j).sinceLastMs() <= BUNCHED_MS) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
