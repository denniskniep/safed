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
 * Waiting for an in-flight resource is bounded by {@code maxInflightResourceWait}: Chromium sporadically emits no
 * {@code network.responseCompleted} for a request (e.g. for the document a redirect leads to), so waiting for it
 * unbounded would hang. In that case the caller has to fall back to the {@code network.responseStarted} event.
 * The whole wait is bounded by {@code timeout}; when it is exceeded, waiting stops with a warning instead of an error.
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
    private final Duration maxInflightResourceWait;
    private final Duration timeout;

    NetworkIdleWaiter(ResourceType resourceType, Duration quietPeriod, Duration maxInflightResourceWait, Duration timeout) {
        this.resourceType = resourceType;
        this.quietPeriod = quietPeriod;
        this.maxInflightResourceWait = maxInflightResourceWait;
        this.timeout = timeout;
    }

    void waitForIdle(AuthenticationLog completedLog, AuthenticationLog startedLog) {
        final Instant start = Instant.now();
        while (true) {
            if (Duration.between(start, Instant.now()).compareTo(timeout) > 0) {
                LOG.warn("Network did not become idle within {}ms, continuing. Pending resources of type {}: {}",
                        timeout.toMillis(), resourceType, pendingResources(completedLog, startedLog, resourceType));
                return;
            }

            final Optional<Instant> lastEvent = lastEvent(completedLog, startedLog);
            final boolean quiet = lastEvent.isPresent()
                    && Duration.between(lastEvent.get(), Instant.now()).compareTo(quietPeriod) > 0;
            if (quiet) {
                final List<RequestResponse> pending = pendingResources(completedLog, startedLog, resourceType);
                if (pending.isEmpty()) {
                    return;
                }
                final boolean allPendingTooLong = pending.stream()
                        .allMatch(p -> p.completedSince().compareTo(maxInflightResourceWait) > 0);
                if (allPendingTooLong) {
                    LOG.warn("No responseCompleted event within {}ms for started resource(s) of type {}, continuing: {}",
                            maxInflightResourceWait.toMillis(), resourceType, pending);
                    return;
                }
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
