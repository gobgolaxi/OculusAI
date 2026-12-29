package me.everyone.oculusai.movement;

import java.util.Arrays;

/** Axis-by-axis box collision, including stepping up. */
final class Collider {

    private static final double EPS = 1.0E-7D;

    private final Terrain terrain;
    private double[][] shapes = new double[64][];
    private int count;

    double rx;
    double ry;
    double rz;

    Collider(Terrain terrain) {
        this.terrain = terrain;
    }

    static double[] box(double x, double y, double z, float width, float height) {
        float half = width / 2.0F;
        return new double[] {x - half, y, z - half, x + half, y + height, z + half};
    }

    private void add(double[] shape) {
        if (count == shapes.length) {
            shapes = Arrays.copyOf(shapes, count * 2);
        }
        shapes[count++] = shape;
    }

    /** Collects collision boxes that touch the region. Fences reach into the block above, hence the extra row. */
    private void collect(double x0, double y0, double z0, double x1, double y1, double z1, Body body) {
        count = 0;
        int fromX = floor(x0 - EPS) - 1;
        int toX = floor(x1 + EPS) + 1;
        int fromY = floor(y0 - EPS) - 1;
        int toY = floor(y1 + EPS) + 1;
        int fromZ = floor(z0 - EPS) - 1;
        int toZ = floor(z1 + EPS) + 1;
        for (int bx = fromX; bx <= toX; bx++) {
            for (int bz = fromZ; bz <= toZ; bz++) {
                for (int by = fromY; by <= toY; by++) {
                    for (double[] b : boxesAt(bx, by, bz, body)) {
                        if (b[0] + bx < x1 && b[3] + bx > x0 && b[1] + by < y1 && b[4] + by > y0
                                && b[2] + bz < z1 && b[5] + bz > z0) {
                            add(new double[] {b[0] + bx, b[1] + by, b[2] + bz, b[3] + bx, b[4] + by, b[5] + bz});
                        }
                    }
                }
            }
        }
    }

    record Body(double feet, boolean descending, double fallDistance, boolean snowBoots) {
    }

    private static final double[][] SCAFFOLD = {
            {0, 0.875, 0, 1, 1, 1},
            {0, 0, 0, 0.125, 1, 0.125}, {0.875, 0, 0, 1, 1, 0.125},
            {0, 0, 0.875, 0.125, 1, 1}, {0.875, 0, 0.875, 1, 1, 1}};
    private static final double[][] SCAFFOLD_BOTTOM = {{0, 0, 0, 1, 0.125, 1}};
    private static final double[][] SNOW_LANDING = {{0, 0, 0, 1, 0.9F, 1}};

    private double[][] boxesAt(int x, int y, int z, Body body) {
        Cell cell = terrain.cell(x, y, z);
        switch (cell.kind) {
            case SCAFFOLDING:
                if (body.feet > y + 1.0D - 1.0E-5F && !body.descending) {
                    return SCAFFOLD;
                }
                // The Bukkit adapter stores a non-empty box list only for hanging bottom scaffolding.
                return cell.boxes.length > 0 && body.feet > y - 1.0E-5F ? SCAFFOLD_BOTTOM : Cell.NO_BOXES;
            case POWDER_SNOW:
                if (body.fallDistance > 2.5D) {
                    return SNOW_LANDING;
                }
                return body.snowBoots && body.feet > y + 1.0D - 1.0E-5F && !body.descending
                        ? Cell.FULL_BOX : Cell.NO_BOXES;
            default:
                return cell.boxes;
        }
    }

    boolean free(double[] b, Body body) {
        collect(b[0], b[1], b[2], b[3], b[4], b[5], body);
        for (int i = 0; i < count; i++) {
            double[] s = shapes[i];
            // Same tolerance the game uses when it joins two shapes.
            if (Math.min(b[3], s[3]) - Math.max(b[0], s[0]) > EPS && Math.min(b[4], s[4]) - Math.max(b[1], s[1]) > EPS
                    && Math.min(b[5], s[5]) - Math.max(b[2], s[2]) > EPS) {
                return false;
            }
        }
        return true;
    }

    /** Block that carries the player, nearest to their position, or null. */
    int[] support(double[] b, double px, double py, double pz, Body body) {
        int[] best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int x = floor(b[0]) - 1; x <= floor(b[3]) + 1; x++) {
            for (int y = floor(b[1]) - 1; y <= floor(b[4]) + 1; y++) {
                for (int z = floor(b[2]) - 1; z <= floor(b[5]) + 1; z++) {
                    boolean touches = false;
                    for (double[] s : boxesAt(x, y, z, body)) {
                        if (Math.min(b[3], s[3] + x) - Math.max(b[0], s[0] + x) > EPS
                                && Math.min(b[4], s[4] + y) - Math.max(b[1], s[1] + y) > EPS
                                && Math.min(b[5], s[5] + z) - Math.max(b[2], s[2] + z) > EPS) {
                            touches = true;
                            break;
                        }
                    }
                    if (!touches) {
                        continue;
                    }
                    double dx = x + 0.5D - px;
                    double dy = y + 0.5D - py;
                    double dz = z + 0.5D - pz;
                    double distance = dx * dx + dy * dy + dz * dz;
                    if (distance < bestDistance || distance == bestDistance && later(best, x, y, z)) {
                        best = new int[] {x, y, z};
                        bestDistance = distance;
                    }
                }
            }
        }
        return best;
    }

    private static boolean later(int[] current, int x, int y, int z) {
        if (current == null) {
            return true;
        }
        if (y != current[1]) {
            return y > current[1];
        }
        return z != current[2] ? z > current[2] : x > current[0];
    }

    /** Leaves the permitted movement in rx, ry, rz. */
    void collide(double[] box, double dx, double dy, double dz, float step, boolean onGround, Body body) {
        if (dx == 0.0D && dy == 0.0D && dz == 0.0D) {
            rx = ry = rz = 0.0D;
            return;
        }
        collect(Math.min(box[0], box[0] + dx), Math.min(box[1], box[1] + dy), Math.min(box[2], box[2] + dz),
                Math.max(box[3], box[3] + dx), Math.max(box[4], box[4] + dy), Math.max(box[5], box[5] + dz), body);
        sweep(box, dx, dy, dz);
        boolean landed = dy != ry && dy < 0.0D;
        if (step <= 0.0F || !landed && !onGround || dx == rx && dz == rz) {
            return;
        }
        double firstX = rx;
        double firstY = ry;
        double firstZ = rz;
        double[] base = box.clone();
        if (landed) {
            base[1] += firstY;
            base[4] += firstY;
        }
        collect(Math.min(base[0], base[0] + dx), landed ? base[1] : base[1] - 1.0E-5F, Math.min(base[2], base[2] + dz),
                Math.max(base[3], base[3] + dx), base[4] + step, Math.max(base[5], base[5] + dz), body);
        float skip = (float) firstY;
        float[] heights = new float[count * 2];
        int found = 0;
        for (int i = 0; i < count; i++) {
            for (int edge = 1; edge <= 4; edge += 3) {
                float h = (float) (shapes[i][edge] - base[1]);
                if (h >= 0.0F && h != skip && h <= step) {
                    heights[found++] = h;
                }
            }
        }
        Arrays.sort(heights, 0, found);
        double flat = firstX * firstX + firstZ * firstZ;
        for (int i = 0; i < found; i++) {
            if (i > 0 && heights[i] == heights[i - 1]) {
                continue;
            }
            sweep(base, dx, heights[i], dz);
            if (rx * rx + rz * rz > flat) {
                ry -= box[1] - base[1];
                return;
            }
        }
        rx = firstX;
        ry = firstY;
        rz = firstZ;
    }

    private void sweep(double[] box, double dx, double dy, double dz) {
        double[] b = box.clone();
        ry = dy == 0.0D ? 0.0D : axis(b, 1, dy);
        b[1] += ry;
        b[4] += ry;
        if (Math.abs(dx) < Math.abs(dz)) {
            rz = dz == 0.0D ? 0.0D : axis(b, 2, dz);
            b[2] += rz;
            b[5] += rz;
            rx = dx == 0.0D ? 0.0D : axis(b, 0, dx);
        } else {
            rx = dx == 0.0D ? 0.0D : axis(b, 0, dx);
            b[0] += rx;
            b[3] += rx;
            rz = dz == 0.0D ? 0.0D : axis(b, 2, dz);
        }
    }

    private double axis(double[] b, int axis, double d) {
        int u = (axis + 1) % 3;
        int v = (axis + 2) % 3;
        for (int i = 0; i < count; i++) {
            if (Math.abs(d) < EPS) {
                return 0.0D;
            }
            double[] s = shapes[i];
            if (b[u + 3] - EPS <= s[u] || b[u] + EPS >= s[u + 3] || b[v + 3] - EPS <= s[v] || b[v] + EPS >= s[v + 3]) {
                continue;
            }
            if (d > 0.0D) {
                double gap = s[axis] - b[axis + 3];
                if (gap >= -EPS) {
                    d = Math.min(d, gap);
                }
            } else {
                double gap = s[axis + 3] - b[axis];
                if (gap <= EPS) {
                    d = Math.max(d, gap);
                }
            }
        }
        return d;
    }

    static int floor(double value) {
        int i = (int) value;
        return value < i ? i - 1 : i;
    }
}
