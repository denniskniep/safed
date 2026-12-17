# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Added

- Smoke test mode for `AssessmentContainerTests` (`-Dsafed.smoke=true`): runs only the first test case per protocol instead of the full matrix
- Test selection by protocol for `AssessmentContainerTests` (`-Dsafed.protocols=saml,oidc,mtls`, case-insensitive, can be combined with smoke mode)
- `SignInSeleniumActionsTest` (`-Dspring.profiles.active=<profile> -Dsafed.client=<client>`): runs only the sign-in selenium actions of a configured client
- `WebhookServiceTest`
- Startup banners for the example apps (mTLS, OIDC, SAML)
- Settle wait for single page apps: before each selenium action and before the page that is compared with the baseline is captured, SAFED waits until the visible text has not changed for `page-settle-time-in-ms` (default 2000, `0` disables), at most `page-settle-max-wait-in-seconds` (default 20)
- Retry of the sign-in initialization (sign-in url, selenium actions, request to the IdP) in a fresh browser, configurable via `sign-in-retries` (default 2)
- Optional `timeoutInSeconds` for the element selenium actions (`ClickElement*`, `InputText*`, default 30)

### Changed

- Element selenium actions wait explicitly until the element is displayed and enabled instead of relying on the 5 second implicit wait. Intercepted clicks are retried. The 5 second implicit wait is kept for the remaining lookups (e.g. the browser extension check)
- `ClickElementByCssSelector` and `InputTextByCssSelector` now fail if no displayed element is found in time; before, they skipped the action with a warning (click) or without notice (input)
- Java 21 → 25 (build, Docker image and GitHub workflow)
- Spring Boot 3.5.0 → 4.2.0
- Selenium 4.52.0 → 4.54.0 (now set via `selenium.version` property so all Selenium modules share the same version)
- HtmlUnit version now managed by the Spring Boot parent POM
- Keycloak 26.4.7 → 26.8.2 (dependency and dev container, previously 26.2.5)
- Testcontainers 2.0.2 → 2.0.5
- `WebhookService` migrated from deprecated `RestTemplate` to `RestClient`
- Replaced `Initiator.fromJson()` (removed in newer Selenium versions) when parsing BiDi request data
- Dev environment: adapted Keycloak config to 26.8 (bind to `0.0.0.0`, health endpoint enabled, `KC_HTTP_ACCESS_LOG_ENABLED`, no trailing slash in `KEYCLOAK_URL`); `wait-for-keycloak.sh` optionally waits for the health endpoint (`KEYCLOAK_HEALTH_URL`)
- Added project URL and SCM information to `pom.xml`
- GitHub workflow: runner pinned to `ubuntu-24.04` instead of `ubuntu-latest`, so runner image upgrades (Docker, Compose, JDKs) no longer change the build silently
- GitHub workflow: updated GitHub Actions (`actions/checkout`, `actions/setup-java`, `actions/upload-artifact`) to their latest versions to avoid deprecation warnings in the build
- Container tests log the Testcontainers output (`tc.*` loggers, e.g. docker compose image build errors) at INFO

### Fixed

- Responses for which the browser reports no size (`null`) are no longer dropped from the traffic log with a `NullPointerException`
- Docker image build failed on `debian:sid-slim` with "No UID is available in the range 1000-999" while installing Chromium (adduser `REUSE_IDS=no` default); the image now enables `REUSE_IDS=yes`

## [1.6.0] - 2026-11-18

### Added

- Optional `audienceOverride` client config to override the audience (OIDC `aud` claim / SAML `Audience`), defaults to `clientId`

### Changed

- Chromium pinned to 156.0.8078.79

### Fixed

- SAML: `assertion-lifespan-in-minutes` and `session-lifespan-in-minutes` were applied as seconds (assertion was only valid for 1 second by default, causing e.g. "SAMLResponse expired"). Refactored properties to `assertion-lifespan-in-seconds` and `session-lifespan-in-seconds` to avoid confusion. Default assertion lifespan is 1 minute, session lifespan is 2 hours.
- `304 Not Modified` responses are no longer treated as redirects when detecting the page loaded after the captured request ("Can not find first non redirect Response after captured request!")

## [1.5.0] - 2026-10-15

### Added

- Write scan status to file
- Selenium Action: SwitchToWindowByIndex
- Selenium Action: SwitchToWindowByTitleContaining

### Changed

- Chromium pinned to 155.0.8059.39
- Fixed comparison of data:/ urls

## [1.4.0] - 2026-09-27

### Added

- SAML assertion encryption: `encrypt-assertion` client config option encrypts the assertion with the relying party's certificate before sending the response

### Changed

- Chromium pinned to 153.0.8010.52


## [1.3.0] - 2026-09-25

### Added

- Support for SAML IdP-initiated (SSO-initiated) sign-in, alongside the existing SP-initiated flow
- `ClickElementByXPath` Selenium action for driving custom sign-in UIs by XPath

### Fixed

- URL parsing no longer throws when a captured request URL is malformed or contains a pipe character, preventing assessments from failing outright on incompatible URLs

### Changed

- Chromium pinned to 150.0.7871.181
- Captured URLs, TokenRequest & TokenResponses are now included as evidence infos for easier troubleshooting

## [1.2.0] - 2026-08-27

### Added

- `TemplateDiffVerification` - diffs text against a placeholder-aware template, tolerating expected variable parts instead of flagging them as differences
- `Assessment` now dynamically adopts verification strategy based on whether the scan is a vulnerable scan

### Changed

- `CookieVerification` output now displayed using natural cookie syntax instead of raw evidence dump
- Improved visualisation for `PartsVerification` diffs
- `UrlVerification` path comparison simplified to a single string diff
- URL fragment hidden from access log for privacy

## [1.1.0] - 2026-08-21

### Added

- Machine-readable `Evidence` (status/type/value) replacing free-text evidence strings across scan results and reports
- `TitleVerification` - compares page title between baseline and scan
- `UrlVerification` now compares individual URL parts (scheme, host, port, path segments, query params, fragment) instead of the whole URL string, tolerating parts known to vary between the two baseline logins
- `CookieVerification` now actually diffs cookies present on baseline vs. scan (previously a stub that always reported OK)
- `LineDiffVerification` and `WordDiffVerification` (line-based and word-based text diffing), replacing `DiffVerification`; detection now also checks that only previously-seen-as-unstable lines/words were removed, cutting false positives
- Example OIDC app: fragment response mode flow (`fragmentflow` profile, port 8086) for testing implicit flow via URL fragment

### Changed

- `UrlAndStatusCodeVerification` split into `StatusCodeVerification` (status code only) and `UrlVerification` (URL only)
- Screenshot resolution raised from 320x240 to 640x480
- Selenium 4.41.0 → 4.47.0, Chromium 146 → 151.0.7922.169

## [1.0.9] - 2026-03-31

### Changed

- Import all certs from pem bundle
- More details for privacy error
- Fixed nested error message

## [1.0.8] - 2026-03-31

### Added

- Use Selenium Actions (click on button, enter text etc.) to initiate the sign-in

### Changed

- If first or second baseline scan returns status code >=400 than mark assessment as failed

## [1.0.7] - 2026-03-26

### Added

- Support SAML Request via Redirect

### Changed

- Default to responseMode fragement in oidc implicit and hybrid flow
- ScannerResult is marked as FAILED, if Assessment has errors
- Lift Chromium to 146.0.7680.153

## [1.0.6] - 2026-03-17

### Added

- Preflight connection check before opening website 

### Changed

- Removed Banner in CLI
- Compressing Screenshots
- List all scanners in failed assessment report
- enhance mTLS scanner reporting for socket level cert errors
- Lift Chromium to 146.0.7680.71

## [1.0.5] - 2026-03-15

### Added

- Support ValidRedirectUrls

## [1.0.4] - 2026-03-15

### Added

- Refactored Exception handling and reporting

## [1.0.3] - 2026-03-14

### Added

- Take Screenshots
- Dynamically adopt Verification Strategy
- change dns resolution via config

### Changed

- Improved Error Handling
- Refactored Bidi Network request capturing

## [1.0.1] - 2026-03-10

### Added

- Initial Release