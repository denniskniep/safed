package de.denniskniep.safed.common.auth.browser.selenium;

import org.openqa.selenium.By;
import org.openqa.selenium.ElementNotInteractableException;
import org.openqa.selenium.StaleElementReferenceException;
import org.openqa.selenium.TimeoutException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;
import org.openqa.selenium.support.ui.WebDriverWait;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.function.Consumer;

// Base for actions that interact with an element. Instead of relying on the driver's implicit wait, the action waits
// explicitly until a matching element is displayed and enabled. This is required for single page apps, which render
// (and wire up) their login forms via JavaScript after document.readyState is already 'complete'.
public abstract class ElementActionBase implements SeleniumAction {

    private static final Logger LOG = LoggerFactory.getLogger(ElementActionBase.class);

    protected static final Integer DEFAULT_TIMEOUT_IN_SECONDS = 30;
    private static final Duration POLLING_INTERVAL = Duration.ofMillis(250);

    protected Integer timeoutInSeconds; // optional, defaults to DEFAULT_TIMEOUT_IN_SECONDS

    public Integer getTimeoutInSeconds() {
        return timeoutInSeconds;
    }

    public void setTimeoutInSeconds(Integer timeoutInSeconds) {
        this.timeoutInSeconds = timeoutInSeconds;
    }

    protected Duration getTimeout() {
        return Duration.ofSeconds(this.timeoutInSeconds == null ? DEFAULT_TIMEOUT_IN_SECONDS : this.timeoutInSeconds);
    }

    protected void clickWhenReady(WebDriver driver, By by) {
        interactWhenReady(driver, by, "click", WebElement::click);
    }

    protected void sendKeysWhenReady(WebDriver driver, By by, String text) {
        interactWhenReady(driver, by, "input text into", element -> element.sendKeys(text));
    }

    // Polls until the first displayed and enabled element matching 'by' accepted the interaction.
    // ElementNotInteractableException (incl. ElementClickInterceptedException, e.g. by a loading overlay) and
    // StaleElementReferenceException (element re-rendered) are thrown before the interaction took place, therefore it is retried.
    private void interactWhenReady(WebDriver driver, By by, String description, Consumer<WebElement> interaction) {
        final Duration timeout = getTimeout();
        try {
            new WebDriverWait(driver, timeout, POLLING_INTERVAL)
                    .ignoring(StaleElementReferenceException.class)
                    .ignoring(ElementNotInteractableException.class)
                    .until(d -> {
                        WebElement element = findDisplayedAndEnabled(d, by);
                        if (element == null) {
                            return false;
                        }
                        interaction.accept(element);
                        return true;
                    });
            LOG.debug("{} element {}, current url: {}", description, by, currentUrl(driver));
        } catch (TimeoutException e) {
            throw new RuntimeException("Can not " + description + " element " + by + ": no displayed and enabled element found within "
                    + timeout.toSeconds() + "s (matched elements: " + countMatches(driver, by) + ")", e);
        }
    }

    private static WebElement findDisplayedAndEnabled(WebDriver driver, By by) {
        for (WebElement element : driver.findElements(by)) {
            if (element.isDisplayed() && element.isEnabled()) {
                return element;
            }
        }
        return null;
    }

    private static int countMatches(WebDriver driver, By by) {
        try {
            return driver.findElements(by).size();
        } catch (Exception e) {
            return -1;
        }
    }

    private static String currentUrl(WebDriver driver) {
        try {
            return driver.getCurrentUrl();
        } catch (Exception e) {
            return "<unknown>";
        }
    }
}
