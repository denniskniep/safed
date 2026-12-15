package de.denniskniep.safed.common.auth.browser;

import java.time.Duration;
import java.util.Objects;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

// Single page apps keep rendering after document.readyState is 'complete' (e.g. lazy loaded modules, API calls).
// A page counts as settled once its observed state (e.g. the visible text) did not change for 'settleTime'.
public class PageSettleWaiter {

    public static final long DEFAULT_SETTLE_TIME_IN_MS = 2000;
    public static final long DEFAULT_MAX_WAIT_IN_SECONDS = 20;

    private static final Duration POLLING_INTERVAL = Duration.ofMillis(250);

    private final Duration settleTime;
    private final Duration maxWait;
    private final Duration pollingInterval;
    private final LongSupplier clockMillis;
    private final Sleeper sleeper;

    public PageSettleWaiter(Duration settleTime, Duration maxWait) {
        this(settleTime, maxWait, POLLING_INTERVAL, System::currentTimeMillis, Thread::sleep);
    }

    // package-private for testing
    PageSettleWaiter(Duration settleTime, Duration maxWait, Duration pollingInterval, LongSupplier clockMillis, Sleeper sleeper) {
        this.settleTime = settleTime;
        this.maxWait = maxWait;
        this.pollingInterval = pollingInterval;
        this.clockMillis = clockMillis;
        this.sleeper = sleeper;
    }

    /**
     * @param stateReader reads the current page state; throwing means the state is not readable (e.g. during navigation)
     *                    and resets the settle time
     * @return true if the page settled, false if maxWait elapsed before (or the settle wait is disabled)
     */
    public boolean waitUntilSettled(Supplier<String> stateReader) {
        if (settleTime.isZero() || settleTime.isNegative()) {
            return false;
        }

        final long start = clockMillis.getAsLong();
        final long deadline = start + maxWait.toMillis();

        boolean hasState = false;
        String lastState = null;
        long unchangedSince = start;

        while (true) {
            long now = clockMillis.getAsLong();
            try {
                String state = stateReader.get();
                if (!hasState || !Objects.equals(state, lastState)) {
                    hasState = true;
                    lastState = state;
                    unchangedSince = now;
                } else if (now - unchangedSince >= settleTime.toMillis()) {
                    return true;
                }
            } catch (RuntimeException e) {
                hasState = false;
                unchangedSince = now;
            }

            if (now >= deadline) {
                return false;
            }

            try {
                sleeper.sleep(pollingInterval.toMillis());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new RuntimeException(e);
            }
        }
    }

    @FunctionalInterface
    interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }
}
