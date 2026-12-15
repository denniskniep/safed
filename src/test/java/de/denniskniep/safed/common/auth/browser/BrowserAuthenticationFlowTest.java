package de.denniskniep.safed.common.auth.browser;

import de.denniskniep.safed.common.auth.browser.bidi.RequestDataWithBody;
import de.denniskniep.safed.common.scans.Page;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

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

    private static Page page() {
        var request = mock(RequestDataWithBody.class);
        when(request.getRequestId()).thenReturn("1");
        return new Page("u", "t", "", "", "", Set.of(), new AuthenticationLog(), request, null);
    }

    private static Browser failingBrowser(String message) {
        var browser = mock(Browser.class);
        when(browser.execute(any(), any(), any(), eq(false))).thenThrow(new RuntimeException(message));
        return browser;
    }

    private static Browser workingBrowser() {
        var browser = mock(Browser.class);
        var page = page();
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
