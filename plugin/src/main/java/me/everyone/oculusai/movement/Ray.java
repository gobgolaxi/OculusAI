package me.everyone.oculusai.movement;

/** A line of sight. */
public record Ray(double x, double y, double z, double dx, double dy, double dz) {

    private static final float[] SIN = new float[65536];

    static {
        for (int i = 0; i < SIN.length; i++) {
            SIN[i] = (float) Math.sin(i * Math.PI * 2.0D / 65536.0D);
        }
    }

    /** Looks from a point the way the game turns angles into a direction. */
    public static Ray of(double x, double y, double z, float yaw, float pitch) {
        float a = pitch * (float) (Math.PI / 180.0D);
        float b = -yaw * (float) (Math.PI / 180.0D);
        float flat = cos(a);
        return new Ray(x, y, z, sin(b) * flat, -sin(a), cos(b) * flat);
    }

    private static float sin(float value) {
        return SIN[(int) (long) (value * 10430.378350470453D) & 65535];
    }

    private static float cos(float value) {
        return SIN[(int) (long) (value * 10430.378350470453D + 16384.0D) & 65535];
    }

    public Ray moved(double byX, double byY, double byZ) {
        return new Ray(x + byX, y + byY, z + byZ, dx, dy, dz);
    }

    /** Distance to a box given by its least and greatest corner; 0 from inside, NaN when the ray misses it. */
    public double enter(double[] box, double grow) {
        double from = 0.0D;
        double to = Double.MAX_VALUE;
        double[] start = {x, y, z};
        double[] way = {dx, dy, dz};
        for (int i = 0; i < 3; i++) {
            double low = box[i] - grow - start[i];
            double high = box[i + 3] + grow - start[i];
            if (Math.abs(way[i]) < 1.0E-9D) {
                if (low > 0.0D || high < 0.0D) {
                    return Double.NaN;
                }
                continue;
            }
            double a = low / way[i];
            double b = high / way[i];
            from = Math.max(from, Math.min(a, b));
            to = Math.min(to, Math.max(a, b));
        }
        return from <= to ? from : Double.NaN;
    }

    /** By how much the box has to grow on every side for the ray to touch it, up to {@code most}. */
    public double miss(double[] box, double most) {
        if (Double.isNaN(enter(box, most))) {
            return most;
        }
        double low = 0.0D;
        double high = most;
        for (int i = 0; i < 20; i++) {
            double middle = (low + high) / 2.0D;
            if (Double.isNaN(enter(box, middle))) {
                low = middle;
            } else {
                high = middle;
            }
        }
        return high;
    }
}
