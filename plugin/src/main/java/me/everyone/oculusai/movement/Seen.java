package me.everyone.oculusai.movement;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Where one client draws another player. The client glides towards each reported position over three ticks, and it is
 * known only up to one ping when a report reached it, so two histories are kept: the earliest and the latest possible.
 */
public final class Seen {

    private static final int GLIDE_TICKS = 3;

    private record Report(long serial, double x, double y, double z) {
    }

    private static final class History {
        double x;
        double y;
        double z;
        double toX;
        double toY;
        double toZ;
        int left;

        void aim(Report to) {
            double dx = to.x - x;
            double dy = to.y - y;
            double dz = to.z - z;
            toX = to.x;
            toY = to.y;
            toZ = to.z;
            if (dx * dx + dy * dy + dz * dz > 4096.0D) {
                x = toX;
                y = toY;
                z = toZ;
                left = 0;
            } else {
                left = GLIDE_TICKS;
            }
        }

        void tick() {
            if (left > 0) {
                x += (toX - x) / left;
                y += (toY - y) / left;
                z += (toZ - z) / left;
                left--;
            }
        }
    }

    private final Deque<Report> forEarly = new ArrayDeque<>();
    private final Deque<Report> forLate = new ArrayDeque<>();
    private final History early = new History();
    private final History late = new History();
    private double baseX;
    private double baseY;
    private double baseZ;
    private int unsure;

    public Seen(double x, double y, double z) {
        baseX = early.x = late.x = x;
        baseY = early.y = late.y = y;
        baseZ = early.z = late.z = z;
    }

    /** A movement in steps of 1/4096 block, as the game encodes it. */
    public void move(long serial, short dx, short dy, short dz) {
        put(serial, dx == 0 ? baseX : (Math.round(baseX * 4096.0D) + dx) / 4096.0D,
                dy == 0 ? baseY : (Math.round(baseY * 4096.0D) + dy) / 4096.0D,
                dz == 0 ? baseZ : (Math.round(baseZ * 4096.0D) + dz) / 4096.0D);
    }

    public void put(long serial, double x, double y, double z) {
        baseX = x;
        baseY = y;
        baseZ = z;
        Report report = new Report(serial, x, y, z);
        forEarly.addLast(report);
        forLate.addLast(report);
        if (forLate.size() > 400) {
            forEarly.clear();
            forLate.clear();
            unsure(100);
        }
    }

    /** Judge nothing by this player's position for some ticks. */
    public void unsure(int ticks) {
        unsure = Math.max(unsure, ticks);
    }

    public boolean known() {
        return unsure == 0;
    }

    /** Applies the reports that arrived before the client answered ping {@code acked}. */
    public void arrive(long acked) {
        while (!forEarly.isEmpty() && forEarly.peekFirst().serial() <= acked + 1L) {
            early.aim(forEarly.pollFirst());
        }
        while (!forLate.isEmpty() && forLate.peekFirst().serial() <= acked) {
            late.aim(forLate.pollFirst());
        }
    }

    /** One client tick. */
    public void tick() {
        early.tick();
        late.tick();
        unsure = Math.max(0, unsure - 1);
    }

    /** The box holding every position the client may be drawing: least and greatest x, y, z. */
    public double[] region() {
        double[] region = {Math.min(early.x, late.x), Math.min(early.y, late.y), Math.min(early.z, late.z),
                Math.max(early.x, late.x), Math.max(early.y, late.y), Math.max(early.z, late.z)};
        // The client may have followed further than either to a point that the earliest history has already left.
        int left = forLate.size() - forEarly.size() - 1;
        if (left >= 0 && late.left > 0) {
            include(region, late.toX, late.toY, late.toZ);
        }
        for (Report report : forLate) {
            if (left-- <= 0) {
                break;
            }
            include(region, report.x, report.y, report.z);
        }
        return region;
    }

    private static void include(double[] region, double x, double y, double z) {
        region[0] = Math.min(region[0], x);
        region[1] = Math.min(region[1], y);
        region[2] = Math.min(region[2], z);
        region[3] = Math.max(region[3], x);
        region[4] = Math.max(region[4], y);
        region[5] = Math.max(region[5], z);
    }
}
