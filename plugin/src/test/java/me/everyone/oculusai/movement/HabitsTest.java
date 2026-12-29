package me.everyone.oculusai.movement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class HabitsTest {

    private static final long MS = 1_000_000L;
    private final Habits habits = new Habits();

    private Step end(int keys) {
        Step step = new Step();
        habits.end(step, keys);
        return step;
    }

    @Test
    void slotBeforeActingIsFine() {
        habits.slot(1);
        habits.act();
        assertFalse(end(0).swapped);
        habits.slot(2);
        assertFalse(end(0).swapped);
    }

    @Test
    void slotAfterActingIsASilentSwap() {
        habits.slot(1);
        habits.act();
        habits.slot(0);
        assertTrue(end(0).swapped);
        assertFalse(end(0).swapped);
    }

    @Test
    void clickCountsOnlyWhenKeysStayPressed() {
        habits.click(Step.FORWARD);
        assertFalse(end(0).clickedMoving);
        habits.click(Step.FORWARD);
        assertTrue(end(Step.FORWARD).clickedMoving);
        habits.click(Step.SHIFT);
        assertFalse(end(Step.SHIFT).clickedMoving);
    }

    @Test
    void sprintIsReportedOnlyOnChange() {
        habits.sprint(true, 0L);
        habits.sprint(false, 0L);
        assertNull(end(0).broken);
        habits.sprint(false, 0L);
        assertNotNull(end(0).broken);
        habits.respawn(0L);
        habits.sprint(false, MS);
        habits.sprint(false, MS);
        assertNull(end(0).broken);
    }

    @Test
    void impossibleLookAndSelfHit() {
        habits.look(90.0F);
        habits.hit(5, 6);
        assertNull(end(0).broken);
        habits.look(Float.NaN);
        assertNotNull(end(0).broken);
        habits.hit(6, 6);
        assertNotNull(end(0).broken);
    }

    @Test
    void answersWithoutTicksAreHeldMovement() {
        habits.answer(0L);
        habits.answer(200L * MS);
        habits.answer(600L * MS);
        assertEquals(600L * MS, end(0).heldNanos);
        // A frozen client answers everything at once.
        habits.answer(700L * MS);
        habits.answer(701L * MS);
        habits.answer(702L * MS);
        assertEquals(0L, end(0).heldNanos);
        // Answered just before freezing, then again right after.
        habits.answer(1000L * MS);
        habits.answer(1700L * MS);
        habits.answer(1701L * MS);
        habits.answer(1702L * MS);
        assertEquals(0L, end(0).heldNanos);
    }
}
