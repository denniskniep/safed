package de.denniskniep.safed.common.auth.browser;

import org.apache.commons.lang3.StringUtils;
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
 *     <li>no response event (started or completed) arrived within the quiet period and</li>
 *     <li>every document whose response has started also has completed.</li>
 * </ol>
 * Waiting for an in-flight document is bounded by {@code maxInflightDocumentWait}: Chromium sporadically emits no
 * {@code network.responseCompleted} for a document (e.g. the target of a redirect), so waiting for it unbounded would hang.
 * In that case the caller has to fall back to the {@code network.responseStarted} event.
 * <p>
 * Only documents are tracked, not every request: subresources may never complete (long polling, beacons, aborted requests
 * reported via {@code network.fetchError}) and are irrelevant for the captured response, which is always a document.
 */
class NetworkIdleWaiter {
    private static final Logger LOG = LoggerFactory.getLogger(NetworkIdleWaiter.class);

    private static final Duration POLL_INTERVAL = Duration.ofMillis(100);

    private final Duration quietPeriod;
    private final Duration maxInflightDocumentWait;
    private final Duration timeout;

    NetworkIdleWaiter(Duration quietPeriod, Duration maxInflightDocumentWait, Duration timeout) {
        this.quietPeriod = quietPeriod;
        this.maxInflightDocumentWait = maxInflightDocumentWait;
        this.timeout = timeout;
    }

    void waitForIdle(AuthenticationLog completedLog, AuthenticationLog startedLog) {
        final Instant start = Instant.now();
        while (true) {
            if (Duration.between(start, Instant.now()).compareTo(timeout) > 0) {
                LOG.warn("Network did not become idle within {}ms, continuing. Pending documents: {}",
                        timeout.toMillis(), pendingDocuments(completedLog, startedLog));
                return;
            }

            final Optional<Instant> lastEvent = lastEvent(completedLog, startedLog);
            final boolean quiet = lastEvent.isPresent()
                    && Duration.between(lastEvent.get(), Instant.now()).compareTo(quietPeriod) > 0;
            if (quiet) {
                final List<RequestResponse> pending = pendingDocuments(completedLog, startedLog);
                if (pending.isEmpty()) {
                    return;
                }
                final boolean allPendingTooLong = pending.stream()
                        .allMatch(p -> p.completedSince().compareTo(maxInflightDocumentWait) > 0);
                if (allPendingTooLong) {
                    LOG.warn("No responseCompleted event within {}ms for started document(s), continuing: {}",
                            maxInflightDocumentWait.toMillis(), pending);
                    return;
                }
                LOG.debug("Wait for in-flight documents: {}", pending);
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
     * Documents with a responseStarted but without a responseCompleted event. Redirect hops share the requestId
     * and are distinguished by their redirectCount.
     */
    static List<RequestResponse> pendingDocuments(AuthenticationLog completedLog, AuthenticationLog startedLog) {
        final Set<String> completedKeys = completedLog.getTraffic().stream()
                .map(NetworkIdleWaiter::key)
                .collect(Collectors.toSet());
        return startedLog.getTraffic().stream()
                .filter(NetworkIdleWaiter::isDocument)
                .filter(r -> !completedKeys.contains(key(r)))
                .toList();
    }

    static boolean isDocument(RequestResponse r) {
        return r.getRequest() != null && StringUtils.equalsIgnoreCase(r.getRequest().getResourceType(), "Document");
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
