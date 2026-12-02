package de.denniskniep.safed.common.auth.browser;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Waits until the network traffic of the browser has settled, based on the BiDi events collected in
 * an {@link AuthenticationLog} for {@code network.responseCompleted} and one for {@code network.responseStarted}.
 * <p>
 * The network is considered settled when
 * <ol>
 *     <li>no response event (started or completed) of any type arrived within the quiet period and</li>
 *     <li>every request of the tracked {@link ResourceType} whose response has started also has completed.</li>
 * </ol>
 * Waiting stops with a warning instead of an error when
 * <ul>
 *     <li>no event arrived within {@code idleTimeout}, counted from the last event or, if there is none since the wait
 *     started, from the start of the wait. Chromium sporadically emits no {@code network.responseCompleted} for a request
 *     (e.g. for the document a redirect leads to), so waiting for it unbounded would hang. In that case the caller has
 *     to fall back to the {@code network.responseStarted} event.</li>
 *     <li>the whole wait exceeds {@code timeout}. This is needed in addition to {@code idleTimeout}, because continuous
 *     background traffic (polling, beacons) keeps the network from ever becoming quiet or idle.</li>
 * </ul>
 * <p>
 * Only requests of the tracked {@link ResourceType} are checked for completion, not every request: other requests may
 * never complete (long polling, beacons, aborted requests reported via {@code network.fetchError}). The caller therefore
 * tracks only the type it depends on, e.g. {@link ResourceType#DOCUMENT} for the captured response.
 */
class NetworkIdleWaiter {
    private static final Logger LOG = LoggerFactory.getLogger(NetworkIdleWaiter.class);

    private static final Duration POLL_INTERVAL = Duration.ofMillis(100);

    private final ResourceType resourceType;
    private final Duration quietPeriod;
    private final Duration idleTimeout;
    private final Duration pageLoadTimeout;

    NetworkIdleWaiter(ResourceType resourceType, Duration quietPeriod, Duration idleTimeout, Duration pageLoadTimeout) {
        this.resourceType = resourceType;
        this.quietPeriod = quietPeriod;
        this.idleTimeout = idleTimeout;
        this.pageLoadTimeout = pageLoadTimeout;
    }

    void waitForIdle(AuthenticationLog completedLog, AuthenticationLog startedLog) {
        final Instant start = Instant.now();
        while (true) {
            if (Duration.between(start, Instant.now()).compareTo(pageLoadTimeout) > 0) {
                LOG.warn("Network did not become idle within {}ms, continuing. Pending resources of type {}: {}",
                        pageLoadTimeout.toMillis(), resourceType, pendingResources(completedLog, startedLog, resourceType));
                return;
            }

            final Optional<Instant> lastEvent = lastEvent(completedLog, startedLog);
            final boolean quiet = lastEvent.isPresent()
                    && Duration.between(lastEvent.get(), Instant.now()).compareTo(quietPeriod) > 0;
            final List<RequestResponse> pending = pendingResources(completedLog, startedLog, resourceType);
            if (quiet && pending.isEmpty()) {
                return;
            }

            // Events logged before the wait started must not count as idle time of this wait
            final Instant idleSince = lastEvent.filter(e -> e.isAfter(start)).orElse(start);
            if (Duration.between(idleSince, Instant.now()).compareTo(idleTimeout) > 0) {
                LOG.warn("No network event within {}ms, continuing. Pending resources of type {}: {}",
                        idleTimeout.toMillis(), resourceType, pending);
                return;
            }

            if (quiet) {
                LOG.debug("Wait for in-flight resources of type {}: {}", resourceType, pending);
            } else {
                LOG.debug("Wait for pending requests...");
            }

            try {
                Thread.sleep(POLL_INTERVAL.toMillis());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new RuntimeException(e);
            }
        }
    }

    /**
     * Resources like 'Documents' with a responseStarted but without a responseCompleted event. Redirect hops share the requestId
     * and are distinguished by their redirectCount.
     */
    static List<RequestResponse> pendingResources(AuthenticationLog completedLog, AuthenticationLog startedLog, ResourceType resourceType) {
        final Set<String> completedKeys = completedLog.getTraffic().stream()
                .map(NetworkIdleWaiter::key)
                .collect(Collectors.toSet());
        return startedLog.getTraffic().stream()
                .filter(resourceType::matches)
                .filter(r -> !completedKeys.contains(key(r)))
                .toList();
    }

    private static String key(RequestResponse r) {
        final String requestId = r.getRequest() == null ? null : r.getRequest().getRequestId();
        return requestId + "#" + r.getResponseDetails().getRedirectCount();
    }

    private static Optional<Instant> lastEvent(AuthenticationLog completedLog, AuthenticationLog startedLog) {
        return Stream.concat(completedLog.getTraffic().stream(), startedLog.getTraffic().stream())
                .map(RequestResponse::created)
                .max(Instant::compareTo);
    }
}
