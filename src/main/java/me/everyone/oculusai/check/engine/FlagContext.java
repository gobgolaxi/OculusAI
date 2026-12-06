package me.everyone.oculusai.check.engine;

public record FlagContext(
        String checkId,
        CheckCategory category,
        String displayName,
        int vl,
        int maxVl,
        double buffer,
        String detail,
        boolean cancel,
        SetbackMode setbackMode,
        double predictedDy,
        boolean experimental
) {
    public enum SetbackMode {
        NONE,
        HORIZONTAL,
        AIR_GRAVITY
    }

    public boolean setback() {
        return setbackMode != SetbackMode.NONE;
    }

    public boolean reachedMaxVl() {
        return maxVl > 0 && vl >= maxVl;
    }
}
