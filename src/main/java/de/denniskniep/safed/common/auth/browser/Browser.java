package de.denniskniep.safed.common.auth.browser;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import de.denniskniep.safed.common.auth.browser.bidi.*;
import de.denniskniep.safed.common.auth.browser.selenium.SeleniumAction;
import de.denniskniep.safed.common.error.LazyMetadata;
import de.denniskniep.safed.common.utils.KeyProvider;
import de.denniskniep.safed.common.scans.Page;
import de.denniskniep.safed.common.error.RuntimeExceptionWithMetadata;
import de.denniskniep.safed.common.utils.UrlUtils;
import org.apache.commons.lang3.StringUtils;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.NoSuchWindowException;
import org.openqa.selenium.OutputType;
import org.openqa.selenium.TakesScreenshot;
import org.openqa.selenium.TimeoutException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WindowType;
import org.openqa.selenium.bidi.HasBiDi;
import org.openqa.selenium.chrome.ChromeDriver;
import org.openqa.selenium.chrome.ChromeDriverService;
import org.openqa.selenium.chrome.ChromeOptions;
import org.openqa.selenium.chromium.ChromiumDriverLogLevel;
import org.openqa.selenium.devtools.HasDevTools;
import org.openqa.selenium.support.ui.ExpectedCondition;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import java.awt.Image;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;

public class Browser implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(Browser.class);

    private static final Set<Integer> REDIRECT_STATUS_CODES = Set.of(301, 302, 303, 307, 308);

    private static final String FORM_INIT = """
        function exec(method, path, params) {
  
          if(document == null){
            throw new Error("document is null!");
          }
          if(document.body == null){
            throw new Error("document.body is null!");
          }

          const form = document.createElement('form');
          if(form == null){
            throw new Error("form could not be created!");
          }
          form.method = method;
          form.action = path;
 
          for (var key of Object.keys(params)){
            const input = document.createElement('input');
             if(form == null){
                throw new Error("input could not be created!");
             }
            input.type="hidden";
            input.id=key;
            input.name=key;
            input.value=params[key];
            form.appendChild(input);
          }

          document.body.appendChild(form);
          form.submit();
        }
        exec("%s","%s", %s)
    """;

    private final WebDriver driver;
    private final BrowserConfig config;
    private final ByteArrayOutputStream chromeLogs = new ByteArrayOutputStream();

    private final Path tmpProfileDir;

    private final ChromeDriverService service;

    public static Browser create(){
        return create(new BrowserConfig());
    }

    public static Browser create(BrowserConfig config){
        Exception lastException = null;
        int i;
        for (i = 1; i < 4; i++) {
            try {
                // ToDo: Investigate why this occasionally fail and remove the retry logic
                LOG.debug("Starting Browser (attempt #{})", i);
                return new Browser(config);
            }catch (Exception e){
                lastException = e;
                LOG.debug(e.getMessage(), e);
                try {
                    Thread.sleep(200);
                } catch (InterruptedException ex) {
                    throw new RuntimeException(ex);
                }
            }
        }
        throw new RuntimeException("Failed to create Browser even after " + i + " attempts! " + lastException.getMessage(), lastException);
    }

    private Browser(BrowserConfig config) {
        try{
            this.config = config;

            // unique, empty profile per run
            try {
                tmpProfileDir = Files.createTempDirectory("chrome-selenium-profile-");
            } catch (IOException e) {
                throw new RuntimeException("Can not create temp chrome profile dir", e);
            }

            BrowserExtension browserExtension = new BrowserExtension(config.getExtraHeaders());

            ChromeOptions options = new ChromeOptions();
            options.addArguments("--headless=new");
            //options.addArguments("--auto-open-devtools-for-tabs");
            options.addArguments("--user-data-dir=" + tmpProfileDir.toAbsolutePath());
            options.addArguments("--window-size=1920,1080");
            options.addArguments("--disable-gpu");
            options.addArguments("--disable-dev-shm-usage");
            options.addEncodedExtensions(browserExtension.createExtensionZipEncoded());
            options.enableBiDi();

            if (config.isIgnoreSslErrors()) {
                options.addArguments("--ignore-certificate-errors");
                options.setAcceptInsecureCerts(true);
            }

            if (config.hasCertConfig()) {
                configureCerts(config, options);
            }

            if(config.getHostResolverRules() != null && !config.getHostResolverRules().isEmpty()){
                options.addArguments("--host-resolver-rules="+ asHostResolverArgs(config.getHostResolverRules()));
            }

            this.service = new ChromeDriverService.Builder()
                    .withEnvironment(Map.of("HOME", tmpProfileDir.toAbsolutePath().toString()))
                    .withLogLevel(config.isDebug() ? ChromiumDriverLogLevel.DEBUG : ChromiumDriverLogLevel.WARNING)
                    .withVerbose(config.isDebug())
                    .withLogOutput(chromeLogs)
                    .build();

            driver = new ChromeDriver(service, options);
            // no implicit wait: SeleniumActions wait explicitly (see ElementActionBase), an implicit wait would only delay their polling
            driver.manage().timeouts().implicitlyWait(Duration.ZERO);
            driver.manage().timeouts().pageLoadTimeout(Duration.ofSeconds(config.getPageLoadTimeoutInSeconds()));

            browserExtension.checkExtensionLoaded(driver);

            driver.switchTo().newWindow(WindowType.TAB);
        }catch (Exception e){
            throw new RuntimeExceptionWithMetadata("Starting Browser failed! " + e.getMessage(), e, LazyMetadata.list(
                LazyMetadata.ofOne(LazyMetadata.BROWSER_LOGS, () -> chromeLogs.toString())
            ));
        }
    }

    private String asHostResolverArgs(Map<String, String> hostResolverRules) {
        return hostResolverRules
                .entrySet()
                .stream()
                .map(entry -> "MAP " + entry.getKey() + " " + entry.getValue()).collect(Collectors.joining(","));
    }

    // https://chromium.googlesource.com/chromium/src.git/+/master/docs/linux/cert_management.md
    // mTLS config does not work with snap installed chromium ($HOME/.pki does not work - Home envvar is not used)
    private void configureCerts(BrowserConfig config, ChromeOptions options) {
        try {
            // Initialize NSS database in profile directory
            Path nssDbDir = tmpProfileDir.resolve(".pki/nssdb");
            Files.createDirectories(nssDbDir);
            runCommand("certutil", "-N", "-d", "sql:" + nssDbDir.toAbsolutePath(), "--empty-password");

            LOG.debug("NSS database location: {}", nssDbDir.toAbsolutePath());

            if(config.hasMtlsConfig()){
                Path certPath = Path.of(this.config.getClientCertX509CertPemFilePath());
                Path keyPath = Path.of(this.config.getClientCertPrivateKeyPemFilePath());
                Path pkcs12Path = tmpProfileDir.resolve("client.p12");

                LOG.debug("Configured mTLS cert {} with key {}", certPath.toAbsolutePath(), keyPath.toAbsolutePath());

                // Create PKCS12 store
                runCommand("openssl", "pkcs12", "-export",
                        "-in", certPath.toAbsolutePath().toString(),
                        "-inkey", keyPath.toAbsolutePath().toString(),
                        "-out", pkcs12Path.toAbsolutePath().toString(),
                        "-passout", "pass:supersecure");

                // Import PKCS12 into NSS database
                runCommand("pk12util",
                        "-i", pkcs12Path.toAbsolutePath().toString(),
                        "-d", "sql:" + nssDbDir.toAbsolutePath(),
                        "-W", "supersecure");

                // Autoselect cert
                options.setExperimentalOption("prefs", Map.of(
                    "profile.managed_auto_select_certificate_for_urls", List.of("{\"pattern\":\"*\",\"filter\":{}}")
                ));
            }

            int i = 0;
            var trustedCAs = config.getTrustedRootCa() == null ?  new ArrayList<String>():  config.getTrustedRootCa();
            for (var rootCa : trustedCAs){
                Path rootCaPath = Path.of(rootCa).toAbsolutePath();
                LOG.debug("Configured Trusted root CA from: {}", rootCaPath);

                List<String> certs = KeyProvider.certsFromPemBundle(rootCaPath);
                LOG.debug("Found {} certificate(s) in bundle: {}", certs.size(), rootCaPath);

                for (String certPem : certs) {
                    Path tmpCert = Files.createTempFile(tmpProfileDir, "trusted-ca-", ".pem");
                    try {
                        Files.writeString(tmpCert, certPem);
                        // trust a root CA certificate for issuing SSL server certificates
                        runCommand("certutil",
                                "-d", "sql:" + nssDbDir.toAbsolutePath(),
                                "-A",
                                "-t", "C,,",
                                "-n", "trusted-root-ca-" + i++,
                                "-i", tmpCert.toAbsolutePath().toString());
                    } finally {
                        Files.deleteIfExists(tmpCert);
                    }
                }
            }

        } catch (IOException | InterruptedException e) {
            throw new RuntimeException("Failed to configure mTLS for browser", e);
        }
    }

    private static void runCommand(String... command) throws IOException, InterruptedException {
        requireCommand(command[0]);

        File outFile = File.createTempFile("proc", ".txt");

        try {
            ProcessBuilder pb = new ProcessBuilder(command);
            pb.redirectOutput(outFile);
            pb.redirectError(outFile);

            Process process = pb.start();
            int exitCode = process.waitFor();

            if (exitCode != 0) {
                String output = Files.readString(outFile.toPath());
                throw new RuntimeException(
                        "Failed to execute '" + command[0] + "' (command returned exit code: " + exitCode + ")\n" + output
                );
            }
        } finally {
            outFile.delete();
        }
    }

    private static void requireCommand(String command) {
        try {
            Process process = new ProcessBuilder("which", command)
                    .redirectErrorStream(true)
                    .start();
            int exitCode = process.waitFor();
            if (exitCode != 0) {
                throw new RuntimeException("Required command '" + command + "' is not available on this system.");
            }
        } catch (IOException | InterruptedException e) {
            throw new RuntimeException("Failed to check availability of command '" + command + "'", e);
        }
    }

    private JavascriptExecutor getDriverAsJavascriptExecutor(){
        if (!(driver instanceof JavascriptExecutor)) {
            throw new RuntimeException("WebDriver instance must implement JavascriptExecutor");
        }
        return (JavascriptExecutor)driver;
    }

    private HasDevTools getDriverWithDevTools(){
        if (!(driver instanceof HasDevTools)) {
            throw new RuntimeException("WebDriver instance must implement HasDevTools");
        }
        return (HasDevTools)driver;
    }

    private HasBiDi getDriverWithBiDi(){
        if (!(driver instanceof HasBiDi)) {
            throw new RuntimeException("WebDriver instance must implement HasBiDi");
        }
        return (HasBiDi)driver;
    }

    private TakesScreenshot getScreenshotDriver(){
        if (!(driver instanceof TakesScreenshot)) {
            throw new RuntimeException("WebDriver instance must implement TakesScreenshot");
        }
        return (TakesScreenshot)driver;
    }

    public Page execute(HttpRequest httpRequest){
        return execute(httpRequest, r -> StringUtils.equalsIgnoreCase(r.getMethod(), httpRequest.method()) && UrlUtils.laxEquals(r.getUrl(), httpRequest.url()));
    }

    public Page execute(HttpRequest httpRequest, Predicate<RequestDataWithBody> captureRequestCondition){
        return execute(httpRequest, captureRequestCondition, new ArrayList<>(), true);
    }

    /**
     * @param settleCapturedPage wait until the page has settled before it is captured. Only needed if the captured page
     *                           is evaluated (compared with the baseline); e.g. during sign-in initialization only the
     *                           captured request to the IdP is used, so the wait would only cost time
     */
    public Page execute(HttpRequest httpRequest, Predicate<RequestDataWithBody> captureRequestCondition, List<SeleniumAction> seleniumActions, boolean settleCapturedPage){
        final AuthenticationLog authLog = new AuthenticationLog();

        ReachabilityChecker.check(httpRequest.url(), Long.valueOf(config.getPageLoadTimeoutInSeconds()).intValue(), config.getHostResolverRules());

        var errorMetadataCollectors = LazyMetadata.list(
            LazyMetadata.ofOne(LazyMetadata.TITLE, () -> driver.getTitle()),
            LazyMetadata.ofOne(LazyMetadata.CURRENT_URL, () -> driver.getCurrentUrl()),
            LazyMetadata.ofList(LazyMetadata.TRAFFIC_LOG, () -> authLog.getTraffic().stream().map(RequestResponse::asShortLog).toList()),
            LazyMetadata.ofOne(LazyMetadata.BROWSER_LOGS, () -> chromeLogs.toString()),
            LazyMetadata.ofOne(LazyMetadata.VISIBLE_TEXT, () -> driver.findElement(By.tagName("body")).getText()),
            LazyMetadata.ofOne(LazyMetadata.SCREENSHOT, () -> "data:image/jpeg;base64,"+ takeScreenshot())
        );

        try(var network = new Network(driver)) {
            RequestResponseLogHandler requestResponseLogHandler = new RequestResponseLogHandler(authLog);
            network.onResponseCompleted(requestResponseLogHandler);

            if (StringUtils.equalsIgnoreCase("GET", httpRequest.method())) {
                driver.get(httpRequest.url());
            } else {
                String bodyParams;
                try {
                    bodyParams = new ObjectMapper().writeValueAsString(httpRequest.body());
                } catch (JsonProcessingException e) {
                    throw new RuntimeException(e);
                }
                var js = String.format(FORM_INIT, httpRequest.method(), httpRequest.url(), bodyParams);
                getDriverAsJavascriptExecutor().executeScript(js);
            }
            var timeout = Duration.ofSeconds(config.getPageLoadTimeoutInSeconds());
            var pollingEvery = Duration.ofMillis(500);

            waitForLastRequestProcessed(authLog);
            waitForPageLoaded();

            if(StringUtils.equalsIgnoreCase("Privacy error", driver.getTitle())) {
                throw new RuntimeExceptionWithMetadata(errorMetadataCollectors);
            }

            if(!seleniumActions.isEmpty()){
                var i=0;
                for(var seleniumAction : seleniumActions){
                    // SPAs render their forms after the document is loaded
                    waitForPageSettled();
                    try{
                        seleniumAction.execute(driver);
                    }catch(Exception e){
                        throw new  RuntimeException("Error during SeleniumAction["+i+"] execution: " + e.getMessage(), e);
                    }

                    waitForLastRequestProcessed(authLog);
                    waitForPageLoaded();
                    i++;
                }
            }

            WebDriverWait wait = new WebDriverWait(driver, timeout, pollingEvery);
            try{
                wait.until(webDriver -> authLog.find(t -> captureRequestCondition.test(t.getRequest())).isPresent());
            }catch(TimeoutException e){
                throw new RuntimeExceptionWithMetadata("Timeout waiting for captured request!", e, errorMetadataCollectors);
            }

            switchToOpenWindowIfCurrentClosed();
            if (settleCapturedPage) {
                // the page content is evaluated (baseline vs. scan), therefore wait until a SPA finished rendering
                waitForPageSettled();
                switchToOpenWindowIfCurrentClosed();
            }
            var cookies = driver.manage().getCookies();
            var visibleText = driver.findElement(By.tagName("body")).getText();

            var base64Screenshot = takeScreenshot();


            var capturedRequest = authLog.find(t -> captureRequestCondition.test(t.getRequest()));
            errorMetadataCollectors.add(LazyMetadata.ofOne(LazyMetadata.CAPTURED_REQUEST_URL, () -> capturedRequest.isPresent() ? capturedRequest.get().getRequest().getUrl() : "" ));
            if(capturedRequest.isEmpty()) {
                throw new RuntimeExceptionWithMetadata("No captured request found!", errorMetadataCollectors);
            }

            var capturedResponse = authLog.findStartingAt(capturedRequest.get().getRequest().getRequestId(), t -> noRedirect(t) && isDocument(t));
            if(capturedResponse.isEmpty()) {
                throw new RuntimeExceptionWithMetadata("Can not find first non redirect Response after captured request!", errorMetadataCollectors);
            }

            return new Page(driver.getCurrentUrl(), driver.getTitle(), driver.getPageSource(), visibleText.toString(), base64Screenshot.toString(), cookies, authLog, capturedRequest.get().getRequest(), capturedResponse.get().getResponse());
        }catch (Exception e){
            var additionalErrorInfo = "";

            try{
                if(isCurrentWindowClosed()){
                    additionalErrorInfo += " CurrentWindow is closed!";
                }
            }catch(Exception x){
                // attempt to enrich err msg failed!
                e.addSuppressed(x);
            }

            try{
                if(StringUtils.equalsIgnoreCase("Privacy error", driver.getTitle())) {
                    additionalErrorInfo += " Privacy error " + getPrivacyErrorDetails() + ";";
                }
            }catch(Exception x){
                // attempt to enrich err msg failed!
                e.addSuppressed(x);
            }

            try{
                String currentUrl = driver.getCurrentUrl();
                Optional<RequestResponse> requestResponse = authLog.find(r -> StringUtils.equalsIgnoreCase(r.getRequest().getUrl(), currentUrl));
                if(requestResponse.isPresent() && requestResponse.get().getResponse().getStatus() > 399) {
                    additionalErrorInfo += " returned error code "+requestResponse.get().getResponse().getStatus() + ";";
                }
            }catch(Exception x){
                // attempt to enrich err msg failed!
                e.addSuppressed(x);
            }

            throw new RuntimeExceptionWithMetadata("Loading Page failed! " + e.getMessage() + additionalErrorInfo, e, errorMetadataCollectors);
        }
    }

    private String getPrivacyErrorDetails(){
        try {
            Object errorCode = getDriverAsJavascriptExecutor().executeScript(
                    "var el = document.querySelector('.error-code'); return el ? el.innerText : null;");
            if (errorCode != null && !errorCode.toString().isBlank()) {
                return errorCode.toString();
            }
        } catch (Exception ignored) {}
        return "";
    }

    private String takeScreenshot()  {
        try{
            String base64Original = getScreenshotDriver().getScreenshotAs(OutputType.BASE64);

            // Step 2: Decode Base64 → byte[] → BufferedImage
            byte[] imageBytes = Base64.getDecoder().decode(base64Original);
            BufferedImage original = ImageIO.read(new ByteArrayInputStream(imageBytes));

            // Step 3: Scale down
            Image scaled = original.getScaledInstance(640, 480, Image.SCALE_SMOOTH);
            BufferedImage output = new BufferedImage(640, 480, BufferedImage.TYPE_INT_RGB);
            output.getGraphics().drawImage(scaled, 0, 0, null);

            // Step 4: BufferedImage → JPEG bytes → Base64
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(0.35f);
            writer.setOutput(ImageIO.createImageOutputStream(baos));
            writer.write(null, new IIOImage(output, null, null), param);
            writer.dispose();

            // Step 5: Encode Base64
            return Base64.getEncoder().encodeToString(baos.toByteArray());
        }catch (Exception e){
            LOG.error("Error during Screenshot creation!",e);
            return null;
        }
    }

    // package-private for testing
    static boolean noRedirect(RequestResponse r) {
        // Only real redirects are skipped; e.g. 304 (Not Modified) is a cache revalidation of the final page
        final int status = r.getResponse().getStatus();
        final boolean isNoRedirectCode = !REDIRECT_STATUS_CODES.contains(status);
        if (isNoRedirectCode) {
            LOG.debug("handled statusCode={} as no redirect", status);
        }
        else {
            LOG.debug("handled statusCode={} as a redirect", status);
        }
        return isNoRedirectCode;
    }

    private boolean isDocument(RequestResponse l) {
        var allowedResourceTypes = List.of("Document");
        return allowedResourceTypes.stream().anyMatch(t -> StringUtils.equalsIgnoreCase(l.getRequest().getResourceType(), t));
    }

    private void waitForLastRequestProcessed(AuthenticationLog authenticationLog) {
        while (true) {
            RequestResponse lastRequest = null;
            if(!authenticationLog.getTraffic().isEmpty()){
                lastRequest = authenticationLog.getTraffic().getLast();
            }

            if(lastRequest != null && lastRequest.completedSince().toMillis() > 1000 ) {
                break;
            }
            LOG.debug("Wait for pending requests...");
            // ToDo: Detect endless loop!
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
        }
    }

    private void waitForPageLoaded() {
        var timeout = Duration.ofSeconds(config.getPageLoadTimeoutInSeconds());
        var pollingEvery = Duration.ofMillis(500);

        WebDriverWait wait = new WebDriverWait(driver, timeout, pollingEvery);

        // Wait for document ready state to be complete
        wait.until(documentReadyStateComplete());
    }

    private ExpectedCondition<Boolean> documentReadyStateComplete() {
        return driver -> {
            if (driver instanceof JavascriptExecutor) {
                try {
                    String readyState = (String) ((JavascriptExecutor) driver).executeScript("return document.readyState");
                    return "complete".equals(readyState);
                } catch (NoSuchWindowException e) {
                    // current window was closed while loading (e.g. popup closes itself after login), retry on remaining window
                    switchToOpenWindowIfCurrentClosed();
                    return false;
                }
            }
            return true;
        };
    }

    private void waitForPageSettled() {
        var waiter = new PageSettleWaiter(Duration.ofMillis(config.getPageSettleTimeInMs()), Duration.ofSeconds(config.getPageSettleMaxWaitInSeconds()));
        var start = System.currentTimeMillis();
        boolean settled = waiter.waitUntilSettled(this::readVisibleTextForSettleCheck);
        if (config.getPageSettleTimeInMs() > 0 && LOG.isDebugEnabled()) {
            String url;
            try {
                url = driver.getCurrentUrl();
            } catch (Exception e) {
                url = "<unknown>";
            }
            LOG.debug("Page {} after {}ms, current url: {}", settled ? "settled" : "did not settle", System.currentTimeMillis() - start, url);
        }
    }

    private String readVisibleTextForSettleCheck() {
        try {
            Object text = getDriverAsJavascriptExecutor().executeScript("return document.body ? document.body.innerText : null;");
            return text == null ? null : text.toString();
        } catch (NoSuchWindowException e) {
            // e.g. popup closed itself after login
            switchToOpenWindowIfCurrentClosed();
            throw e;
        }
    }

    private boolean isCurrentWindowClosed(){
        final List<String> handles = new ArrayList<>(driver.getWindowHandles());
        String current;
        try {
            current = driver.getWindowHandle();
        } catch (NoSuchWindowException e) {
            current = null;
        }

        return current == null || !handles.contains(current);
    }

    // A window selected via SwitchToWindowSelector (e.g. a login popup) can close itself.
    // In that case the driver points to a closed window, so switch to the most recently opened remaining window.
    private void switchToOpenWindowIfCurrentClosed() {
        if (!isCurrentWindowClosed()) {
            return;
        }

        final List<String> handles = new ArrayList<>(driver.getWindowHandles());
        if (handles.isEmpty()) {
            throw new RuntimeException("Current window was closed and no other window is open");
        }

        driver.switchTo().window(handles.getLast());
        LOG.debug("Current window was closed, switched to window index {} of {} windows, current url: {}", handles.size() - 1, handles.size(), driver.getCurrentUrl());
    }

    @Override
    public void close() {
        try {
            runCommand("pkill", "-f", "user-data-dir=" + tmpProfileDir.toAbsolutePath());
        } catch (Exception e) {
            LOG.warn("Killing process for fast shutdown did not work.", e);
        }
        if (driver != null) {
            driver.quit();
        }
    }
}
