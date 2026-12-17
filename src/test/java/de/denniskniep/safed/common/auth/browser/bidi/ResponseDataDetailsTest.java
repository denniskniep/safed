package de.denniskniep.safed.common.auth.browser.bidi;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.json.Json;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ResponseDataDetailsTest {

    // sizes are nullable in WebDriver BiDi; an exception here would drop the response from the traffic log
    @Test
    void fromJsonMap_nullSizes_areParsedAsZero() {
        var details = parse("null");

        assertThat(details.getRequest().getUrl()).isEqualTo("https://idp.example.com/saml");
        assertThat(details.getRequest().getHeadersSize()).isEqualTo(0);
        assertThat(details.getRequest().getBodySize()).isEqualTo(0);
        assertThat(details.getResponseData().getStatus()).isEqualTo(302);
        assertThat(details.getResponseData().getBytesReceived()).isEqualTo(0);
        assertThat(details.getResponseData().getHeadersSize()).isEqualTo(0);
        assertThat(details.getResponseData().getBodySize()).isEqualTo(0);
    }

    @Test
    void fromJsonMap_sizes_areKept() {
        var details = parse("42");

        assertThat(details.getRequest().getHeadersSize()).isEqualTo(42);
        assertThat(details.getRequest().getBodySize()).isEqualTo(42);
        assertThat(details.getResponseData().getBytesReceived()).isEqualTo(42);
        assertThat(details.getResponseData().getHeadersSize()).isEqualTo(42);
        assertThat(details.getResponseData().getBodySize()).isEqualTo(42);
    }

    private static ResponseDataDetails parse(String size) {
        Map<String, Object> event = new Json().toType("""
                {
                  "context": "ctx", "isBlocked": false, "navigation": null, "redirectCount": 0, "timestamp": 1,
                  "request": {"request": "1", "url": "https://idp.example.com/saml", "method": "GET",
                              "headersSize": %1$s, "bodySize": %1$s},
                  "response": {"url": "https://idp.example.com/saml", "status": 302, "bytesReceived": %1$s,
                               "headersSize": %1$s, "bodySize": %1$s, "content": {"size": %1$s}}
                }
                """.formatted(size), Json.MAP_TYPE);
        return ResponseDataDetails.fromJsonMap(event);
    }
}
