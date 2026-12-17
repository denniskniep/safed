package de.denniskniep.safed.common.auth.browser;

import de.denniskniep.safed.common.auth.browser.bidi.RequestDataWithBody;
import de.denniskniep.safed.common.auth.browser.selenium.SeleniumAction;
import de.denniskniep.safed.common.scans.Page;
import de.denniskniep.safed.common.utils.UrlUtils;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

public abstract class BrowserAuthenticationFlow<T> implements AutoCloseable  {

    public static final String IDP_INIT_CONTEXT = "IdpInit";
    public static final String IDP_RESPONSE_CONTEXT = "IdpResponse";
    protected final AuthenticationLog authenticationLog;
    private final BrowserConfig browserConfig;
    private final Function<BrowserConfig, Browser> browserFactory;
    private Browser browser;

    private static final Logger LOG = LoggerFactory.getLogger(BrowserAuthenticationFlow.class);

    protected BrowserAuthenticationFlow(BrowserConfig browserConfig) {
        this(browserConfig, Browser::create);
    }

    // package-private for testing
    BrowserAuthenticationFlow(BrowserConfig browserConfig, Function<BrowserConfig, Browser> browserFactory) {
        this.browserConfig = browserConfig;
        this.browserFactory = browserFactory;
        this.browser = browserFactory.apply(browserConfig);
        this.authenticationLog = new AuthenticationLog();
    }

    // Phase 1 is the same for every scanner and nothing manipulated is sent to the target yet, therefore a failure
    // (e.g. slow rendering login page, flaky redirect chain) is retried in a fresh browser.
    public InitializationResult<T> initialize(URL relyingPartySignInUrl, List<SeleniumAction> signInSeleniumActions) {
        int maxAttempts = 1 + Math.max(0, browserConfig.getSignInRetries());
        List<RuntimeException> previousFailures = new ArrayList<>();
        for (int attempt = 1; ; attempt++) {
            try {
                return initializeOnce(relyingPartySignInUrl, signInSeleniumActions);
            } catch (RuntimeException e) {
                if (attempt >= maxAttempts) {
                    previousFailures.forEach(e::addSuppressed);
                    throw e;
                }
                LOG.warn("Sign-in initialization failed (attempt {}/{}), retrying with a fresh browser: {}", attempt, maxAttempts, e.getMessage());
                previousFailures.add(e);
                restartBrowser();
            }
        }
    }

    private void restartBrowser() {
        try {
            browser.close();
        } catch (Exception e) {
            LOG.debug("Closing browser before retry failed: {}", e.getMessage(), e);
        }
        browser = null;
        browser = browserFactory.apply(browserConfig);
    }

    private InitializationResult<T> initializeOnce(URL relyingPartySignInUrl, List<SeleniumAction> signInSeleniumActions) {
        LOG.debug("Start init");
        var httpRequest = new HttpRequest("GET", relyingPartySignInUrl.toString());
        // only the captured request to the IdP is used, the page itself is not evaluated: no settle wait needed
        var page = browser.execute(httpRequest, this::isRequestToIdp, signInSeleniumActions, false);
        // parse before the shared authentication log is changed: if it fails, the retry must not find this attempt's traffic
        var parsed = parse(page.capturedHttpRequest());
        authenticationLog.addAll(IDP_INIT_CONTEXT, page.authenticationLog().getTraffic());
        authenticationLog.clearTrafficAfter(page.capturedHttpRequest().getRequestId());
        LOG.debug("Finished init");
        return new InitializationResult<>(parsed, page);
    }

    protected abstract boolean isRequestToIdp(RequestDataWithBody request);

    protected abstract T parse(RequestDataWithBody request);

    public Page answerWith(HttpRequest httpRequest) {
        LOG.debug("Start answer");
        var page = browser.execute(httpRequest, r -> StringUtils.equalsIgnoreCase(r.getMethod(), httpRequest.method()) && UrlUtils.laxEquals(r.getUrl(), httpRequest.url()));
        authenticationLog.addAll(IDP_RESPONSE_CONTEXT, page.authenticationLog().getTraffic());

        var redirectingBackToIdp = page.authenticationLog().find(t-> isRequestToIdp(t.getRequest()));
        if(redirectingBackToIdp.isPresent()){
            LOG.debug("Redirecting back to Idp...");
        }

        LOG.debug("Finished answer");
        return page;
    }

    public AuthenticationLog getAuthenticationLog() {
        return authenticationLog;
    }

    @Override
    public void close() {
        if (browser != null) {
            browser.close();
        }
    }
}

