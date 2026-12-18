package de.denniskniep.safed;

import de.denniskniep.safed.common.webhook.WebhookService;
import de.denniskniep.safed.mtls.MtlsAssessment;
import de.denniskniep.safed.mtls.config.MtlsConfig;
import de.denniskniep.safed.oidc.OidcAssessment;
import de.denniskniep.safed.oidc.config.OidcConfig;
import de.denniskniep.safed.output.OutputConfig;
import de.denniskniep.safed.output.ResultOutputWriter;
import de.denniskniep.safed.saml.SamlAssessment;
import de.denniskniep.safed.saml.config.SamlConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InOrder;
import org.springframework.context.ApplicationContext;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;

class SafedCliTest {

    private static final String UNKNOWN_CLIENT_ID = "unknown-client";

    @TempDir
    private Path tempDir;

    private WebhookService webhookService;
    private ResultOutputWriter resultOutputWriter;
    private SafedCli cli;

    @BeforeEach
    void setUp() {
        OutputConfig outputConfig = new OutputConfig();
        outputConfig.setScanStatusFile(statusFile().toString());
        resultOutputWriter = spy(new ResultOutputWriter(outputConfig));
        webhookService = mock(WebhookService.class);

        // No clients configured: an unknown clientId yields a FAILED report without running a real assessment
        cli = new SafedCli(mock(ApplicationContext.class), new SamlConfig(), mock(SamlAssessment.class),
                new OidcConfig(), mock(OidcAssessment.class), mock(MtlsAssessment.class),
                new MtlsConfig(), webhookService, resultOutputWriter);
    }

    @Test
    void run_writesScanStatusFile_beforeSendingWebhook() throws Exception {
        cli.run(UNKNOWN_CLIENT_ID);

        InOrder inOrder = inOrder(resultOutputWriter, webhookService);
        inOrder.verify(resultOutputWriter).writeScanStatusToFile(anyList());
        inOrder.verify(webhookService).sendReports(anyList());
        assertThat(statusFile()).hasContent("FAILED");
    }

    @Test
    void run_writesScanStatusFile_evenWhenWebhookFails() {
        doThrow(new RuntimeException("Failed to send reports to webhook"))
                .when(webhookService).sendReports(anyList());

        assertThatThrownBy(() -> cli.run(UNKNOWN_CLIENT_ID))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("Failed to send reports to webhook");
        assertThat(statusFile()).hasContent("FAILED");
    }

    private Path statusFile() {
        return tempDir.resolve("safed-scan-status.txt");
    }
}
