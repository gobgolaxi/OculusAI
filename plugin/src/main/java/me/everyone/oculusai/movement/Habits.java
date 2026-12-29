package me.everyone.oculusai.movement;

/** Notices packets an unmodified client never sends in that order. Fed by one connection, tick by tick. */
public final class Habits {

    private static final int MOVE = Step.FORWARD | Step.BACKWARD | Step.LEFT | Step.RIGHT | Step.JUMP;
    private static final int QUIET_ANSWERS = 3;
    private static final int SILENT_ANSWERS = 4;
    private static final long QUIET_NANOS = 400_000_000L;
    private static final long APART_NANOS = 60_000_000L;
    private static final long RESPAWN_NANOS = 5_000_000_000L;

    private int slot = -1;
    private boolean acted;
    private boolean swapped;
    private boolean clicked;
    private String broken;
    private boolean blatant;
    private int extra;
    private Boolean sprinting;
    private long respawnedNanos = Long.MIN_VALUE;
    private int answers;
    private long firstAnswer;
    private long lastAnswer;
    private volatile long silentNanos;

    /** An attack or an item use. */
    public void act() {
        acted = true;
    }

    /** Within a tick the client picks its slot before it acts, never after. */
    public void slot(int now) {
        if (now < 0 || now > 8) {
            broken = "slot " + now;
            blatant = true;
        } else {
            swapped |= acted && slot >= 0 && now != slot;
            slot = now;
        }
    }

    /** Opening a screen releases every key before the next tick ends. */
    public void click(int keys) {
        clicked |= (keys & MOVE) != 0;
    }

    public void look(float pitch) {
        if (!(Math.abs(pitch) <= 90.0F)) {
            broken = "pitch " + pitch;
            blatant = true;
        }
    }

    public void hit(int entity, int own) {
        if (entity == own) {
            broken = "attacks itself";
            blatant = true;
        }
    }

    /** Another move within one tick; a client reports one at most. */
    public void again() {
        if (++extra >= 5) {
            broken = "many moves in one tick";
            blatant = true;
        }
    }

    /** More packets than any game sends, for longer than a stalled connection explains. */
    public void flood() {
        broken = "packet flood";
        blatant = true;
    }

    /** The client reports sprinting only when it changes. */
    public void sprint(boolean now, long nanos) {
        if (sprinting != null && sprinting == now
                && (respawnedNanos == Long.MIN_VALUE || nanos - respawnedNanos > RESPAWN_NANOS)) {
            broken = now ? "starts sprinting twice" : "stops sprinting twice";
        }
        sprinting = now;
    }

    public void respawn(long nanos) {
        respawnedNanos = nanos;
        sprinting = null;
    }

    /**
     * A ping was answered, which only a running client does. Answers sent together count once: a client may answer,
     * freeze and answer again before its next tick, but a third time apart it must have ticked in between.
     */
    public void answer(long nanos) {
        if (answers == 0) {
            firstAnswer = nanos;
        }
        if (answers == 0 || nanos - lastAnswer > APART_NANOS) {
            answers++;
        }
        lastAnswer = nanos;
        silentNanos = answers >= SILENT_ANSWERS ? lastAnswer - firstAnswer : 0L;
    }

    /** How long the client has answered without ending a tick. Safe to read from any thread. */
    public long silentNanos() {
        return silentNanos;
    }

    /** Ends a client tick and writes what was seen into it. */
    public void end(Step step, int keys) {
        step.swapped = swapped;
        step.clickedMoving = clicked && (keys & MOVE) != 0;
        step.broken = broken;
        step.blatant = blatant;
        step.heldNanos = answers >= QUIET_ANSWERS && lastAnswer - firstAnswer >= QUIET_NANOS
                ? lastAnswer - firstAnswer : 0L;
        acted = false;
        swapped = false;
        clicked = false;
        broken = null;
        blatant = false;
        extra = 0;
        answers = 0;
        silentNanos = 0L;
    }
}
