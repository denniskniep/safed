package de.denniskniep.safed;

import de.denniskniep.safed.common.auth.browser.BrowserAuthenticationFlow;
import de.denniskniep.safed.common.config.FederationAppConfig;
import de.denniskniep.safed.common.scans.Page;
import de.denniskniep.safed.oidc.auth.browser.OidcBrowserAuthenticationFlow;
import de.denniskniep.safed.oidc.config.OidcAppConfig;
import de.denniskniep.safed.oidc.config.OidcConfig;
import de.denniskniep.safed.saml.auth.browser.SamlBrowserAuthenticationFlow;
import de.denniskniep.safed.saml.auth.browser.SamlSsoInitiatedBrowserAuthenticationFlow;
import de.denniskniep.safed.saml.config.SamlAppConfig;
import de.denniskniep.safed.saml.config.SamlConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs only the sign-in of a configured client: open the sign-in-url, execute the
 * sign-in-selenium-actions and wait for the request to the IdP. No SAML response / token is sent, no scanner runs.
 * <p>
 * Run e.g. 'mvn test -Dtest=SignInSeleniumActionsTest -Dspring.profiles.active=local -Dsafed.client=app6'.
 * Skipped if safed.client is not set.
 */
@EnabledIfSystemProperty(named = "safed.client", matches = ".+")
@SpringBootTest(classes = SignInSeleniumActionsTest.Config.class, webEnvironment = SpringBootTest.WebEnvironment.NONE)
class SignInSeleniumActionsTest {

    private static final Logger LOG = LoggerFactory.getLogger(SignInSeleniumActionsTest.class);
    private static final Path SCREENSHOT_DIR = Path.of("target", "selenium-actions");

    // only binds the client configuration, the application itself (SafedCli, web server) is not started
    @Configuration
    @EnableConfigurationProperties({SamlConfig.class, OidcConfig.class})
    static class Config {
    }

    @Autowired
    private SamlConfig samlConfig;

    @Autowired
    private OidcConfig oidcConfig;

    @Autowired
    private Environment environment;

    @Test
    void signInSeleniumActionsLeadToIdpRequest() throws IOException {
        String client = System.getProperty("safed.client");
        FederationAppConfig config = findClient(client);
        assertThat(config.getSignInSeleniumActions()).as("sign-in-selenium-actions of client '%s'", client).isNotEmpty();

        // report the first failure immediately instead of hiding it behind a retry
        config.setSignInRetries(0);

        try (var flow = createFlow(config)) {
            var result = flow.initialize(config.getSignInUrl(), config.getSignInSeleniumActions());
            saveScreenshot(client, result.page());
            assertThat(result.result()).isNotNull();
            LOG.info("Selenium actions of '{}' succeeded, request to IdP: {}", client, result.page().capturedHttpRequest().getUrl());
        } catch (RuntimeException e) {
            saveScreenshot(client, Page.from(config.getSignInUrl().toString(), e));
            throw e;
        }
    }

    private FederationAppConfig findClient(String client) {
        FederationAppConfig config = samlConfig.getClient(client);
        if (config == null) {
            config = oidcConfig.getClient(client);
        }
        assertThat(config)
                .withFailMessage("No SAML or OIDC client '%s' configured, active profiles: %s (set with -Dspring.profiles.active)",
                        client, Arrays.toString(environment.getActiveProfiles()))
                .isNotNull();
        return config;
    }

    private static BrowserAuthenticationFlow<?> createFlow(FederationAppConfig config) {
        return switch (config) {
            case SamlAppConfig saml when saml.isIdpInitiatedSso() ->
                    new SamlSsoInitiatedBrowserAuthenticationFlow(saml.getSignInUrl(), saml.getRedirectUrl(), saml.getBrowserConfig());
            case SamlAppConfig saml -> new SamlBrowserAuthenticationFlow(saml.getIssuerEndpointUrl(), saml.getBrowserConfig());
            case OidcAppConfig oidc -> new OidcBrowserAuthenticationFlow(oidc.getIssuerEndpointUrl(), oidc.getBrowserConfig());
            default -> throw new IllegalArgumentException("Unsupported client type: " + config.getClass().getSimpleName());
        };
    }

    private static void saveScreenshot(String client, Page page) throws IOException {
        if (page.base64Screenshot() == null) {
            return;
        }
        Files.createDirectories(SCREENSHOT_DIR);
        Path file = SCREENSHOT_DIR.resolve(client + ".jpg");
        Files.write(file, Base64.getDecoder().decode(page.base64Screenshot()));
        LOG.info("Screenshot: {}", file.toAbsolutePath());
    }
}
