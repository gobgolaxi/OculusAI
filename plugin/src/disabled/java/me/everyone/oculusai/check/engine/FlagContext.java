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
        boolean experimental,
        boolean instantKick
) {
    public FlagContext(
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
        this(checkId, category, displayName, vl, maxVl, buffer, detail, cancel, setbackMode, predictedDy, experimental, false);
    }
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
