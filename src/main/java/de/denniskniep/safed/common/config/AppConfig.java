package de.denniskniep.safed.common.config;

import com.fasterxml.jackson.annotation.JsonIgnore;
import de.denniskniep.safed.common.auth.browser.BrowserConfig;
import de.denniskniep.safed.common.auth.browser.PageSettleWaiter;

import java.util.List;
import java.util.Map;

public abstract class AppConfig {
    private String clientCertPrivateKeyPemFilePath;
    private String clientCertX509CertPemFilePath;
    private List<String> trustedRootCa;
    private boolean ignoreSslErrors;

    private Map<String, String> extraHeaders;
    private Map<String, String> hostResolverRules;

    private List<String> scanners;
    private List<String> verificationStrategies;

    private long pageLoadTimeoutInSeconds = 60;

    // the page counts as settled once its visible text did not change for this time (0 disables the settle wait)
    private long pageSettleTimeInMs = PageSettleWaiter.DEFAULT_SETTLE_TIME_IN_MS;
    // upper bound for the settle wait, e.g. for pages with tickers or animations that never settle
    private long pageSettleMaxWaitInSeconds = PageSettleWaiter.DEFAULT_MAX_WAIT_IN_SECONDS;
    // retries of the sign-in initialization (open sign-in url, run sign-in-selenium-actions, wait for the request to the IdP)
    private int signInRetries = BrowserConfig.DEFAULT_SIGN_IN_RETRIES;

    public List<String> getVerificationStrategies() {
        return verificationStrategies;
    }

    public void setVerificationStrategies(List<String> verificationStrategies) {
        this.verificationStrategies = verificationStrategies;
    }

    public List<String> getScanners() {
        return scanners;
    }

    public void setScanners(List<String> scanners) {
        this.scanners = scanners;
    }

    public abstract AppConfig deepCopy();

    public String getClientCertPrivateKeyPemFilePath() {
        return clientCertPrivateKeyPemFilePath;
    }

    public void setClientCertPrivateKeyPemFilePath(String clientCertPrivateKeyPemFilePath) {
        this.clientCertPrivateKeyPemFilePath = clientCertPrivateKeyPemFilePath;
    }

    public String getClientCertX509CertPemFilePath() {
        return clientCertX509CertPemFilePath;
    }

    public void setClientCertX509CertPemFilePath(String clientCertX509CertPemFilePath) {
        this.clientCertX509CertPemFilePath = clientCertX509CertPemFilePath;
    }

    public boolean isIgnoreSslErrors() {
        return ignoreSslErrors;
    }

    public void setIgnoreSslErrors(boolean ignoreSslErrors) {
        this.ignoreSslErrors = ignoreSslErrors;
    }

    public List<String> getTrustedRootCa() {
        return trustedRootCa;
    }

    public void setTrustedRootCa(List<String> trustedRootCa) {
        this.trustedRootCa = trustedRootCa;
    }

    public Map<String, String> getExtraHeaders() {
        return extraHeaders;
    }

    public void setExtraHeaders(Map<String, String> extraHeaders) {
        this.extraHeaders = extraHeaders;
    }

    public Map<String, String> getHostResolverRules() {
        return hostResolverRules;
    }

    public void setHostResolverRules(Map<String, String> hostResolverRules) {
        this.hostResolverRules = hostResolverRules;
    }

    public long getPageLoadTimeoutInSeconds() {
        return pageLoadTimeoutInSeconds;
    }

    public void setPageLoadTimeoutInSeconds(long pageLoadTimeoutInSeconds) {
        this.pageLoadTimeoutInSeconds = pageLoadTimeoutInSeconds;
    }

    public long getPageSettleTimeInMs() {
        return pageSettleTimeInMs;
    }

    public void setPageSettleTimeInMs(long pageSettleTimeInMs) {
        this.pageSettleTimeInMs = pageSettleTimeInMs;
    }

    public long getPageSettleMaxWaitInSeconds() {
        return pageSettleMaxWaitInSeconds;
    }

    public void setPageSettleMaxWaitInSeconds(long pageSettleMaxWaitInSeconds) {
        this.pageSettleMaxWaitInSeconds = pageSettleMaxWaitInSeconds;
    }

    public int getSignInRetries() {
        return signInRetries;
    }

    public void setSignInRetries(int signInRetries) {
        this.signInRetries = signInRetries;
    }

    @JsonIgnore
    public BrowserConfig getBrowserConfig() {
        var browserConfig = new BrowserConfig();
        browserConfig.setClientCert(this.getClientCertX509CertPemFilePath(), this.getClientCertPrivateKeyPemFilePath());
        browserConfig.setIgnoreSslErrors(this.isIgnoreSslErrors());
        browserConfig.setTrustedRootCa(this.getTrustedRootCa());
        browserConfig.setExtraHeaders(this.getExtraHeaders());
        browserConfig.setHostResolverRules(this.getHostResolverRules());
        browserConfig.setPageLoadTimeoutInSeconds(this.getPageLoadTimeoutInSeconds());
        browserConfig.setPageSettleTimeInMs(this.getPageSettleTimeInMs());
        browserConfig.setPageSettleMaxWaitInSeconds(this.getPageSettleMaxWaitInSeconds());
        browserConfig.setSignInRetries(this.getSignInRetries());
        return browserConfig;
    }
}

