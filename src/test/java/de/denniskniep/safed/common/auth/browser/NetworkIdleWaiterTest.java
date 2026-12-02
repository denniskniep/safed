package de.denniskniep.safed.common.auth.browser;

import de.denniskniep.safed.common.auth.browser.bidi.RequestDataWithBody;
import de.denniskniep.safed.common.auth.browser.bidi.ResponseData;
import de.denniskniep.safed.common.auth.browser.bidi.ResponseDataDetails;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class NetworkIdleWaiterTest {

    private static final Duration QUIET = Duration.ofMillis(100);
    private static final Duration LONG = Duration.ofSeconds(10);

    private ResponseDataDetails details(String requestId, long redirectCount, String resourceType, int status) {
        RequestDataWithBody request = mock(RequestDataWithBody.class);
        when(request.getRequestId()).thenReturn(requestId);
        when(request.getResourceType()).thenReturn(resourceType);
        when(request.getMethod()).thenReturn("GET");
        when(request.getUrl()).thenReturn("https://example.com/" + requestId + "/" + redirectCount);

        ResponseData response = mock(ResponseData.class);
        when(response.getStatus()).thenReturn(status);

        ResponseDataDetails details = mock(ResponseDataDetails.class);
        when(details.getRequest()).thenReturn(request);
        when(details.getResponseData()).thenReturn(response);
        when(details.getRedirectCount()).thenReturn(redirectCount);
        return details;
    }

    private void addAged(AuthenticationLog log, ResponseDataDetails details, Duration age) {
        log.addAll("", List.of(new RequestResponse(Instant.now().minus(age), "", details)));
    }

    private long elapsedMillis(Runnable runnable) {
        long start = System.nanoTime();
        runnable.run();
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }

    @Test
    void pendingResources_distinguishesRedirectHopsOfSameRequestId() {
        var completed = new AuthenticationLog();
        var started = new AuthenticationLog();
        addAged(started, details("1", 0, "Document", 302), Duration.ZERO);
        addAged(completed, details("1", 0, "Document", 302), Duration.ZERO);
        addAged(started, details("1", 1, "Document", 200), Duration.ZERO);

        var pending = NetworkIdleWaiter.pendingResources(completed, started, ResourceType.DOCUMENT);

        assertThat(pending).hasSize(1);
        assertThat(pending.getFirst().getResponseDetails().getRedirectCount()).isEqualTo(1);
    }

    @Test
    void pendingResources_ignoresNonDocuments() {
        var started = new AuthenticationLog();
        addAged(started, details("1", 0, "Script", 200), Duration.ZERO);

        assertThat(NetworkIdleWaiter.pendingResources(new AuthenticationLog(), started, ResourceType.DOCUMENT)).isEmpty();
    }

    @Test
    void waitForIdle_returnsAfterQuietPeriod_whenAllDocumentsCompleted() {
        var completed = new AuthenticationLog();
        var started = new AuthenticationLog();
        addAged(started, details("1", 0, "Document", 200), Duration.ofSeconds(2));
        addAged(completed, details("1", 0, "Document", 200), Duration.ofSeconds(2));
        // in-flight subresources must not block
        addAged(started, details("2", 0, "Script", 200), Duration.ofSeconds(2));

        long elapsed = elapsedMillis(() -> new NetworkIdleWaiter(ResourceType.DOCUMENT, QUIET, LONG, LONG).waitForIdle(completed, started));

        assertThat(elapsed).isLessThan(1000);
    }

    @Test
    void waitForIdle_waitsForInflightDocument_untilItCompleted() {
        var completed = new AuthenticationLog();
        var started = new AuthenticationLog();
        var document = details("1", 0, "Document", 200);
        addAged(started, document, Duration.ofSeconds(2));

        CompletableFuture.runAsync(() -> completed.add(document),
                CompletableFuture.delayedExecutor(500, TimeUnit.MILLISECONDS));

        long elapsed = elapsedMillis(() -> new NetworkIdleWaiter(ResourceType.DOCUMENT, QUIET, LONG, LONG).waitForIdle(completed, started));

        assertThat(elapsed).isBetween(500L, 3000L);
        assertThat(NetworkIdleWaiter.pendingResources(completed, started, ResourceType.DOCUMENT)).isEmpty();
    }

    @Test
    void waitForIdle_givesUp_whenDocumentNeverCompletes() {
        var started = new AuthenticationLog();
        addAged(started, details("1", 0, "Document", 200), Duration.ZERO);

        long elapsed = elapsedMillis(() -> new NetworkIdleWaiter(ResourceType.DOCUMENT, QUIET, Duration.ofMillis(500), LONG)
                .waitForIdle(new AuthenticationLog(), started));

        assertThat(elapsed).isBetween(500L, 3000L);
    }

    @Test
    void waitForIdle_returnsAfterTimeout_whenNoTrafficArrives() {
        long elapsed = elapsedMillis(() -> new NetworkIdleWaiter(ResourceType.DOCUMENT, QUIET, LONG, Duration.ofMillis(500))
                .waitForIdle(new AuthenticationLog(), new AuthenticationLog()));

        assertThat(elapsed).isBetween(500L, 3000L);
    }

    @Test
    void waitForIdle_resetsQuietPeriod_onResponseStartedEvents() {
        var started = new AuthenticationLog();
        var completed = new AuthenticationLog();
        addAged(completed, details("0", 0, "Script", 200), Duration.ofSeconds(2));
        // a subresource just started, quiet period must be measured from this event
        addAged(started, details("1", 0, "Script", 200), Duration.ZERO);

        long elapsed = elapsedMillis(() -> new NetworkIdleWaiter(ResourceType.DOCUMENT, Duration.ofMillis(400), LONG, LONG)
                .waitForIdle(completed, started));

        assertThat(elapsed).isGreaterThanOrEqualTo(400L);
    }

    @Test
    void waitForIdle_returnsAfterIdleTimeout_whenNoTrafficArrives() {
        long elapsed = elapsedMillis(() -> new NetworkIdleWaiter(ResourceType.DOCUMENT, QUIET, Duration.ofMillis(500), LONG)
                .waitForIdle(new AuthenticationLog(), new AuthenticationLog()));

        assertThat(elapsed).isBetween(500L, 3000L);
    }

    @Test
    void waitForIdle_countsIdleTimeoutFromLastEvent() {
        var completed = new AuthenticationLog();
        var started = new AuthenticationLog();
        // document started long ago and never completes
        addAged(started, details("1", 0, "Document", 200), Duration.ofSeconds(2));

        // a subresource event during the wait restarts the idle timeout
        CompletableFuture.runAsync(() -> started.add(details("2", 0, "Script", 200)),
                CompletableFuture.delayedExecutor(300, TimeUnit.MILLISECONDS));

        long elapsed = elapsedMillis(() -> new NetworkIdleWaiter(ResourceType.DOCUMENT, QUIET, Duration.ofMillis(500), LONG)
                .waitForIdle(completed, started));

        assertThat(elapsed).isBetween(800L, 3000L);
    }

    @Test
    void waitForIdle_returnsAfterTimeout_whenTrafficNeverStops() {
        var started = new AuthenticationLog();
        ScheduledExecutorService polling = Executors.newSingleThreadScheduledExecutor();
        try {
            // background traffic (e.g. polling) more frequent than the quiet period and the idle timeout
            polling.scheduleAtFixedRate(() -> started.add(details("poll", 0, "XHR", 200)), 0, 50, TimeUnit.MILLISECONDS);

            long elapsed = elapsedMillis(() -> new NetworkIdleWaiter(ResourceType.DOCUMENT, Duration.ofMillis(400), Duration.ofMillis(400), Duration.ofMillis(1000))
                    .waitForIdle(new AuthenticationLog(), started));

            assertThat(elapsed).isBetween(1000L, 3000L);
        } finally {
            polling.shutdownNow();
        }
    }
}
