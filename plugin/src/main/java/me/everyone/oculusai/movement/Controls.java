package me.everyone.oculusai.movement;

/** One tick of player input. {@code itemSlowdown} is 1 when no item is in use. */
public record Controls(int forward, int strafe, boolean jump, boolean shift, boolean sprint,
                       boolean gliding, float itemSlowdown, float yaw, float pitch) {

    Controls withSprint(boolean value) {
        return new Controls(forward, strafe, jump, shift, value, gliding, itemSlowdown, yaw, pitch);
    }

    Controls withGliding(boolean value) {
        return new Controls(forward, strafe, jump, shift, sprint, value, itemSlowdown, yaw, pitch);
    }

    Controls withItemSlowdown(float value) {
        return new Controls(forward, strafe, jump, shift, sprint, gliding, value, yaw, pitch);
    }

    Controls withJump(boolean value) {
        return new Controls(forward, strafe, value, shift, sprint, gliding, itemSlowdown, yaw, pitch);
    }

    Controls still() {
        return new Controls(0, 0, false, shift, false, gliding, itemSlowdown, yaw, pitch);
    }
}
