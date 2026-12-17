package de.denniskniep.safed.common.auth.browser;

import de.denniskniep.safed.common.auth.browser.bidi.RequestDataWithBody;
import de.denniskniep.safed.common.auth.browser.bidi.ResponseDataDetails;
import de.denniskniep.safed.common.scans.Page;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BrowserAuthenticationFlowTest {

    private static final URL SIGN_IN_URL;

    static {
        try {
            SIGN_IN_URL = URI.create("https://app.example.com/login").toURL();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static class TestFlow extends BrowserAuthenticationFlow<String> {
        TestFlow(BrowserConfig config, List<Browser> browsers) {
            super(config, c -> browsers.remove(0));
        }

        @Override
        protected boolean isRequestToIdp(RequestDataWithBody request) {
            return true;
        }

        @Override
        protected String parse(RequestDataWithBody request) {
            return "parsed";
        }
    }

    private static Page page(String requestId) {
        var request = mock(RequestDataWithBody.class);
        when(request.getRequestId()).thenReturn(requestId);
        var details = mock(ResponseDataDetails.class);
        when(details.getRequest()).thenReturn(request);
        var authLog = new AuthenticationLog();
        authLog.add(details);
        return new Page("u", "t", "", "", "", Set.of(), authLog, request, null);
    }

    private static Browser failingBrowser(String message) {
        var browser = mock(Browser.class);
        when(browser.execute(any(), any(), any(), eq(false))).thenThrow(new RuntimeException(message));
        return browser;
    }

    private static Browser workingBrowser() {
        return workingBrowser("1");
    }

    private static Browser workingBrowser(String requestId) {
        var browser = mock(Browser.class);
        var page = page(requestId);
        when(browser.execute(any(), any(), any(), eq(false))).thenReturn(page);
        return browser;
    }

    private static BrowserConfig config(int retries) {
        var config = new BrowserConfig();
        config.setSignInRetries(retries);
        return config;
    }

    @Test
    void retriesInFreshBrowserAndSucceeds() {
        var first = failingBrowser("no such element: realm");
        var second = workingBrowser();
        var browsers = new ArrayList<>(List.of(first, second));

        try (var flow = new TestFlow(config(2), browsers)) {
            var result = flow.initialize(SIGN_IN_URL, List.of());
            assertThat(result.result()).isEqualTo("parsed");
        }
        verify(first).close();
        assertThat(browsers).isEmpty();
    }

    @Test
    void failedAttemptLeavesNoTrafficInAuthenticationLog() {
        // every browser has its own request ids
        var browsers = new ArrayList<>(List.of(workingBrowser("1.1"), workingBrowser("2.1")));
        var parseCalls = new AtomicInteger();

        try (var flow = new TestFlow(config(2), browsers) {
            @Override
            protected String parse(RequestDataWithBody request) {
                if (parseCalls.incrementAndGet() == 1) {
                    throw new RuntimeException("unrecognized request");
                }
                return "parsed";
            }
        }) {
            flow.initialize(SIGN_IN_URL, List.of());
            assertThat(flow.getAuthenticationLog().getTraffic())
                    .singleElement()
                    .satisfies(t -> assertThat(t.context()).isEqualTo(BrowserAuthenticationFlow.IDP_INIT_CONTEXT));
        }
        assertThat(parseCalls).hasValue(2);
    }

    @Test
    void throwsLastFailureWithPreviousAsSuppressedWhenRetriesExhausted() {
        var browsers = new ArrayList<>(List.of(failingBrowser("attempt 1"), failingBrowser("attempt 2"), failingBrowser("attempt 3")));

        try (var flow = new TestFlow(config(2), browsers)) {
            assertThatThrownBy(() -> flow.initialize(SIGN_IN_URL, List.of()))
                    .hasMessage("attempt 3")
                    .satisfies(e -> assertThat(e.getSuppressed()).extracting(Throwable::getMessage).containsExactly("attempt 1", "attempt 2"));
        }
        assertThat(browsers).isEmpty();
    }

    @Test
    void noRetryWhenRetriesDisabled() {
        var browsers = new ArrayList<>(List.of(failingBrowser("attempt 1"), workingBrowser()));

        try (var flow = new TestFlow(config(0), browsers)) {
            assertThatThrownBy(() -> flow.initialize(SIGN_IN_URL, List.of())).hasMessage("attempt 1");
        }
        assertThat(browsers).hasSize(1);
    }
}
