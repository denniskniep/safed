package de.denniskniep.safed.common.auth.browser;

import de.denniskniep.safed.common.auth.browser.bidi.RequestDataWithBody;
import de.denniskniep.safed.common.auth.browser.bidi.ResponseData;
import de.denniskniep.safed.common.auth.browser.bidi.ResponseDataDetails;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AuthenticationLogTest {

    private ResponseDataDetails responseDataDetails() {
        RequestDataWithBody request = mock(RequestDataWithBody.class);
        when(request.getMethod()).thenReturn("GET");
        when(request.getUrl()).thenReturn("https://example.com/");

        ResponseData response = mock(ResponseData.class);
        when(response.getStatus()).thenReturn(200);

        ResponseDataDetails details = mock(ResponseDataDetails.class);
        when(details.getRequest()).thenReturn(request);
        when(details.getResponseData()).thenReturn(response);
        return details;
    }

    @Test
    void add_isThreadSafe_noEntriesLostOnConcurrentAdds() throws Exception {
        // BiDi network.responseCompleted events are delivered on Selenium's event threads concurrently
        var log = new AuthenticationLog();
        var details = responseDataDetails();
        int threads = 8;
        int addsPerThread = 500;

        try (ExecutorService executor = Executors.newFixedThreadPool(threads)) {
            var start = new CountDownLatch(1);
            var futures = new ArrayList<Future<?>>();
            for (int t = 0; t < threads; t++) {
                futures.add(executor.submit(() -> {
                    start.await();
                    for (int i = 0; i < addsPerThread; i++) {
                        log.add(details);
                        // concurrent reads from the main thread must not fail either
                        log.find(r -> false);
                    }
                    return null;
                }));
            }
            start.countDown();
            for (var future : futures) {
                future.get();
            }
        }

        assertThat(log.getTraffic()).hasSize(threads * addsPerThread);
    }
}
