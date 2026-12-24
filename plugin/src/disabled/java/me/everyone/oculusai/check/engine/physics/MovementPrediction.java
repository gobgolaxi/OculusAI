package me.everyone.oculusai.check.engine.physics;

public record MovementPrediction(
        boolean exempt,
        String context,
        double maxHorizontalSpeed,
        double actualHorizontalSpeed,
        double horizontalOffset,
        double predictedDeltaY,
        double actualDeltaY,
        double verticalExcess
) {
    public static MovementPrediction exemptPrediction() {
        return new MovementPrediction(true, "exempt", 0.0D, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D);
    }

    public boolean exceededHorizontal(double tolerance) {
        return !exempt && horizontalOffset > tolerance;
    }

    public boolean exceededVertical(double tolerance) {
        return !exempt && verticalExcess > tolerance;
    }
}
