package me.everyone.oculusai.movement;

import java.util.ArrayList;
import java.util.List;
import me.everyone.oculusai.movement.Collider.Body;

/**
 * Plays one client movement tick: given what the client carried over and what was pressed,
 * produces the only position an unmodified client could report next.
 */
public final class Simulator {

    private static final float DEGREES = (float) (Math.PI / 180.0D);

    private final Terrain terrain;
    private final Physics physics;
    private final Traits traits;
    private final Collider collider;
    private final float width;

    private Motion m;
    private boolean sprinting;
    private boolean shift;
    private boolean gliding;
    private boolean collidedX;
    private boolean collidedZ;
    private boolean grazed;
    private double waterHeight;
    private double lavaHeight;
    private boolean inWater;
    private boolean inLava;
    private double wantX;
    private double wantZ;
    private double flowX;
    private double flowY;
    private double flowZ;

    public Simulator(Terrain terrain, Physics physics, Traits traits) {
        this.terrain = terrain;
        this.physics = physics;
        this.traits = traits;
        this.collider = new Collider(terrain);
        this.width = Motion.WIDTH * (float) traits.scale();
    }

    /** The passed motion is left untouched. */
    public Motion tick(Motion before, Controls c) {
        m = before.copy();
        shift = c.shift();
        gliding = c.gliding();
        boolean wasInSnow = m.inPowderSnow;
        m.inPowderSnow = false;

        boolean eyesBefore = m.eyesInWater;
        scanFluid(Cell.WATER);
        inWater = waterHeight > 0.0D || inWater;
        if (inWater) {
            m.fallDistance = 0.0D;
        }
        scanFluid(Cell.LAVA);
        m.eyesInWater = eyesInWater();
        // Swimming is decided before this tick's sprint key is read.
        boolean swamBefore = m.swimming;
        m.swimming = m.sprintBefore && inWater
                && (swamBefore || eyesBefore && blockAt(m.x, m.y, m.z).fluid == Cell.WATER);
        if (inLava) {
            m.fallDistance *= 0.5D;
        }

        boolean crouching = !m.swimming && fits(Motion.CROUCHING) && (m.shiftBefore || !fits(Motion.STANDING));
        boolean crawling = m.crawling && !inWater;
        boolean slow = crouching || crawling;
        pushOutOfBlocks();
        sprinting = c.sprint();

        if (inWater && shift) {
            m.vy -= 0.04F;
        }
        if (m.jumpDelay > 0) {
            m.jumpDelay--;
        }
        if (physics.modern) {
            if (m.vx * m.vx + m.vz * m.vz < 9.0E-6D) {
                m.vx = 0.0D;
                m.vz = 0.0D;
            }
        } else {
            if (Math.abs(m.vx) < 0.003D) {
                m.vx = 0.0D;
            }
            if (Math.abs(m.vz) < 0.003D) {
                m.vz = 0.0D;
            }
        }
        if (Math.abs(m.vy) < 0.003D) {
            m.vy = 0.0D;
        }

        float[] input = input(c, slow);
        if (physics.modern && gliding && m.vy > -0.5D) {
            m.fallDistance = Math.min(m.fallDistance, 1.0D);
        }
        jump(c);
        travel(c, input[0], input[1], wasInSnow);
        blockEffects(before);
        m.height = nextHeight(c.gliding());
        m.shiftBefore = shift;
        m.sprintBefore = sprinting;
        return m;
    }

    public boolean touchedWater() {
        return inWater;
    }

    /** The fall ended within rounding of a surface, so whether it counts as landing is up to the client. */
    boolean grazed() {
        return grazed;
    }

    /** Whether a surface is within rounding below the feet. */
    boolean resting(Motion motion) {
        double[] box = box(motion.height);
        collider.collide(box, 0.0D, -1.0E-5D, 0.0D, 0.0F, false, body());
        return collider.ry > -2.0E-6D;
    }

    public boolean touchedLava() {
        return inLava;
    }

    // ── Input ────────────────────────────────────────────────────────────────

    private float[] input(Controls c, boolean slow) {
        float side = c.strafe();
        float ahead = c.forward();
        if (side == 0.0F && ahead == 0.0F) {
            return new float[] {0.0F, 0.0F};
        }
        float sneak = (float) traits.sneakSpeed();
        if (!physics.modern) {
            if (slow) {
                side *= sneak;
                ahead *= sneak;
            }
            side *= c.itemSlowdown();
            ahead *= c.itemSlowdown();
            return new float[] {side * 0.98F, ahead * 0.98F};
        }
        float length = (float) Math.sqrt(side * side + ahead * ahead);
        side = side / length * 0.98F;
        ahead = ahead / length * 0.98F;
        if (c.itemSlowdown() != 1.0F) {
            side *= c.itemSlowdown();
            ahead *= c.itemSlowdown();
        }
        if (slow) {
            side *= sneak;
            ahead *= sneak;
        }
        length = (float) Math.sqrt(side * side + ahead * ahead);
        if (length <= 0.0F) {
            return new float[] {side, ahead};
        }
        float nx = side * (1.0F / length);
        float nz = ahead * (1.0F / length);
        float ax = Math.abs(nx);
        float az = Math.abs(nz);
        float ratio = az > ax ? ax / az : az / ax;
        float reach = Math.min(length * (float) Math.sqrt(1.0F + ratio * ratio), 1.0F);
        return new float[] {nx * reach, nz * reach};
    }

    private void accelerate(float speed, float side, float ahead, float yaw) {
        double x = side;
        double z = ahead;
        double square = x * x + z * z;
        if (square < 1.0E-7D) {
            return;
        }
        if (square > 1.0D) {
            double length = Math.sqrt(square);
            x /= length;
            z /= length;
        }
        x *= speed;
        z *= speed;
        float sin = physics.sin(yaw * DEGREES);
        float cos = physics.cos(yaw * DEGREES);
        m.vx += x * cos - z * sin;
        m.vz += z * cos + x * sin;
    }

    // ── Jumping ──────────────────────────────────────────────────────────────

    private void jump(Controls c) {
        if (!c.jump()) {
            m.jumpDelay = 0;
            return;
        }
        double depth = inLava ? lavaHeight : waterHeight;
        double threshold = eyeHeight() < 0.4F ? 0.0D : 0.4D;
        boolean submerged = inWater && depth > 0.0D;
        if (submerged && (!m.onGround || depth > threshold)) {
            m.vy += 0.04F;
        } else if (inLava && (!m.onGround || depth > threshold)) {
            m.vy += 0.04F;
        } else if ((m.onGround || submerged && depth <= threshold) && m.jumpDelay == 0) {
            leap(c.yaw());
            m.jumpDelay = 10;
        }
    }

    private void leap(float yaw) {
        float here = blockAt(m.x, m.y, m.z).jumpFactor;
        float factor = here == 1.0F ? below(0.500001F).jumpFactor : here;
        float boost = traits.jumpBoost() > 0 ? 0.1F * traits.jumpBoost() : 0.0F;
        float power = (float) traits.jumpStrength() * factor + boost;
        if (power <= 1.0E-5F) {
            return;
        }
        m.vy = Math.max(power, m.vy);
        if (sprinting) {
            float angle = yaw * DEGREES;
            m.vx += -physics.sin(angle) * 0.2D;
            m.vz += physics.cos(angle) * 0.2D;
        }
    }

    // ── Travelling ───────────────────────────────────────────────────────────

    private double gravity() {
        return m.vy <= 0.0D && traits.slowFalling() ? Math.min(traits.gravity(), 0.01D) : traits.gravity();
    }

    private void travel(Controls c, float side, float ahead, boolean wasInSnow) {
        if (traits.slowFalling() || traits.levitation() > 0) {
            m.fallDistance = 0.0D;
        }
        if (m.swimming) {
            double look = -physics.sin(c.pitch() * DEGREES);
            double pull = look < -0.2D ? 0.085D : 0.06D;
            if (look <= 0.0D || c.jump() || blockAt(m.x, m.y + 1.0D - 0.1D, m.z).fluid != Cell.NO_FLUID) {
                m.vy += (look - m.vy) * pull;
            }
        }
        if (inWater || inLava) {
            travelFluid(c, side, ahead);
        } else if (c.gliding() && !(physics.modern && climbing())) {
            glide(c);
            move(true);
        } else {
            travelAir(c, side, ahead, wasInSnow);
        }
    }

    private void travelAir(Controls c, float side, float ahead, boolean wasInSnow) {
        float friction = m.onGround ? below(0.500001F).friction : 1.0F;
        float speed = m.onGround
                ? traits.walkSpeed(sprinting) * (0.21600002F / (friction * friction * friction))
                : sprinting ? 0.025999999F : 0.02F;
        accelerate(speed, side, ahead, c.yaw());
        if (climbing()) {
            m.fallDistance = 0.0D;
            m.vx = clamp(m.vx, -0.15F, 0.15F);
            m.vz = clamp(m.vz, -0.15F, 0.15F);
            m.vy = Math.max(m.vy, -0.15F);
            if (m.vy < 0.0D && shift && blockAt(m.x, m.y, m.z).kind != Cell.Kind.SCAFFOLDING) {
                m.vy = 0.0D;
            }
        }
        move(false);
        double gravity = gravity();
        boolean snow = physics.modern ? wasInSnow : blockAt(m.x, m.y, m.z).kind == Cell.Kind.POWDER_SNOW;
        if ((m.horizontalCollision || c.jump()) && (climbing() || snow && traits.snowBoots())) {
            m.vy = 0.2D;
        }
        double vertical = m.vy;
        if (traits.levitation() > 0) {
            vertical += (0.05D * traits.levitation() - m.vy) * 0.2D;
        } else {
            vertical -= gravity;
        }
        float drag = friction * 0.91F;
        m.vx *= drag;
        m.vz *= drag;
        m.vy = vertical * 0.98F;
    }

    private void travelFluid(Controls c, float side, float ahead) {
        boolean falling = m.vy <= 0.0D;
        double startY = m.y;
        double gravity = gravity();
        if (inWater) {
            float drag = sprinting ? 0.9F : 0.8F;
            float speed = 0.02F;
            float efficiency = (float) traits.waterEfficiency();
            if (!m.onGround) {
                efficiency *= 0.5F;
            }
            if (efficiency > 0.0F) {
                drag += (0.54600006F - drag) * efficiency;
                speed += (traits.walkSpeed(sprinting) - speed) * efficiency;
            }
            if (traits.dolphinsGrace()) {
                drag = 0.96F;
            }
            accelerate(speed, side, ahead, c.yaw());
            move(c.gliding());
            if (m.horizontalCollision && climbing()) {
                m.vy = 0.2D;
            }
            m.vx *= drag;
            m.vy *= 0.8F;
            m.vz *= drag;
            sink(gravity, falling);
        } else {
            accelerate(0.02F, side, ahead, c.yaw());
            move(c.gliding());
            m.vx *= 0.5D;
            m.vz *= 0.5D;
            if (lavaHeight <= (eyeHeight() < 0.4F ? 0.0D : 0.4D)) {
                m.vy *= 0.8F;
                sink(gravity, falling);
            } else {
                m.vy *= 0.5D;
            }
            if (gravity != 0.0D) {
                m.vy -= gravity / 4.0D;
            }
        }
        if (m.horizontalCollision) {
            double[] box = box(m.height);
            double up = m.vy + 0.6F - m.y + startY;
            double[] moved = {box[0] + m.vx, box[1] + up, box[2] + m.vz, box[3] + m.vx, box[4] + up, box[5] + m.vz};
            if (collider.free(moved, body()) && dry(moved)) {
                m.vy = 0.3F;
            }
        }
    }

    private void sink(double gravity, boolean falling) {
        if (gravity == 0.0D || sprinting) {
            return;
        }
        if (falling && Math.abs(m.vy - 0.005D) >= 0.003D && Math.abs(m.vy - gravity / 16.0D) < 0.003D) {
            m.vy = -0.003D;
        } else {
            m.vy -= gravity / 16.0D;
        }
    }

    private void glide(Controls c) {
        float pitch = c.pitch() * DEGREES;
        float turn = -c.yaw() * DEGREES;
        float flat = physics.cos(pitch);
        double lookX = physics.sin(turn) * flat;
        double lookZ = physics.cos(turn) * flat;
        double across = Math.sqrt(lookX * lookX + lookZ * lookZ);
        double speed = Math.sqrt(m.vx * m.vx + m.vz * m.vz);
        double lift = Math.cos(pitch);
        lift *= lift;
        m.vy += gravity() * (-1.0D + lift * 0.75D);
        if (m.vy < 0.0D && across > 0.0D) {
            double d = m.vy * -0.1D * lift;
            m.vx += lookX * d / across;
            m.vy += d;
            m.vz += lookZ * d / across;
        }
        if (pitch < 0.0F && across > 0.0D) {
            double d = speed * -physics.sin(pitch) * 0.04D;
            m.vx += -lookX * d / across;
            m.vy += d * 3.2D;
            m.vz += -lookZ * d / across;
        }
        if (across > 0.0D) {
            m.vx += (lookX / across * speed - m.vx) * 0.1D;
            m.vz += (lookZ / across * speed - m.vz) * 0.1D;
        }
        m.vx *= 0.99F;
        m.vy *= 0.98F;
        m.vz *= 0.99F;
    }

    /** What an attached firework does to a gliding player after their own tick. */
    public static void boost(Motion motion, Physics physics, float yaw, float pitch) {
        float turn = -yaw * DEGREES;
        float down = pitch * DEGREES;
        float flat = physics.cos(down);
        double lookX = physics.sin(turn) * flat;
        double lookY = -physics.sin(down);
        double lookZ = physics.cos(turn) * flat;
        motion.vx += lookX * 0.1D + (lookX * 1.5D - motion.vx) * 0.5D;
        motion.vy += lookY * 0.1D + (lookY * 1.5D - motion.vy) * 0.5D;
        motion.vz += lookZ * 0.1D + (lookZ * 1.5D - motion.vz) * 0.5D;
    }

    // ── Moving through blocks ────────────────────────────────────────────────

    private void move(boolean gliding) {
        double dx = m.vx;
        double dy = m.vy;
        double dz = m.vz;
        if (m.stuck()) {
            dx *= m.stuckX;
            dy *= m.stuckY;
            dz *= m.stuckZ;
            m.clearStuck();
            m.vx = 0.0D;
            m.vy = 0.0D;
            m.vz = 0.0D;
        }
        float step = (float) traits.stepHeight();
        if (dy <= 0.0D && shift && aboveGround(step)) {
            double[] kept = keepOnEdge(dx, dz, step);
            dx = kept[0];
            dz = kept[1];
        }
        wantX = dx;
        wantZ = dz;
        double[] box = box(m.height);
        collider.collide(box, dx, dy, dz, step, m.onGround, body());
        double rx = collider.rx;
        double ry = collider.ry;
        double rz = collider.rz;
        double moved = rx * rx + ry * ry + rz * rz;
        if (moved > 1.0E-7D || dx * dx + dy * dy + dz * dz - moved < 1.0E-7D) {
            m.x += rx;
            m.y += ry;
            m.z += rz;
        }
        collidedX = Math.abs(rx - dx) >= 1.0E-5F;
        collidedZ = Math.abs(rz - dz) >= 1.0E-5F;
        m.horizontalCollision = collidedX || collidedZ;
        boolean collidedY = dy != ry;
        m.onGround = collidedY && dy < 0.0D;
        grazed = dy < 0.0D && Math.abs(dy - ry) < 1.0E-6D;
        findSupport(rx, rz);

        // Before 1.21.5 the client leaves its own fall distance at zero.
        if (physics.modern && !inWater) {
            // Falling into water is noticed, current included, before the tick is over.
            scanFluid(Cell.WATER);
            if (inWater) {
                m.fallDistance = 0.0D;
            }
            if (physics.reworked) {
                scanFluid(Cell.LAVA);
                m.eyesInWater = eyesInWater();
            }
        }
        if (physics.modern && !inWater && ry < 0.0D) {
            m.fallDistance -= (float) ry;
        }
        if (m.onGround) {
            m.fallDistance = 0.0D;
        }
        if (collidedX) {
            m.vx = 0.0D;
        }
        if (collidedZ) {
            m.vz = 0.0D;
        }
        if (collidedY) {
            land(ry);
        }
        if (!gliding) {
            Cell here = blockAt(m.x, m.y, m.z);
            float factor = here.speedFactor;
            if (factor == 1.0F && here.kind != Cell.Kind.WATER
                    && here.kind != Cell.Kind.BUBBLE_UP && here.kind != Cell.Kind.BUBBLE_DOWN) {
                factor = below(0.500001F).speedFactor;
            }
            factor += (float) traits.movementEfficiency() * (1.0F - factor);
            m.vx *= factor;
            m.vz *= factor;
        }
    }

    private void land(double movedY) {
        Cell.Kind surface = below(0.2F).kind;
        boolean bouncy = surface == Cell.Kind.SLIME || surface == Cell.Kind.BED;
        if (!bouncy || shift || physics.reworked && !m.onGround) {
            m.vy = 0.0D;
            return;
        }
        if (!physics.reworked) {
            if (m.vy < 0.0D) {
                m.vy = surface == Cell.Kind.SLIME ? -m.vy : -m.vy * 0.66F;
            }
            return;
        }
        double gravity = gravity();
        if (-m.vy < gravity || physics == Physics.V26_3 && -m.vy <= gravity) {
            m.vy = 0.0D;
            return;
        }
        double part = movedY / m.vy;
        double drag = 1.0D + part * (0.98F - 1.0D);
        m.vy = (part * gravity - m.vy) * drag * (surface == Cell.Kind.SLIME ? 1.0F : 0.75F);
    }

    private boolean aboveGround(float step) {
        return m.onGround || m.fallDistance < step && !drops(0.0D, 0.0D, step - (float) m.fallDistance);
    }

    private boolean drops(double dx, double dz, double depth) {
        double[] b = box(m.height);
        double inset = physics.modern ? 1.0E-7D : 0.0D;
        double under = physics.modern ? 1.0E-7D : 1.0E-5F;
        return collider.free(new double[] {b[0] + inset + dx, b[1] - depth - under, b[2] + inset + dz,
                b[3] - inset + dx, b[1], b[5] - inset + dz}, body());
    }

    private double[] keepOnEdge(double dx, double dz, float step) {
        double sx = Math.signum(dx) * 0.05D;
        double sz = Math.signum(dz) * 0.05D;
        while (dx != 0.0D && drops(dx, 0.0D, step)) {
            if (Math.abs(dx) <= 0.05D) {
                dx = 0.0D;
                break;
            }
            dx -= sx;
        }
        while (dz != 0.0D && drops(0.0D, dz, step)) {
            if (Math.abs(dz) <= 0.05D) {
                dz = 0.0D;
                break;
            }
            dz -= sz;
        }
        while (dx != 0.0D && dz != 0.0D && drops(dx, dz, step)) {
            dx = Math.abs(dx) <= 0.05D ? 0.0D : dx - sx;
            dz = Math.abs(dz) <= 0.05D ? 0.0D : dz - sz;
        }
        return new double[] {dx, dz};
    }

    private void findSupport(double movedX, double movedZ) {
        if (!m.onGround) {
            m.supported = false;
            m.groundWithoutBlock = false;
            return;
        }
        double[] b = box(m.height);
        double[] under = {b[0], b[1] - 1.0E-6D, b[2], b[3], b[1], b[5]};
        int[] found = collider.support(under, m.x, m.y, m.z, body());
        if (found == null && !m.groundWithoutBlock) {
            under[0] -= movedX;
            under[3] -= movedX;
            under[2] -= movedZ;
            under[5] -= movedZ;
            found = collider.support(under, m.x, m.y, m.z, body());
        }
        m.supported = found != null;
        m.groundWithoutBlock = found == null;
        if (found != null) {
            m.supportX = found[0];
            m.supportY = found[1];
            m.supportZ = found[2];
        }
    }

    /** Block a given distance under the feet, following the block that actually carries the player. */
    private Cell below(float distance) {
        int y = Collider.floor(m.y - distance);
        if (!m.supported) {
            return terrain.cell(Collider.floor(m.x), y, Collider.floor(m.z));
        }
        Cell support = terrain.cell(m.supportX, m.supportY, m.supportZ);
        if (support.tall == Cell.Tall.WALL_OR_GATE || support.tall == Cell.Tall.FENCE && distance <= 0.5F) {
            return support;
        }
        return terrain.cell(m.supportX, y, m.supportZ);
    }

    private void blockEffects(Motion before) {
        if (m.onGround && below(0.2F).kind == Cell.Kind.SLIME) {
            double fall = Math.abs(m.vy);
            if (fall < 0.1D && !shift) {
                double factor = 0.4D + fall * 0.2D;
                m.vx *= factor;
                m.vz *= factor;
            }
        }
        double[] end = shrink(box(m.height), 1.0E-5F);
        double dx = m.x - before.x;
        double dy = m.y - before.y;
        double dz = m.z - before.z;
        double length = dx * dx + dy * dy + dz * dz;
        boolean far = length > 0.99998D;
        if (!physics.modern) {
            for (int[] at : visited(end, dx, dy, dz, far)) {
                touch(terrain.cell(at[0], at[1], at[2]), at[0], at[1], at[2], true);
            }
            return;
        }
        // Newer clients walk the path one axis at a time.
        List<int[]> met = new ArrayList<>();
        if (length == 0.0D) {
            collect(met, new int[] {Collider.floor(end[0]), Collider.floor(end[1]), Collider.floor(end[2])},
                    new int[] {Collider.floor(end[3]), Collider.floor(end[4]), Collider.floor(end[5])});
            for (int[] at : met) {
                touch(terrain.cell(at[0], at[1], at[2]), at[0], at[1], at[2], true);
            }
            return;
        }
        double[] step = {dx, dy, dz};
        double[] b = {end[0] - dx, end[1] - dy, end[2] - dz, end[3] - dx, end[4] - dy, end[5] - dz};
        boolean zFirst = physics.sweeping ? Math.abs(wantX) < Math.abs(wantZ) : Math.abs(dx) < Math.abs(dz);
        for (int axis : zFirst ? new int[] {1, 2, 0} : new int[] {1, 0, 2}) {
            double d = step[axis];
            if (d == 0.0D) {
                continue;
            }
            if (!physics.sweeping) {
                b[axis] += d;
                b[axis + 3] += d;
                for (int[] at : visited(b, axis == 0 ? d : 0.0D, axis == 1 ? d : 0.0D, axis == 2 ? d : 0.0D,
                        d * d >= 0.99998D)) {
                    if (!contains(met, at, met.size())) {
                        met.add(at);
                        touch(terrain.cell(at[0], at[1], at[2]), at[0], at[1], at[2], true);
                    }
                }
                continue;
            }
            int[] from = {Collider.floor(b[0]), Collider.floor(b[1]), Collider.floor(b[2])};
            int[] to = {Collider.floor(b[3]), Collider.floor(b[4]), Collider.floor(b[5])};
            b[axis] += d;
            b[axis + 3] += d;
            boolean leap = Math.abs(d) > 0.99999D;
            boolean back = d < 0.0D;
            meet(met, from, to, axis, back, b, leap);
            int edge = Collider.floor(back ? b[axis] : b[axis + 3]);
            for (int layer = back ? from[axis] - 1 : to[axis] + 1; back ? layer >= edge : layer <= edge;
                    layer += back ? -1 : 1) {
                int[] low = from.clone();
                int[] high = to.clone();
                low[axis] = layer;
                high[axis] = layer;
                meet(met, low, high, axis, back, b, leap);
            }
        }
    }

    private void meet(List<int[]> met, int[] from, int[] to, int moving, boolean back, double[] b, boolean leap) {
        int middle = moving == 2 ? 2 : 0;
        int inner = moving == 2 ? 0 : 2;
        int[] at = new int[3];
        for (int i = 0; i <= to[1] - from[1]; i++) {
            at[1] = moving == 1 && back ? to[1] - i : from[1] + i;
            for (int j = 0; j <= to[middle] - from[middle]; j++) {
                at[middle] = moving == middle && back ? to[middle] - j : from[middle] + j;
                for (at[inner] = from[inner]; at[inner] <= to[inner]; at[inner]++) {
                    Cell cell = terrain.cell(at[0], at[1], at[2]);
                    if (cell.kind == Cell.Kind.PLAIN || cell.kind == Cell.Kind.WATER || contains(met, at, met.size())) {
                        continue;
                    }
                    met.add(at.clone());
                    boolean inside = leap || b[0] < at[0] + 1 && b[3] > at[0] && b[1] < at[1] + 1 && b[4] > at[1]
                            && b[2] < at[2] + 1 && b[5] > at[2];
                    touch(cell, at[0], at[1], at[2], inside);
                }
            }
        }
    }

    private static boolean contains(List<int[]> cells, int[] at, int until) {
        for (int i = 0; i < until; i++) {
            int[] cell = cells.get(i);
            if (cell[0] == at[0] && cell[1] == at[1] && cell[2] == at[2]) {
                return true;
            }
        }
        return false;
    }

    /** Blocks a pre-1.21.5 client reacts to: the final box, plus the path of its low corner on a long move. */
    private static List<int[]> visited(double[] end, double dx, double dy, double dz, boolean far) {
        List<int[]> found = new ArrayList<>();
        if (far) {
            double[] move = {dx, dy, dz};
            double[] start = {end[0] - dx, end[1] - dy, end[2] - dz};
            int[] cell = new int[3];
            double[] each = new double[3];
            double[] next = new double[3];
            for (int i = 0; i < 3; i++) {
                cell[i] = Collider.floor(start[i]);
                double part = start[i] - Math.floor(start[i]);
                each[i] = move[i] == 0.0D ? Double.MAX_VALUE : 1.0D / Math.abs(move[i]);
                next[i] = each[i] * (move[i] > 0.0D ? 1.0D - part : part);
            }
            for (int steps = 0; steps <= 16 && (next[0] <= 1.0D || next[1] <= 1.0D || next[2] <= 1.0D); steps++) {
                int axis = next[0] < next[1] ? next[0] < next[2] ? 0 : 2 : next[1] < next[2] ? 1 : 2;
                cell[axis] += move[axis] > 0.0D ? 1 : -1;
                double time = next[axis];
                next[axis] += each[axis];
                if (time > 1.0D) {
                    continue;
                }
                int[] to = new int[3];
                for (int i = 0; i < 3; i++) {
                    double entry = clamp(start[i] + move[i] * time, cell[i] + 1.0E-5F, cell[i] + 1.0D - 1.0E-5F);
                    to[i] = Collider.floor(entry + end[i + 3] - end[i]);
                }
                collect(found, cell, to);
            }
        }
        collect(found, new int[] {Collider.floor(end[0]), Collider.floor(end[1]), Collider.floor(end[2])},
                new int[] {Collider.floor(end[3]), Collider.floor(end[4]), Collider.floor(end[5])});
        return found;
    }

    private static void collect(List<int[]> found, int[] from, int[] to) {
        int before = found.size();
        for (int z = from[2]; z <= to[2]; z++) {
            for (int y = from[1]; y <= to[1]; y++) {
                for (int x = from[0]; x <= to[0]; x++) {
                    int[] at = {x, y, z};
                    if (!contains(found, at, before)) {
                        found.add(at);
                    }
                }
            }
        }
    }

    private void touch(Cell cell, int x, int y, int z, boolean inside) {
        switch (cell.kind) {
            case COBWEB -> stick(traits.weaving() ? 0.5D : 0.25D, traits.weaving() ? 0.25D : 0.05F,
                    traits.weaving() ? 0.5D : 0.25D);
            case BERRY_BUSH -> stick(0.8F, 0.75D, 0.8F);
            case POWDER_SNOW -> {
                if (blockAt(m.x, m.y, m.z).kind == Cell.Kind.POWDER_SNOW) {
                    stick(0.9F, 1.5D, 0.9F);
                }
                m.inPowderSnow = true;
            }
            case HONEY -> slide(x, y, z);
            case BUBBLE_UP, BUBBLE_DOWN -> {
                if (inside) {
                    Cell above = terrain.cell(x, y + 1, z);
                    boolean open = physics.modern
                            ? above.boxes.length == 0 && above.fluid == Cell.NO_FLUID : above.air;
                    bubble(cell.kind == Cell.Kind.BUBBLE_DOWN, open);
                }
            }
            default -> {
            }
        }
    }

    private void stick(double x, double y, double z) {
        m.fallDistance = 0.0D;
        m.stuckX = x;
        m.stuckY = y;
        m.stuckZ = z;
    }

    private void bubble(boolean down, boolean open) {
        if (open) {
            m.vy = down ? Math.max(-0.9D, m.vy - 0.03D) : Math.min(1.8D, m.vy + 0.1D);
        } else {
            m.vy = down ? Math.max(-0.3D, m.vy - 0.03D) : Math.min(0.7D, m.vy + 0.06D);
            m.fallDistance = 0.0D;
        }
    }

    private void slide(int x, int y, int z) {
        double fall = m.vy / 0.98F + 0.08D;
        if (m.onGround || m.y > y + 0.9375D - 1.0E-7D || fall >= -0.08D) {
            return;
        }
        double reach = 0.4375D + width / 2.0F;
        if (Math.abs(x + 0.5D - m.x) + 1.0E-7D <= reach && Math.abs(z + 0.5D - m.z) + 1.0E-7D <= reach) {
            return;
        }
        if (fall < -0.13D) {
            double factor = -0.05D / fall;
            m.vx *= factor;
            m.vz *= factor;
        }
        m.vy = (-0.05D - 0.08D) * 0.98F;
        m.fallDistance = 0.0D;
    }

    private void pushOutOfBlocks() {
        double reach = width * 0.35D;
        push(m.x - reach, m.z + reach);
        push(m.x - reach, m.z - reach);
        push(m.x + reach, m.z - reach);
        push(m.x + reach, m.z + reach);
    }

    private void push(double x, double z) {
        int bx = Collider.floor(x);
        int bz = Collider.floor(z);
        if (!suffocates(bx, bz)) {
            return;
        }
        double fx = x - bx;
        double fz = z - bz;
        double best = Double.MAX_VALUE;
        int side = -1;
        double[] distance = {fx, 1.0D - fx, fz, 1.0D - fz};
        for (int i = 0; i < 4; i++) {
            if (distance[i] < best && !suffocates(bx + (i == 0 ? -1 : i == 1 ? 1 : 0), bz + (i == 2 ? -1 : i == 3 ? 1 : 0))) {
                best = distance[i];
                side = i;
            }
        }
        if (side == 0 || side == 1) {
            m.vx = side == 0 ? -0.1D : 0.1D;
        } else if (side >= 2) {
            m.vz = side == 2 ? -0.1D : 0.1D;
        }
    }

    private boolean suffocates(int x, int z) {
        double top = m.y + m.height;
        for (int y = Collider.floor(m.y + 1.0E-7D); y <= Collider.floor(top - 1.0E-7D); y++) {
            Cell cell = terrain.cell(x, y, z);
            if (cell.blocksMotion && cell.boxes == Cell.FULL_BOX) {
                return true;
            }
        }
        return false;
    }

    // ── Fluids ───────────────────────────────────────────────────────────────

    private void scanFluid(int fluid) {
        double[] b = shrink(box(m.height), 0.001D);
        double base = physics.reworked ? m.y : b[1];
        double depth = 0.0D;
        boolean touching = false;
        double px = 0.0D;
        double py = 0.0D;
        double pz = 0.0D;
        int pushes = 0;
        for (int x = Collider.floor(b[0]); x < ceil(b[3]); x++) {
            for (int y = Collider.floor(b[1]); y < ceil(b[4]); y++) {
                for (int z = Collider.floor(b[2]); z < ceil(b[5]); z++) {
                    Cell cell = terrain.cell(x, y, z);
                    if (cell.fluid != fluid) {
                        continue;
                    }
                    double top = y + surface(cell, x, y, z);
                    if (top < b[1]) {
                        continue;
                    }
                    touching = true;
                    depth = Math.max(top - base, depth);
                    flow(cell, x, y, z);
                    double scale = depth < 0.4D ? depth : 1.0D;
                    px += flowX * scale;
                    py += flowY * scale;
                    pz += flowZ * scale;
                    pushes++;
                }
            }
        }
        if (physics.reworked) {
            touching = depth > 0.0D;
        }
        if (fluid == Cell.WATER) {
            waterHeight = depth;
            inWater = touching;
        } else {
            lavaHeight = depth;
            inLava = touching;
        }
        double square = px * px + py * py + pz * pz;
        if (pushes == 0 || (physics.reworked ? square < 1.0E-5F : Math.sqrt(square) <= 0.0D)) {
            return;
        }
        double strength = (fluid == Cell.WATER ? 0.014D : terrain.fastLava() ? 0.007D : 0.0023333333333333335D);
        px = px * (1.0D / pushes) * strength;
        py = py * (1.0D / pushes) * strength;
        pz = pz * (1.0D / pushes) * strength;
        double length = Math.sqrt(px * px + py * py + pz * pz);
        if (Math.abs(m.vx) < 0.003D && Math.abs(m.vz) < 0.003D && length < 0.0045000000000000005D) {
            boolean none = length < 1.0E-5F;
            px = none ? 0.0D : px / length * 0.0045000000000000005D;
            py = none ? 0.0D : py / length * 0.0045000000000000005D;
            pz = none ? 0.0D : pz / length * 0.0045000000000000005D;
        }
        m.vx += px;
        m.vy += py;
        m.vz += pz;
    }

    private float surface(Cell cell, int x, int y, int z) {
        return terrain.cell(x, y + 1, z).fluid == cell.fluid ? 1.0F : cell.fluidHeight;
    }

    private static final int[][] SIDES = {{0, -1, Cell.NORTH}, {1, 0, Cell.EAST}, {0, 1, Cell.SOUTH}, {-1, 0, Cell.WEST}};

    private void flow(Cell cell, int x, int y, int z) {
        double fx = 0.0D;
        double fz = 0.0D;
        for (int[] side : SIDES) {
            Cell next = terrain.cell(x + side[0], y, z + side[1]);
            if (next.fluid != Cell.NO_FLUID && next.fluid != cell.fluid) {
                continue;
            }
            float height = next.fluid == Cell.NO_FLUID ? 0.0F : next.fluidHeight;
            float drop = 0.0F;
            if (height == 0.0F) {
                if (!next.blocksMotion) {
                    Cell lower = terrain.cell(x + side[0], y - 1, z + side[1]);
                    if (lower.fluid == cell.fluid && lower.fluidHeight > 0.0F) {
                        drop = cell.fluidHeight - (lower.fluidHeight - 0.8888889F);
                    }
                }
            } else {
                drop = cell.fluidHeight - height;
            }
            fx += side[0] * drop;
            fz += side[1] * drop;
        }
        double fy = 0.0D;
        if (cell.fallingFluid) {
            for (int[] side : SIDES) {
                if (solidFace(cell, x + side[0], y, z + side[1], side[2])
                        || solidFace(cell, x + side[0], y + 1, z + side[1], side[2])) {
                    double length = Math.sqrt(fx * fx + fz * fz);
                    fx = length < 1.0E-5F ? 0.0D : fx / length;
                    fz = length < 1.0E-5F ? 0.0D : fz / length;
                    fy = -6.0D;
                    break;
                }
            }
        }
        double length = Math.sqrt(fx * fx + fy * fy + fz * fz);
        boolean none = length < 1.0E-5F;
        flowX = none ? 0.0D : fx / length;
        flowY = none ? 0.0D : fy / length;
        flowZ = none ? 0.0D : fz / length;
    }

    private boolean solidFace(Cell fluid, int x, int y, int z, int face) {
        Cell cell = terrain.cell(x, y, z);
        return cell.fluid != fluid.fluid && (cell.sturdyFaces & face) != 0;
    }

    private boolean eyesInWater() {
        double eye = m.y + eyeHeight();
        int y = Collider.floor(eye);
        Cell cell = blockAt(m.x, eye, m.z);
        return cell.fluid == Cell.WATER && y + surface(cell, Collider.floor(m.x), y, Collider.floor(m.z)) > eye;
    }

    private boolean dry(double[] b) {
        for (int x = Collider.floor(b[0]); x < ceil(b[3]); x++) {
            for (int y = Collider.floor(b[1]); y < ceil(b[4]); y++) {
                for (int z = Collider.floor(b[2]); z < ceil(b[5]); z++) {
                    if (terrain.cell(x, y, z).fluid != Cell.NO_FLUID) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    // ── Body ─────────────────────────────────────────────────────────────────

    private float low() {
        return Motion.LOW * (float) traits.scale();
    }

    private float eyeHeight() {
        float scale = (float) traits.scale();
        return (m.height == Motion.STANDING * scale ? 1.62F : m.height == Motion.CROUCHING * scale ? 1.27F : 0.4F) * scale;
    }

    private float nextHeight(boolean gliding) {
        float scale = (float) traits.scale();
        if (!fits(Motion.LOW)) {
            return m.height;
        }
        m.crawling = false;
        float wanted = m.swimming || gliding ? Motion.LOW : shift ? Motion.CROUCHING : Motion.STANDING;
        if (fits(wanted)) {
            m.crawling = m.swimming && (physics.modern || !gliding);
            return wanted * scale;
        }
        if (fits(Motion.CROUCHING)) {
            return Motion.CROUCHING * scale;
        }
        m.crawling = true;
        return Motion.LOW * scale;
    }

    private boolean fits(float height) {
        return collider.free(shrink(box(height * (float) traits.scale()), 1.0E-7D), body());
    }

    private boolean climbing() {
        Cell here = blockAt(m.x, m.y, m.z);
        // Newer clients glide straight through vines.
        return here.climbable && !(gliding && physics.precise && here.kind == Cell.Kind.VINE);
    }

    private Cell blockAt(double x, double y, double z) {
        return terrain.cell(Collider.floor(x), Collider.floor(y), Collider.floor(z));
    }

    private double[] box(float height) {
        return Collider.box(m.x, m.y, m.z, width, height);
    }

    private Body body() {
        return new Body(m.y, shift, m.fallDistance, traits.snowBoots());
    }

    private static double[] shrink(double[] b, double by) {
        return new double[] {b[0] + by, b[1] + by, b[2] + by, b[3] - by, b[4] - by, b[5] - by};
    }

    private static double clamp(double value, double low, double high) {
        return value < low ? low : Math.min(value, high);
    }

    private static int ceil(double value) {
        int i = (int) value;
        return value > i ? i + 1 : i;
    }
}
