package de.denniskniep.safed.common.auth.browser.bidi;

import org.openqa.selenium.json.JsonInput;

final class JsonValues {

    private JsonValues() {
    }

    // WebDriver BiDi reports unknown sizes as null
    static long readLongOrZero(JsonInput input) {
        Long value = input.read(Long.class);
        return value == null ? 0 : value;
    }
}
