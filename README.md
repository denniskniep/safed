## Summary
SAFED (**S**ecurity **A**ssessment for **Fed**erations) is a security testing tool that checks how securely applications handle federated logins via OIDC, OAuth, and SAML. 
It works by intercepting and manipulating federation requests to simulate attacks, then comparing results against a baseline.

## Target Audience
* You are running an IDP (Identity Provider) and want to make sure that all connected applications are federated securely!
* You are developing or using an application and want to make sure that the application can be connected securely to an IDP (e.g. execute it one time or continuously in a CI/CD Pipeline). 
* Maybe more use cases ?!

## How it works
### High level Flow
1. **Baseline Gathering**: Execute 2 successful federation requests to establish normal behavior
2. **Checking Baseline**: Validates that baseline is successful and control test fails
3. **Scanner Execution**: Run all attack scanners that manipulate federation requests
4. **Comparison & Verification**: Compare scanner results against baseline using verification strategies
5. **Report Generation**: Classify results as "VULNERABLE" (attack succeeded) or "OK" (attack blocked)

The assessments are started by CommandLineRunner `src/main/java/de/denniskniep/safed/SafedCli.java`. 
The class `src/main/java/de/denniskniep/safed/common/assessment/Assessment.java` is responsible to orchestrates the assessment.

### Federation Automation (OIDC / SAML)
Selenium-based Chrome automation with BiDi network interception (`src/main/java/de/denniskniep/safed/common/auth/browser/BrowserAuthenticationFlow.java`)
- Uses headless Chrome with isolated profile per run
- BiDi protocol captures network requests/responses
- Phase 1 (Initialize): Captures federation request from IdP
- Phase 2 (Answer): Submits manipulated federation response
- Handle Backchannel requests if required (see `OidcController`)

### Mtls Assessment Flow
Direct browser navigation to the sign-in URL with a client certificate, no federation redirects (`src/main/java/de/denniskniep/safed/mtls/MtlsAssessment.java`)
- Baseline: open sign-in URL with the configured client certificate
- Control scan (`FailMtlsScanner`): rewrite request to `/error` on the same host
- Scanners manipulate the client certificate before connecting, e.g. `NoClientCertScanner`, `InvalidCAScanner`
- SSL errors (`ERR_SSL_PROTOCOL_ERROR`, `ERR_BAD_SSL_CLIENT_AUTH_CERT`, `ERR_SOCKET_NOT_CONNECTED`) count as a blocked result

### Scanner
The scanners allow pluggable manipulation of federation configs, requests, responses, etc.

Scanners can be found here:
- SAML Scanners: `src/main/java/de/denniskniep/safed/saml/scans/scanner/`
- OIDC Scanners: `src/main/java/de/denniskniep/safed/oidc/scans/scanner/`
- Mtls Scanners: `src/main/java/de/denniskniep/safed/mtls/scans/scanner`


### Verification Strategies
Multiple verification strategies determine if an attack succeeded, by comparing baseline results with scan results (`src/main/java/de/denniskniep/safed/common/verifications`)
- `LineDiffVerification` - Compares visible text line-by-line between baseline and scan
- `WordDiffVerification` - Compares visible text word-by-word between baseline and scan
- `TemplateDiffVerification` - Builds a word template from the two baselines (varying words marked as unstable) and checks whether the scan matches it
- `StatusCodeVerification` - Compares the HTTP status code
- `TitleVerification` - Compares the page title
- `CookieVerification` - Compares cookies set on the response
- `UrlVerification` - Compares the final URL and its parts (scheme, host, port, path, query, fragment)

## Webhook
The webhook mechanism allows SAFED to automatically send assessment reports to a configured HTTP endpoint.

### Webhook Configuration
Configure the webhook in your `application.yaml` or environment variables:

#### application.yaml
```yaml
webhook:
  enabled: true
  url: "https://your-webhook-endpoint.com/api/reports"
  authHeaderName: "Authorization"
  authHeaderValue: "Bearer <api-key>"
```

#### Environment Variables

```bash
WEBHOOK_ENABLED=true
WEBHOOK_URL=https://your-webhook-endpoint.com/api/reports
WEBHOOK_AUTHHEADERNAME="Authorization"
WEBHOOK_AUTHHEADERVALUE="Bearer <api-key>"
```

### Webhook Behavior

When enabled, the webhook will:
1. Send a POST request to the configured URL after all assessments are completed
2. Include all reports as JSON in the request body (Content-Type: application/json)
3. Add the authentication header if configured

The webhook sends a JSON array of `Report` objects

### Webhook Example Payload

```json
[
  {
    "clientId": "example-client",
    "durationInMs": 1234,
    "status": "SUCCESS",
    "errors": [],
    "firstScan": { ... },
    "secondScan": { ... },
    "isVulnerableTestScan": { ... },
    "isOkTestScan": { ... },
    "findings": { ... },
    "noFindings": { ... }
  }
]
```

## Scan Status File
SAFED can write the status of all reports (e.g. `OK, VULNERABLE, FAILED`) as a comma-separated list to a file after all assessments are completed.
This is optional: if no file is configured, no scan status file is written. An existing file is overwritten.

#### application.yaml
```yaml
output:
  scanStatusFile: "/tmp/safed-scan-status.txt"
```

#### Environment Variables

```bash
OUTPUT_SCAN_STATUS_FILE=/tmp/safed-scan-status.txt
```

## Configuration

### Using Selenium Actions to initialize the sign-in
All types can be found here: `src/main/java/de/denniskniep/safed/common/auth/browser/selenium`

```yaml
sign-in-selenium-actions:
    - type: "InputTextByName"
      name: "username"
      text: "MyUsername"
    - type: "ClickElementById"
      id: "signin"
    - type: "SwitchToWindowByTitleContaining"
      windowTitle: "Sign in"
      # timeoutInSeconds: "10"   # optional: how long to wait for the window to appear
    - type: "SwitchToWindowByIndex"
      windowIndex: 1
      # timeoutInSeconds: "10"   # optional: how long to wait for the window to appear  
```

Element actions (`ClickElement*`, `InputText*`) wait explicitly until a matching element is displayed and enabled, and use the first such element.
A click that is intercepted (e.g. by a loading overlay) is retried until the timeout. If no element becomes ready in time, the sign-in fails with an error that names the selector.
Set `timeoutInSeconds` on an action to change the wait (default: 30 seconds):

```yaml
sign-in-selenium-actions:
    - type: "InputTextByName"
      name: "realm"
      text: "MyRealm"
      timeoutInSeconds: 60   # optional: how long to wait for the element to be displayed and enabled
```

### Waiting for single page apps and retrying the sign-in
Single page apps keep rendering after the browser reports the page as loaded. SAFED therefore waits until the visible text of the page has not changed for `page-settle-time-in-ms`.
It does this before each selenium action and before it captures the page that is compared with the baseline.
The sign-in (open `sign-in-url`, run `sign-in-selenium-actions`, wait for the request to the IdP) sends nothing manipulated yet. If it fails, SAFED retries it in a fresh browser.

```yaml
page-settle-time-in-ms: 2000          # default 2000; 0 disables the settle wait
page-settle-max-wait-in-seconds: 20   # default 20; upper bound for pages that never settle (tickers, animations)
sign-in-retries: 2                    # default 2; 0 disables the retry
```

## Troubleshooting

| Error | Root Cause                                                                                                                                                                                                           | Potential Solution                                                                                                                                                                                                                                                                         |
|---|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| `FirstScan`/`SecondScan response must always return a non error status code!` | One of the two baseline logins (with valid credentials) returned an HTTP status > 399. The app itself is failing before any scanner runs.                                                                            | Verify the target app is healthy and the configured credentials/config are valid; try reproduce the login manually.                                                                                                                                                                        |
| `Third scan must always be classified as OK!` | The control scan (deliberately failing login) was classified as `VULNERABLE` instead of `OK`. Verification strategies can't distinguish a failed login from a successful one.                                        | Check which `VerificationStrategy` matched and why; adjust `verificationStrategies` in the scanner config.                                                                                                                                                                                 |
| `Fourth scan must always be classified as VULNERABLE!` | The control scan (valid successful login, no manipulation) was classified as `OK` instead of `VULNERABLE`. There's no measurable drift between the baseline and this scan, so real attacks can't be detected either. | Same as above — pick/adjust verification strategies that actually detect a difference for this app.                                                                                                                                                                                        |
| `Privacy error` | Chrome navigated to a TLS/certificate error page (e.g. self-signed or expired cert) instead of the expected page.                                                                                                    | Fix the applications SSL cert                                                                                                                                                                                                                                                              |
| `Timeout waiting for captured request!` | The federation request (SAML or OIDC request) never showed up within `pageLoadTimeoutInSeconds`.                                                                                                                     | Inspect the attached screenshot/traffic log/visible text to see where the app is stuck. Use either a deeplink to start the login or leverage selenium actions|
| `Reachability check failed` | TCP connect to the target host:port failed before the browser even started navigating. For instance unresolved host, connection refused, no route, or connect timeout.                                               | Check DNS, confirm the service is up and listening, check network/firewall/VPN connectivity from where SAFED runs.                                                                                                                                                     |

## Development
### Build & Test
```bash
mvn clean install
```

Tests use TestContainers to spin up the full development environment:
```bash
mvn test
```

Individual test class:
```bash
mvn test -Dtest=AssessmentContainerTests
```

### Adding New Scanners
* Create scanner class extending SamlScanner, OidcScanner or MtlsScanner
* Annotate with @Service
* Override relevant hook methods to manipulate requests/responses

The Scanner is auto-discovered and included in assessments.

### Environment
Execute the following steps to prepare your development environment:

Add to `/etc/hosts`
```
127.0.0.1 keycloak
```

Install Chromium and corresponding Selenium WebDriver
```
./docker/install-chromium.sh
```

Start development environment
```
sudo docker compose -f docker-compose.dev.yaml -f docker-compose.dev-examples.yaml -f docker-compose.dev-apps.yaml up --build
```

### Examples Applications
The example applications are located here: `dev/`.
They are used during development and testing.

You can make a client vulnerable on purpose, by calling an API Endpoint. 
As example ignore validation errors that detects an invalid signature.
The list of ignored error descriptions are regular expression.
```
curl -X POST http://localhost:8083/admin/validation/ignoredErrorDescriptions -H 'Content-type: application/json' -d '[".*Invalid signature"]'
```

You can run a scanner and check afterward the seen error descriptions and then you can derive the regular expression from those.
```
curl http://localhost:8083/admin/validation/lastSeenErrorDescriptions
```

Return which error descriptions are currently ignored
```
curl http://localhost:8083/admin/validation/ignoredErrorDescriptions
```

### Other Components 
These components are used for development and testing:

#### Keycloak
Source is located here: `./dev/keycloak/`

http://keycloak:8080

#### Clients

* Example Saml App (`./dev/example-saml-001/`): http://localhost:8081/
* Example OIDC App - Code Flow`./dev/example-oidc-002/`): http://localhost:8082/
* Example OIDC App - Hybrid Flow(`./dev/example-oidc-002/`): http://localhost:8083/
* Example OIDC App - Implicit Flow (`./dev/example-oidc-002/`): http://localhost:8084/
* Example OIDC App - Fragment Flow (`./dev/example-oidc-002/`): http://localhost:8086/
* Example Mtls App (`./dev/example-mtls-003/`): http://localhost:8085/
* Grafana OIDC (`.dev/apps/grafana-oidc`): http://localhost:3001/

#### Envoy Proxy
Redirects all requests to keycloak, excepts those which need to be redirected to SAFED.
The reason is that SAFED can answer backchannel requests by apps exchanging code to token with idp
(following the OIDC authorization code flow).

## Automated Testing

### Overview

Tests are implemented as parameterized JUnit tests in `AssessmentContainerTests`.

Running tests will automatically start TestContainers, which spins up the exact same environment as described in [Development](#development).

### Infrastructure Setup

`ApplicationBaseTest` uses Testcontainers to start the Docker Compose files (`docker-compose.dev*.yaml`).
The setup waits for readiness signals from each service before running any tests.


Even SAFED is running in a container, because it relies on a local working chromium setup. 
Therefore, a container is a good fit to have a reproducable environment, but it comes with the downside that the tests 
are not executed by java itself, which means less finegranular control about test-execution.

The reporting of the results from the container to the test framework is done via webhooks, 
started by `WebhookReceiver` on port `9999`.

### Test Execution Flow 

Each parameterized test case follows this flow:
1. **Configure example app** — sets `ignoredErrorDescriptions` on the target app via its admin API, controlling which validation errors the app deliberately ignores (making it vulnerable)
2. **Execute SAFED inside the container** — runs `java -jar /app/app.jar <clientId> <triggeredScanners>` via `docker exec` inside the running SAFED container
3. **Receive report via webhook** — `WebhookReceiver` collects the JSON report POSTed by SAFED to `http://host.docker.internal:9999/webhook`
4. **Assert results** — verifies the overall `EvidenceStatus` and that exactly the expected scanners reported a vulnerability

### Smoke Test

Running the complete test matrix takes a long time (~45 min), because every combination of example app and scanner is executed.
For a quick local check, e.g. after updating Keycloak or the `docker-compose` environment, enable the smoke mode:

```bash
mvn test -Dsafed.smoke=true
```

In smoke mode `AssessmentContainerTests` executes only the first test case per protocol (SAML, OIDC, mTLS) instead of the full matrix.
The unit tests still run completely. The environment startup itself (building and starting all containers) is unchanged and takes a few minutes.

Without the flag, `mvn test` runs the full matrix — this is what the GitHub workflow does.

### Running Tests for Selected Protocols

To run only the test cases of specific client types, set `safed.protocols` to a comma-separated list of `saml`, `oidc` and/or `mtls` (case-insensitive):

```bash
mvn test -Dsafed.protocols=saml
mvn test -Dsafed.protocols=oidc,mtls
```

If the property is unset or empty, all protocols are tested. An unknown value fails the test run with an error listing the allowed values.
It can be combined with the smoke mode, e.g. `mvn test -Dsafed.protocols=oidc -Dsafed.smoke=true` runs a single OIDC test case.
Note that the complete `docker-compose` environment (all example apps) is still started.

### Testing the Selenium Actions of a Configured Client

To check only the `sign-in-selenium-actions` of a SAML or OIDC client, pass the Spring profile that contains it and its key below `saml.clients` or `oidc.clients`:

```bash
mvn test -Dtest=SignInSeleniumActionsTest -Dspring.profiles.active=local -Dsafed.client=app6
```

This example loads `application-local.yaml` and uses the client `app6`.

The test opens the `sign-in-url`, runs the actions and passes once the request to the IdP is captured. No response is sent to the app and no scanner runs.
It does not retry (`sign-in-retries` is ignored) and needs no `docker-compose` environment. A screenshot is written to `target/selenium-actions/<client>.jpg`, on failure too if available.
Without `safed.client` the test is skipped.
