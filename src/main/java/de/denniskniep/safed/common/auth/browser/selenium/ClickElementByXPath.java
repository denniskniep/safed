package de.denniskniep.safed.common.auth.browser.selenium;

import org.openqa.selenium.By;
import org.openqa.selenium.WebDriver;

public class ClickElementByXPath extends ElementActionBase {

    private String xpathExpression;

    public String getXpathExpression() {
        return xpathExpression;
    }

    public void setXpathExpression(String xpathExpression) {
        this.xpathExpression = xpathExpression;
    }

    @Override
    public void execute(WebDriver driver) {
        clickWhenReady(driver, By.xpath(xpathExpression));
    }
}
