package me.everyone.oculusai.core.threading;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TickLoopTest {
    @Test
    void dueCallbacksKeepRegistrationOrderAndNestedTasksWaitForNextTick() {
        TickLoop loop = new TickLoop(null);
        List<String> calls = new ArrayList<>();
        loop.after(1, () -> {
            calls.add("first");
            loop.after(0, () -> calls.add("nested"));
        });
        loop.after(0, () -> calls.add("second"));

        loop.runTick();
        assertEquals(List.of("first", "second"), calls);
        loop.runTick();
        assertEquals(List.of("first", "second", "nested"), calls);
    }

    @Test
    void cancelledAndDisabledTasksDoNotRunAgain() {
        TickLoop loop = new TickLoop(null);
        List<String> calls = new ArrayList<>();
        loop.after(1, () -> calls.add("cancelled")).cancel();
        loop.every(2, () -> calls.add("repeat"));
        loop.after(3, loop::disable);
        loop.after(3, () -> calls.add("disabled"));

        for (int i = 0; i < 5; i++) loop.runTick();
        assertEquals(List.of("repeat"), calls);
    }
}
