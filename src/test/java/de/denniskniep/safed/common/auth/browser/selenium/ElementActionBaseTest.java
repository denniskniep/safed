package de.denniskniep.safed.common.auth.browser.selenium;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.ElementClickInterceptedException;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.WebElement;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ElementActionBaseTest {

    private static WebElement element(boolean displayed, boolean enabled) {
        var element = mock(WebElement.class);
        when(element.isDisplayed()).thenReturn(displayed);
        when(element.isEnabled()).thenReturn(enabled);
        return element;
    }

    private static InputTextByName inputRealm() {
        var action = new InputTextByName();
        action.setName("realm");
        action.setText("merck");
        action.setTimeoutInSeconds(5);
        return action;
    }

    @Test
    void waitsUntilElementIsRendered() {
        var driver = mock(WebDriver.class);
        var realm = element(true, true);
        // SPA renders the field late
        when(driver.findElements(By.name("realm"))).thenReturn(List.of(), List.of(), List.of(realm));

        inputRealm().execute(driver);

        verify(realm).sendKeys("merck");
    }

    @Test
    void usesFirstDisplayedAndEnabledElement() {
        var driver = mock(WebDriver.class);
        var hidden = element(false, true);
        var disabled = element(true, false);
        var visible = element(true, true);
        when(driver.findElements(By.cssSelector("button.login"))).thenReturn(List.of(hidden, disabled, visible));

        var action = new ClickElementByCssSelector();
        action.setCssSelector("button.login");
        action.execute(driver);

        verify(hidden, never()).click();
        verify(disabled, never()).click();
        verify(visible).click();
    }

    @Test
    void retriesClickWhenInterceptedByOverlay() {
        var driver = mock(WebDriver.class);
        var button = element(true, true);
        doThrow(new ElementClickInterceptedException("spinner overlay")).doNothing().when(button).click();
        when(driver.findElements(By.id("signin"))).thenReturn(List.of(button));

        var action = new ClickElementById();
        action.setId("signin");
        action.execute(driver);

        verify(button, times(2)).click();
    }

    @Test
    void failsWithDescriptiveMessageAfterTimeout() {
        var driver = mock(WebDriver.class);
        when(driver.findElements(any(By.class))).thenReturn(List.of());

        var action = inputRealm();
        action.setTimeoutInSeconds(1);

        assertThatThrownBy(() -> action.execute(driver))
                .hasMessageContaining("By.name: realm")
                .hasMessageContaining("within 1s")
                .hasMessageContaining("matched elements: 0");
    }
}
