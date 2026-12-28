package me.everyone.oculusai.detection.aim;

import me.everyone.oculusai.player.combat.EntityTracker;

public final class AimGeometry {

    public static final double SEARCH_BLOCKS = 12.0D;

    public record TickAim(
            double centreAngle,
            double edgeAngle,
            double distance,
            int targetId,
            int targetsNear,
            double speed,
            double signedYawError,
            double signedPitchError,
            double targetBearing) {

        public TickAim(double centreAngle, double edgeAngle, double distance,
                       int targetId, int targetsNear, double speed) {
            this(centreAngle, edgeAngle, distance, targetId, targetsNear, speed,
                    Double.NaN, Double.NaN, Double.NaN);
        }

        public static final TickAim NONE =
                new TickAim(Double.NaN, Double.NaN, Double.NaN, -1, 0, 0.0D,
                        Double.NaN, Double.NaN, Double.NaN);
    }

    private AimGeometry() {
    }

    public static double angleTo(EntityTracker.Tracked self, EntityTracker.Tracked target,
                                 double yawDegrees, double pitchDegrees) {
        if (self == null || target == null) {
            return Double.NaN;
        }
        double eyeY = self.y() + self.height() * EYE_RATIO;
        double toX = target.x() - self.x();
        double toY = target.centreY() - eyeY;
        double toZ = target.z() - self.z();
        double length = Math.sqrt(toX * toX + toY * toY + toZ * toZ);
        if (length < 0.1D) {
            return Double.NaN;
        }

        double yaw = Math.toRadians(yawDegrees);
        double pitch = Math.toRadians(pitchDegrees);
        double cosPitch = Math.cos(pitch);
        double lookX = -cosPitch * Math.sin(yaw);
        double lookY = -Math.sin(pitch);
        double lookZ = cosPitch * Math.cos(yaw);

        double dot = (toX * lookX + toY * lookY + toZ * lookZ) / length;
        return Math.toDegrees(Math.acos(Math.max(-1.0D, Math.min(1.0D, dot))));
    }

    public static TickAim of(EntityTracker tracker, int selfId,
                             double yawDegrees, double pitchDegrees) {
        if (tracker == null) {
            return TickAim.NONE;
        }
        EntityTracker.Tracked self = tracker.get(selfId);
        if (self == null) {
            return TickAim.NONE;
        }
        double speed = speedOf(tracker, selfId);
        EntityTracker.Near near = tracker.nearestPlayerLike(self, selfId, SEARCH_BLOCKS);
        if (near == null) {
            return new TickAim(Double.NaN, Double.NaN, Double.NaN, -1, 0, speed);
        }

        double centre = angleTo(self, near.entry(), yawDegrees, pitchDegrees);
        double eyeY = self.y() + self.height() * EYE_RATIO;
        double toX = near.entry().x() - self.x();
        double toY = near.entry().centreY() - eyeY;
        double toZ = near.entry().z() - self.z();
        double horiz = Math.hypot(toX, toZ);
        double targetBearing = (horiz < 1.0E-4D)
                ? Double.NaN
                : Math.toDegrees(Math.atan2(-toX, toZ));
        double signedYawError = Double.isNaN(targetBearing)
                ? Double.NaN
                : wrapDegrees(targetBearing - yawDegrees);
        double targetPitch = (horiz < 1.0E-4D && Math.abs(toY) < 1.0E-4D)
                ? Double.NaN
                : Math.toDegrees(-Math.atan2(toY, horiz));
        double signedPitchError = Double.isNaN(targetPitch)
                ? Double.NaN
                : (targetPitch - pitchDegrees);
        return new TickAim(centre,
                edgeAngle(centre, near.entry(), near.distance()),
                near.distance(),
                near.entityId(),
                tracker.countPlayerLike(self, selfId, SEARCH_BLOCKS),
                speed,
                signedYawError,
                signedPitchError,
                targetBearing);
    }

    public static double wrapDegrees(double degrees) {
        double wrapped = degrees % 360.0D;
        if (wrapped >= 180.0D) {
            wrapped -= 360.0D;
        }
        if (wrapped < -180.0D) {
            wrapped += 360.0D;
        }
        return wrapped;
    }

    private static double speedOf(EntityTracker tracker, int selfId) {
        java.util.List<EntityTracker.Tracked> recent = tracker.recent(selfId);
        if (recent.size() < 2) {
            return 0.0D;
        }
        EntityTracker.Tracked now = recent.get(recent.size() - 1);
        EntityTracker.Tracked before = recent.get(recent.size() - 2);
        long elapsed = now.at() - before.at();
        if (elapsed <= 0L) {
            return 0.0D;
        }
        double dx = now.x() - before.x();
        double dz = now.z() - before.z();
        return Math.sqrt(dx * dx + dz * dz) * 50.0D / elapsed;
    }

    private static double edgeAngle(double centreAngle, EntityTracker.Tracked target,
                                    double distance) {
        if (Double.isNaN(centreAngle) || distance < 0.1D) {
            return Double.NaN;
        }
        double radius = Math.toDegrees(Math.atan2(target.width() / 2.0D, distance));
        return Math.max(0.0D, centreAngle - radius);
    }

    private static final double EYE_RATIO = 1.62D / 1.8D;
}
