package me.everyone.oculusai.movement;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.DoubleSupplier;

/** Follows one player tick by tick and measures how far each reported position is from the possible ones. */
public final class Tracker {

    public enum Kind { SKIPPED, CLEAN, OFFSET, GROUND }

    public record Verdict(Kind kind, double offset, String where) {
    }

    /** Closer than this the simulation is the client's own arithmetic. */
    private static final double EXACT = 1.0E-6D;
    /** A client does not report moves shorter than this. */
    private static final double UNREPORTED = 2.0E-4D;
    private static final double HARDER = 0.02D;
    /** While a player joins, the server drops part of what the client says about sneaking and used items. */
    private static final int SETTLED = 200;
    private static final double GROSS = 0.3D;
    private static final int MOST_RUNS = 160;
    /** Runs spent on collecting other explanations of a position already explained. */
    private static final int MOST_EXTRA_RUNS = 64;
    private static final int MOST_BRANCHES = 6;
    private static final Verdict SKIPPED = new Verdict(Kind.SKIPPED, 0.0D, "");

    /** One history that explains everything reported so far. */
    private record Branch(Motion motion, boolean glided) {
    }

    private record Start(Motion motion, int pushes) {
    }

    private final Physics physics;
    private final Lagged<Traits> traits = new Lagged<>();
    private final Lagged<Boolean> serverGlide = new Lagged<>();
    private final Lagged<Boolean> usingItem = new Lagged<>();
    private final Lagged<Integer> rockets = new Lagged<>();
    private final Deque<Step.Push> pending = new ArrayDeque<>();
    private final List<double[]> afterTeleport = new ArrayList<>();

    private List<Branch> branches = List.of();
    private boolean gliding;
    private boolean wet;
    private boolean sprinting;
    private double sentX;
    private double sentY;
    private double sentZ;
    private float yaw;
    private float pitch;
    private int quiet = 20;
    /** Ticks after a teleport in which only gross deviations count. */
    private int settling;
    private int sinceGlideStart = 1000;
    private int sinceSprintChange = 1000;
    private int sinceItemTouched = 1000;
    private int age;
    private boolean unshoved;
    private boolean still;
    private Flags.Kind oddity;
    private boolean kept;
    /** Speed after the last move that was explained. */
    private double trusted;
    private double fuzz;
    private int lag;
    private boolean pushedNow;
    /** Ticks in a row that were explained exactly, and how tall the player was before the last one. */
    private int explained;
    private final List<Double> lastHeights = new ArrayList<>();

    // The best explanation found for the current step.
    private Simulator bestRun;
    private Motion bestFrom;
    private Motion bestTo;
    private Controls bestControls;
    private int bestPushes;
    private boolean bestWater;
    private boolean bestLava;
    private double bestOffset;
    private double shove;
    private int runs;
    private final List<Branch> matches = new ArrayList<>();

    public Tracker(Physics physics, double x, double y, double z) {
        this.physics = physics;
        sentX = x;
        sentY = y;
        sentZ = z;
    }

    // ── What the server knows ────────────────────────────────────────────────

    /** Records the server's view. Returns true when something changed, so that the change should be pinged. */
    public boolean observe(long serial, Traits now, boolean glides, boolean uses, int boosts) {
        boolean changed = traits.set(now, serial);
        changed |= serverGlide.set(glides, serial);
        changed |= usingItem.set(uses, serial);
        changed |= rockets.set(boosts, serial);
        return changed;
    }

    /** Whether the last step left the player exactly where it was. */
    public boolean still() {
        return still;
    }

    /** Round trip of this client in ticks. */
    public void lag(int ticks) {
        lag = Math.max(0, Math.min(100, ticks));
    }

    /** Judge nothing for this many ticks, but keep following. */
    public void quiet(int ticks) {
        quiet = Math.max(quiet, ticks);
    }

    /** Forget the motion, for states the simulation does not cover. */
    public void suspend(Step step) {
        if (step != null) {
            note(step);
            pending.clear();
            tickValues(step);
        }
        branches = List.of();
        gliding = Boolean.TRUE.equals(serverGlide.newest());
        afterTeleport.clear();
        quiet(10 + lag);
    }

    private void note(Step step) {
        if (step.moved) {
            sentX = step.x;
            sentY = step.y;
            sentZ = step.z;
        }
        yaw = step.yaw;
        pitch = step.pitch;
        sprinting = step.sprint;
    }

    private void tickValues(Step step) {
        traits.tick(step.acked);
        serverGlide.tick(step.acked);
        usingItem.tick(step.acked);
        rockets.tick(step.acked);
    }

    // ── One client tick ──────────────────────────────────────────────────────

    /** {@code crowd} tells how hard nearby entities could have shoved the player; asked only when needed. */
    public Verdict step(Terrain terrain, Step step, DoubleSupplier crowd) {
        pending.addAll(step.pushes);
        still = !step.moved || step.x == sentX && step.y == sentY && step.z == sentZ;
        if (!step.finite()) {
            return new Verdict(Kind.OFFSET, Double.POSITIVE_INFINITY, "invalid");
        }
        if (step.teleport) {
            teleport(step);
            return SKIPPED;
        }
        tickValues(step);
        if (traits.newest() == null) {
            note(step);
            return SKIPPED;
        }
        if (branches.isEmpty()) {
            Motion fresh = new Motion(sentX, sentY, sentZ);
            fresh.onGround = step.onGround;
            branches = List.of(new Branch(fresh, gliding));
        }
        settleGlide(step);
        age++;
        sinceSprintChange = step.sprint != sprinting || step.attacks > 0 ? 0 : sinceSprintChange + 1;
        sinceItemTouched = step.itemTouched ? 0 : sinceItemTouched + 1;
        fuzz *= 0.98D;

        search(terrain, step, 0.0D);
        unshoved = bestOffset <= EXACT;
        kept = unshoved && kept(step);
        if (bestOffset > EXACT) {
            shove = crowd.getAsDouble();
            if (shove > 0.0D) {
                search(terrain, step, shove);
            }
        }
        double offset = Math.max(0.0D, bestOffset - fuzz);
        pushedNow = !step.pushes.isEmpty() || !pending.isEmpty() && pending.peekFirst().serial() <= step.acked;
        if (shove > 0.0D && offset < 0.003D) {
            // Shoved into a wall, a player keeps creeping along it at speeds that would otherwise count as rest.
            offset = 0.0D;
        }
        Verdict verdict = verdict(step, offset);
        oddity = verdict.kind() == Kind.OFFSET && offset >= 5.0E-4D ? oddity(step, verdict.where(), offset) : null;
        accept(step);
        if (quiet > 0) {
            quiet--;
            return SKIPPED;
        }
        if (settling > 0) {
            settling--;
            return offset > GROSS ? verdict : SKIPPED;
        }
        return verdict;
    }

    private void teleport(Step step) {
        Motion state = branches.isEmpty() ? new Motion() : branches.get(0).motion().copy();
        afterTeleport.clear();
        // What the client had received before the teleport was overwritten by it, or carried through.
        int before = 0;
        for (Step.Push push : pending) {
            before += push.serial() <= step.acked ? 1 : 0;
        }
        if (before > 0) {
            double[] carried = pushed(new double[] {state.vx, state.vy, state.vz}, before);
            for (int i = 0; i < before; i++) {
                pending.pollFirst();
            }
            afterTeleport.add(carried);
            afterTeleport.add(new double[] {carried[0] + step.pushX, carried[1] + step.pushY, carried[2] + step.pushZ});
        }
        afterTeleport.add(new double[] {state.vx, state.vy, state.vz});
        afterTeleport.add(new double[] {0.0D, 0.0D, 0.0D});
        afterTeleport.add(new double[] {step.pushX, step.pushY, step.pushZ});
        afterTeleport.add(new double[] {state.vx + step.pushX, state.vy + step.pushY, state.vz + step.pushZ});
        state.x = step.x;
        state.y = step.y;
        state.z = step.z;
        branches = List.of(new Branch(state, gliding));
        note(step);
        settling = 2;
    }

    private void settleGlide(Step step) {
        sinceGlideStart++;
        if (step.startedGliding) {
            gliding = true;
            sinceGlideStart = 0;
        } else if (serverGlide.settled() && sinceGlideStart > lag + 10) {
            gliding = serverGlide.newest();
        }
    }

    private boolean glideUncertain() {
        return !serverGlide.settled() || sinceGlideStart <= lag + 10;
    }

    /** Tries the likely explanation first and the alternatives only while nothing fits. */
    private void search(Terrain terrain, Step step, double tolerance) {
        shove = tolerance;
        bestRun = null;
        bestOffset = Double.MAX_VALUE;
        runs = 0;
        matches.clear();

        Motion state = branches.get(0).motion();
        boolean unsettledSprint = sinceSprintChange <= lag + 10;
        List<Start> starts = starts(step, unsettledSprint && wet);

        boolean slowKnown = age > SETTLED && usingItem.settled() && sinceItemTouched > lag + 6;
        boolean slowFirst = usingItem.newest() && slowKnown;
        float[] slowness = slowKnown ? slowFirst ? new float[] {0.2F} : new float[] {1.0F, 0.2F}
                : new float[] {usingItem.newest() ? 0.2F : 1.0F, usingItem.newest() ? 1.0F : 0.2F};
        boolean[] glides = glideUncertain() ? new boolean[] {gliding, !gliding} : new boolean[] {gliding};
        // Running is only possible forwards; swimming keeps it in any direction.
        boolean sprint = step.sprint && (step.forward() > 0 || state.swimming || state.eyesInWater);
        boolean[] sprints = unsettledSprint ? new boolean[] {sprint, !sprint} : new boolean[] {sprint};

        // These change the speed left after a move, so agreeing on the position does not settle them.
        boolean ambiguous = !traits.settled() || glides.length > 1 || unsettledSprint && wet;

        for (Traits base : traits.values()) {
            for (int bonus = 0; bonus < (unsettledSprint ? 3 : 1); bonus++) {
                Traits used = bonus == 0 ? base : base.withSpeed(bonus == 1
                        ? base.speed() * (1.0D + 0.3F) : base.speed() / (1.0D + 0.3F));
                Simulator simulator = new Simulator(terrain, physics, used);
                for (boolean glide : glides) {
                    for (boolean running : sprints) {
                        for (float slow : slowness) {
                            Controls controls = new Controls(step.forward(), step.strafe(), step.pressed(Step.JUMP),
                                    step.pressed(Step.SHIFT), running, glide, slow, step.yaw, step.pitch);
                            for (Start start : starts) {
                                attempt(simulator, step, start, controls);
                                if (!matches.isEmpty()) {
                                    if (ambiguous) {
                                        widen(terrain, step, starts, start.pushes(), controls, glides, sprints);
                                    }
                                    return;
                                }
                                if (runs >= MOST_RUNS) {
                                    return;
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /** Collects every history that explains the position as well as the one just found. */
    private void widen(Terrain terrain, Step step, List<Start> starts, int pushes, Controls found,
                       boolean[] glides, boolean[] sprints) {
        List<Simulator> simulators = new ArrayList<>(3);
        for (Traits each : traits.values()) {
            simulators.add(new Simulator(terrain, physics, each));
        }
        int last = runs + MOST_EXTRA_RUNS;
        for (Start start : starts) {
            if (start.pushes() != pushes) {
                continue;
            }
            for (boolean glide : glides) {
                for (boolean running : sprints) {
                    Controls controls = found.withGliding(glide).withSprint(running);
                    for (Simulator simulator : simulators) {
                        attempt(simulator, step, start, controls);
                        if (runs >= last || matches.size() >= MOST_BRANCHES) {
                            return;
                        }
                    }
                }
            }
        }
    }

    private List<Start> starts(Step step, boolean sprintUnknown) {
        List<Start> starts = new ArrayList<>(8);
        int due = 0;
        for (Step.Push push : pending) {
            if (push.serial() <= step.acked) {
                due++;
            }
        }
        int most = Math.min(pending.size(), due + 2);
        for (int count = due; count <= most; count++) {
            for (Branch branch : branches) {
                for (double[] speed : speeds(branch)) {
                    double[] v = pushed(speed, count);
                    for (int hits = 0; hits <= Math.min(step.attacks, 2); hits++) {
                        double kept = hits == 0 ? 1.0D : hits == 1 ? 0.6D : 0.36D;
                        Motion start = branch.motion().copy();
                        start.vx = v[0] * kept;
                        start.vy = v[1];
                        start.vz = v[2] * kept;
                        starts.add(new Start(start, count));
                    }
                }
            }
        }
        if (sprintUnknown) {
            // The server or an attack may have ended a sprint between two ticks.
            for (int i = 0, size = starts.size(); i < size; i++) {
                Motion other = starts.get(i).motion().copy();
                other.sprintBefore = !other.sprintBefore;
                starts.add(new Start(other, starts.get(i).pushes()));
            }
            // The same message from the server carries the swimming state.
            for (int i = 0, size = starts.size(); i < size; i++) {
                Motion other = starts.get(i).motion().copy();
                other.swimming = !other.swimming;
                starts.add(new Start(other, starts.get(i).pushes()));
            }
        }
        return starts;
    }

    private List<double[]> speeds(Branch branch) {
        Motion state = branch.motion();
        List<double[]> speeds = new ArrayList<>(4);
        if (afterTeleport.isEmpty()) {
            speeds.add(new double[] {state.vx, state.vy, state.vz});
        } else {
            speeds.addAll(afterTeleport);
        }
        int boosts = 0;
        if (branch.glided()) {
            for (int count : rockets.values()) {
                boosts = Math.max(boosts, count);
            }
        }
        for (int n = 0, size = speeds.size(); n < size && boosts > 0; n++) {
            Motion pushed = state.copy();
            double[] v = speeds.get(n);
            pushed.vx = v[0];
            pushed.vy = v[1];
            pushed.vz = v[2];
            for (int i = 0; i < Math.min(boosts, 3); i++) {
                Simulator.boost(pushed, physics, yaw, pitch);
                speeds.add(new double[] {pushed.vx, pushed.vy, pushed.vz});
            }
        }
        return speeds;
    }

    private double[] pushed(double[] speed, int count) {
        double[] v = speed.clone();
        int index = 0;
        for (Step.Push push : pending) {
            if (index++ >= count) {
                break;
            }
            v[0] = push.add() ? v[0] + push.x() : push.x();
            v[1] = push.add() ? v[1] + push.y() : push.y();
            v[2] = push.add() ? v[2] + push.z() : push.z();
        }
        return v;
    }

    private void attempt(Simulator simulator, Step step, Start start, Controls controls) {
        Start given = start;
        runs++;
        Motion from = start.motion();
        Motion to = simulator.tick(from, controls);
        double offset = offset(step, to);
        if (shove > 0.0D && offset > EXACT) {
            // Being shoved changes the speed the tick began with; find the shove that fits.
            Motion shoved = from.copy();
            double sumX = 0.0D;
            double sumZ = 0.0D;
            double gain = 1.0D;
            for (int i = 0; i < 7 && offset > EXACT; i++) {
                double oldX = sumX;
                double oldZ = sumZ;
                sumX += ((step.moved ? step.x : sentX) - to.x) * gain;
                sumZ += ((step.moved ? step.z : sentZ) - to.z) * gain;
                double length = Math.sqrt(sumX * sumX + sumZ * sumZ);
                if (length > shove) {
                    sumX *= shove / length;
                    sumZ *= shove / length;
                }
                shoved.vx = from.vx + sumX;
                shoved.vz = from.vz + sumZ;
                Motion next = simulator.tick(shoved, controls);
                runs++;
                // In a cobweb a shove moves the player by only a part of itself.
                double asked = Math.hypot(sumX - oldX, sumZ - oldZ);
                double got = Math.hypot(next.x - to.x, next.z - to.z);
                if (got < 1.0E-12D && asked > 1.0E-12D && gain < 100.0D) {
                    // The client drops very small speeds, so a shove this weak does nothing yet.
                    gain *= 4.0D;
                    continue;
                }
                if (got > asked * 0.01D && got < asked) {
                    gain = asked / got;
                }
                double better = offset(step, next);
                if (better >= offset) {
                    break;
                }
                offset = better;
                to = next;
                start = new Start(shoved.copy(), start.pushes());
            }
            // A shove into a wall moves nothing, but the current of a fluid treats a pushed player differently.
            for (int side = 0; side < 4 && offset > EXACT && offset < HARDER
                    && (simulator.touchedWater() || simulator.touchedLava()); side++) {
                Motion against = harder(from, side);
                runs++;
                Motion next = simulator.tick(against, controls);
                double better = offset(step, next);
                if (better < offset) {
                    offset = better;
                    to = next;
                    start = new Start(against, start.pushes());
                }
            }
        }
        if (offset < bestOffset) {
            bestOffset = offset;
            bestRun = simulator;
            bestFrom = start.motion();
            bestTo = to;
            bestControls = controls;
            bestPushes = start.pushes();
            bestWater = simulator.touchedWater();
            bestLava = simulator.touchedLava();
        }
        if (offset <= EXACT) {
            if (to.onGround != step.onGround && simulator.grazed()
                    && (to.onGround || simulator.resting(to))) {
                to.onGround = step.onGround;
            }
            for (Branch known : matches) {
                if (known.glided() == controls.gliding() && alike(known.motion(), to)) {
                    return;
                }
            }
            matches.add(new Branch(to, controls.gliding()));
            if (start != given) {
                pressed(simulator, step, start, controls);
            }
        }
    }

    /** A shove just strong enough to reach a wall looks the same as a harder one, but only that one hits the wall. */
    private void pressed(Simulator simulator, Step step, Start start, Controls controls) {
        for (int side = 0; side < 4 && matches.size() < MOST_BRANCHES; side++) {
            runs++;
            Motion to = simulator.tick(harder(start.motion(), side), controls);
            if (offset(step, to) <= EXACT
                    && matches.stream().noneMatch(known -> known.glided() == controls.gliding() && alike(known.motion(), to))) {
                matches.add(new Branch(to, controls.gliding()));
            }
        }
    }

    private static Motion harder(Motion from, int side) {
        Motion harder = from.copy();
        harder.vx += side == 0 ? HARDER : side == 1 ? -HARDER : 0.0D;
        harder.vz += side == 2 ? HARDER : side == 3 ? -HARDER : 0.0D;
        return harder;
    }

    /** Whether the move only fits a player whom the attack in this tick did not slow down. */
    private boolean kept(Step step) {
        if (step.attacks == 0 || !step.moved || branches.size() != 1 || !pending.isEmpty() || !afterTeleport.isEmpty()
                || !traits.settled()) {
            return false;
        }
        Motion before = branches.get(0).motion();
        if (Math.hypot(before.vx, before.vz) < 0.06D || Math.abs(bestFrom.vx - before.vx) > 1.0E-9D
                || Math.abs(bestFrom.vz - before.vz) > 1.0E-9D) {
            return false;
        }
        Motion slowed = bestFrom.copy();
        slowed.vx *= 0.6D;
        slowed.vz *= 0.6D;
        return offset(step, bestRun.tick(slowed, bestControls)) > 0.02D;
    }

    private static boolean alike(Motion a, Motion b) {
        return Math.abs(a.vx - b.vx) < 1.0E-9D && Math.abs(a.vy - b.vy) < 1.0E-9D && Math.abs(a.vz - b.vz) < 1.0E-9D
                && a.onGround == b.onGround && a.swimming == b.swimming && a.crawling == b.crawling
                && a.height == b.height && a.sprintBefore == b.sprintBefore;
    }

    private double offset(Step step, Motion to) {
        double dx = (step.moved ? step.x : sentX) - to.x;
        double dy = (step.moved ? step.y : sentY) - to.y;
        double dz = (step.moved ? step.z : sentZ) - to.z;
        double offset = Math.sqrt(dx * dx + dy * dy + dz * dz);
        return step.moved ? offset : Math.max(0.0D, offset - UNREPORTED);
    }

    private Verdict verdict(Step step, double offset) {
        boolean lava = bestLava;
        String where = bestControls.gliding() ? "elytra" : bestWater ? "water" : lava ? "lava"
                : bestFrom.onGround ? "ground" : "air";
        if (offset <= EXACT) {
            boolean lie = step.moved && matches.stream().noneMatch(match -> match.motion().onGround == step.onGround) && !lava && fuzz < EXACT && shove == 0.0D;
            return new Verdict(lie ? Kind.GROUND : Kind.CLEAN, 0.0D, where);
        }
        return new Verdict(Kind.OFFSET, offset, where);
    }

    /** What an impossible move over ground or through the air looks like: a flag kind, or null when unclear. */
    private Flags.Kind oddity(Step step, String where, double offset) {
        if (!step.moved || bestRun == null || !where.equals("air") && !where.equals("ground")) {
            return null;
        }
        double least = Double.MAX_VALUE;
        double best = 0.0D;
        for (int turn = 0; turn < 360; turn += 10) {
            double miss = heading(step, turn);
            if (miss < least) {
                least = miss;
                best = turn;
            }
        }
        for (double part = 5.0D; part > 0.01D; part *= 0.5D) {
            double middle = best;
            for (double turn : new double[] {middle - part, middle + part}) {
                double miss = heading(step, turn);
                if (miss < least) {
                    least = miss;
                    best = turn;
                }
            }
        }
        // The same push in another direction explains it, so it did not follow the camera and the keys.
        if (least < 1.0E-3D && least < offset * 0.2D) {
            return Flags.Kind.DIRECTION;
        }
        double dx = step.x - bestFrom.x;
        double dz = step.z - bestFrom.z;
        double before = Math.hypot(bestFrom.vx, bestFrom.vz);
        double now = Math.hypot(dx, dz);
        if (!where.equals("air") || before < 0.12D || now < before * 0.8D) {
            return null;
        }
        double cosine = (dx * bestFrom.vx + dz * bestFrom.vz) / (before * now);
        return cosine < 0.99D ? Flags.Kind.STRAFE : null;
    }

    private double heading(Step step, double turn) {
        Controls same = bestControls;
        return offset(step, bestRun.tick(bestFrom.copy(), new Controls(1, 0, same.jump(), same.shift(), step.sprint,
                same.gliding(), same.itemSlowdown(), (float) turn, same.pitch())));
    }

    /** What the last impossible move looked like, or null. */
    public Flags.Kind oddity() {
        return oddity;
    }

    /** The last move fits without any push from another player. */
    public boolean unshoved() {
        return unshoved;
    }

    /** The last move shows that an attack did not slow the player down. */
    public boolean kept() {
        return kept;
    }

    /** Whether the player surely stands on something after the last step, whatever the client says. */
    public boolean grounded() {
        return quiet == 0 && explained >= 5 && branches.stream().allMatch(branch -> branch.motion().onGround);
    }

    /** How tall the player may be after the last step; empty while nothing is known for sure. */
    public List<Double> heights() {
        List<Double> heights = new ArrayList<>(2);
        if (age > SETTLED && quiet == 0 && explained >= 5) {
            heights.addAll(lastHeights);
            for (Branch branch : branches) {
                if (!heights.contains((double) branch.motion().height)) {
                    heights.add((double) branch.motion().height);
                }
            }
        }
        return heights;
    }

    /** Whether a push from the server was due in the last step. */
    public boolean pushed() {
        return pushedNow;
    }

    /** The speed the last step began with, which bounds what a block unknown to the client can change. */
    public double speed() {
        return trusted;
    }

    /** Takes back the speed a move that nothing explains would have given; the next one is judged without it. */
    public void disown() {
        if (!matches.isEmpty() || bestTo == null || branches.isEmpty()) {
            return;
        }
        Motion at = branches.get(0).motion();
        at.vx = bestTo.vx;
        at.vy = bestTo.vy;
        at.vz = bestTo.vz;
    }

    private void accept(Step step) {
        explained = matches.isEmpty() ? 0 : explained + 1;
        lastHeights.clear();
        for (Branch branch : branches) {
            lastHeights.add((double) branch.motion().height);
        }
        double x = step.moved ? step.x : sentX;
        double y = step.moved ? step.y : sentY;
        double z = step.moved ? step.z : sentZ;
        if (matches.isEmpty()) {
            Motion next = adjusted(step);
            next.onGround = step.onGround;
            next.x = x;
            next.y = y;
            next.z = z;
            branches = List.of(new Branch(next, bestControls.gliding()));
        } else {
            if (step.moved) {
                for (Branch match : matches) {
                    match.motion().x = x;
                    match.motion().y = y;
                    match.motion().z = z;
                }
            }
            branches = List.copyOf(matches);
            Motion now = matches.get(0).motion();
            trusted = Math.sqrt(now.vx * now.vx + now.vy * now.vy + now.vz * now.vz);
        }
        for (int i = 0; i < bestPushes; i++) {
            pending.pollFirst();
        }
        afterTeleport.clear();
        gliding = bestControls.gliding();
        wet = bestWater;
        note(step);
    }

    /** Finds the starting speed that explains the reported position and carries it into the next tick. */
    private Motion adjusted(Step step) {
        double x = step.moved ? step.x : sentX;
        double y = step.moved ? step.y : sentY;
        double z = step.moved ? step.z : sentZ;
        Motion from = bestFrom.copy();
        Motion to = bestTo;
        for (int i = 0; i < 2; i++) {
            double dx = clamp(x - to.x);
            double dy = clamp(y - to.y);
            double dz = clamp(z - to.z);
            from.vx += dx;
            from.vy += dy;
            from.vz += dz;
            to = bestRun.tick(from, bestControls);
        }
        return to;
    }

    private static double clamp(double value) {
        return Math.max(-10.0D, Math.min(10.0D, value));
    }

    /** Velocity was rounded differently on its way to this client, so matches are loose for a while. */
    public void loosen(double amount) {
        fuzz = Math.max(fuzz, amount);
    }

    /** The last step's best explanation, for the debug log. */
    @Override
    public String toString() {
        if (bestTo == null) {
            return "nothing followed";
        }
        return String.format(java.util.Locale.ROOT, "missed by %.5f %.5f %.5f from %.4f %.4f %.4f moving %.5f %.5f %.5f, "
                        + "%s, pushes %d of %d, runs %d, lag %d, glide %s %d, item %s, traits %d, rockets %s",
                bestTo.x - sentX, bestTo.y - sentY, bestTo.z - sentZ, bestFrom.x, bestFrom.y, bestFrom.z,
                bestFrom.vx, bestFrom.vy, bestFrom.vz, bestControls, bestPushes, pending.size(), runs, lag,
                serverGlide.values(), sinceGlideStart, usingItem.values(), traits.values().size(), rockets.values());
    }
}
