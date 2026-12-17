package de.denniskniep.safed.common.auth.browser;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

class PageSettleWaiterTest {

    // fake clock: each sleep advances the time, no real waiting
    private long now;

    private PageSettleWaiter waiter(long settleMs, long maxWaitMs) {
        now = 0;
        return new PageSettleWaiter(Duration.ofMillis(settleMs), Duration.ofMillis(maxWaitMs), Duration.ofMillis(250), () -> now, millis -> now += millis);
    }

    private Supplier<String> states(String... values) {
        Iterator<String> it = List.of(values).iterator();
        return () -> {
            // repeat the last value once exhausted
            return it.hasNext() ? it.next() : values[values.length - 1];
        };
    }

    @Test
    void settlesWhenStateIsUnchangedForSettleTime() {
        var waiter = waiter(1000, 20_000);
        assertThat(waiter.waitUntilSettled(() -> "logged in")).isTrue();
        assertThat(now).isEqualTo(1000);
    }

    @Test
    void settleTimeRestartsOnEveryChange() {
        var waiter = waiter(1000, 20_000);
        // header only, partially rendered, fully rendered
        assertThat(waiter.waitUntilSettled(states("SCPO", "SCPO", "SCPO\nWhat's New", "SCPO\nWhat's New\nPlatform"))).isTrue();
        // last change seen at 750ms, settled 1000ms later
        assertThat(now).isEqualTo(1750);
    }

    @Test
    void givesUpAfterMaxWaitWhenStateKeepsChanging() {
        var waiter = waiter(1000, 5000);
        var counter = new int[]{0};
        assertThat(waiter.waitUntilSettled(() -> "tick " + counter[0]++)).isFalse();
        assertThat(now).isEqualTo(5000);
    }

    @Test
    void unreadableStateResetsSettleTime() {
        var waiter = waiter(1000, 20_000);
        List<Supplier<String>> reads = new ArrayList<>(List.of(
                () -> "a", () -> "a", () -> { throw new RuntimeException("navigating"); }, () -> "a"));
        Supplier<String> reader = () -> (reads.size() > 1 ? reads.remove(0) : reads.get(0)).get();
        assertThat(waiter.waitUntilSettled(reader)).isTrue();
        // exception at 500ms, state re-read at 750ms, settled 1000ms later
        assertThat(now).isEqualTo(1750);
    }

    @Test
    void zeroSettleTimeDisablesTheWait() {
        var waiter = waiter(0, 20_000);
        assertThat(waiter.waitUntilSettled(() -> { throw new AssertionError("must not be called"); })).isFalse();
        assertThat(now).isZero();
    }
}
