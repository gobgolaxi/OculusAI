package me.everyone.oculusai.movement;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Walks a player over flat ground with the client's own arithmetic and lets the tracker judge it. */
class TrackerTest {
    private static final Cell STONE = new Cell(Cell.FULL_BOX, Cell.Kind.PLAIN, false, 0.6F, 1.0F, 1.0F,
            false, Cell.Tall.NO, Cell.NO_FLUID, 0.0F, false, true, 63);

    private int offsets(double extra) {
        Terrain flat = (x, y, z) -> y < 64 ? STONE : Cell.AIR;
        Tracker tracker = new Tracker(Physics.V1_21_11, 0.5D, 64.0D, 0.5D);
        Simulator client = new Simulator(flat, Physics.V1_21_11, Traits.DEFAULT);
        Motion motion = new Motion(0.5D, 64.0D, 0.5D);
        motion.onGround = true;
        int found = 0;
        for (int i = 1; i <= 200; i++) {
            boolean jump = i % 40 > 30;
            motion = client.tick(motion, new Controls(1, 0, jump, false, false, false, 1.0F, 0.0F, 0.0F));
            motion.z += i > 100 ? extra : 0.0D;
            Step step = new Step();
            step.moved = true;
            step.x = motion.x;
            step.y = motion.y;
            step.z = motion.z;
            step.onGround = motion.onGround;
            step.keys = Step.FORWARD | (jump ? Step.JUMP : 0);
            step.acked = i;
            tracker.observe(i, Traits.DEFAULT, false, false, 0);
            Tracker.Verdict verdict = tracker.step(flat, step, () -> 0.0D);
            if (i > 60 && verdict.kind() == Tracker.Kind.OFFSET) {
                found++;
            }
        }
        return found;
    }

    @Test void honestWalkingIsClean() {
        assertEquals(0, offsets(0.0D));
    }

    @Test void aFewMillimetresMoreAreNoticed() {
        assertTrue(offsets(0.005D) > 50);
    }
}
