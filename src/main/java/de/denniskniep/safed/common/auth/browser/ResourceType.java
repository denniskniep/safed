package de.denniskniep.safed.common.auth.browser;

import de.denniskniep.safed.common.auth.browser.bidi.RequestDataWithBody;
import org.apache.commons.lang3.Strings;

public enum ResourceType {

    DOCUMENT("Document");

    private final String type;

    ResourceType(String type) {
        this.type = type;
    }

    public boolean matchesType(RequestResponse requestResponse) {
        final RequestDataWithBody requestDataWithBody = requestResponse.getRequest();
        return requestDataWithBody != null && Strings.CI.equals(requestDataWithBody.getResourceType(), this.type);
    }
}
