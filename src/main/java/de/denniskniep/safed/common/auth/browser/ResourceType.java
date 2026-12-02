package de.denniskniep.safed.common.auth.browser;

import de.denniskniep.safed.common.auth.browser.bidi.RequestDataWithBody;
import org.apache.commons.lang3.Strings;

/**
 * Type of the resource a request loads, as reported by Chromium in the vendor specific BiDi field
 * {@code goog:resourceType} (see {@link RequestDataWithBody#getResourceType()}).
 * <p>
 * The values correspond to the Chrome DevTools Protocol type {@code Network.ResourceType}
 * (e.g. {@code Document}, {@code Script}, {@code XHR}). Only the types needed by safed are listed here.
 */
public enum ResourceType {

    /**
     * A top-level or frame navigation, i.e. the HTML page itself. Redirect hops of a navigation are documents as well.
     */
    DOCUMENT("Document");

    private final String chromiumName;

    ResourceType(String chromiumName) {
        this.chromiumName = chromiumName;
    }

    /**
     * Checks whether the request of the given traffic entry is of this resource type. The comparison ignores case.
     *
     * @param requestResponse traffic entry to check
     * @return {@code true} if the request is of this type, {@code false} if it is of another type
     * or no request or resource type is available
     */
    public boolean matches(RequestResponse requestResponse) {
        final RequestDataWithBody requestDataWithBody = requestResponse.getRequest();
        return requestDataWithBody != null && Strings.CI.equals(requestDataWithBody.getResourceType(), this.chromiumName);
    }
}
