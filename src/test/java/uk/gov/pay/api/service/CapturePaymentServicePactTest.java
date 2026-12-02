package uk.gov.pay.api.service;

import au.com.dius.pact.consumer.dsl.PactDslWithProvider;
import au.com.dius.pact.consumer.junit.PactProviderRule;
import au.com.dius.pact.consumer.junit.PactVerification;
import au.com.dius.pact.core.model.RequestResponsePact;
import au.com.dius.pact.core.model.annotations.Pact;
import jakarta.ws.rs.client.Client;
import jakarta.ws.rs.core.Response;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;
import org.mockito.junit.MockitoJUnitRunner;
import uk.gov.pay.api.app.RestClientFactory;
import uk.gov.pay.api.app.config.PublicApiConfig;
import uk.gov.pay.api.app.config.RestClientConfig;
import uk.gov.pay.api.auth.Account;
import uk.gov.pay.api.model.TokenPaymentType;

import java.util.Map;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.core.Is.is;
import static org.mockito.Mockito.when;

@RunWith(MockitoJUnitRunner.class)
public class CapturePaymentServicePactTest {

    private static final String ACCOUNT_ID = "123456";
    private static final String CHARGE_ID = "ch_e36c168c41a0";

    private CapturePaymentService capturePaymentService;

    @Rule
    public PactProviderRule connectorRule = new PactProviderRule("connector", this);

    @Mock
    private PublicApiConfig mockConfiguration;

    @Before
    public void setup() {
        when(mockConfiguration.getConnectorUrl()).thenReturn(connectorRule.getUrl());

        ConnectorUriGenerator connectorUriGenerator = new ConnectorUriGenerator(mockConfiguration);
        Client client = RestClientFactory.buildClient(new RestClientConfig(false));
        capturePaymentService = new CapturePaymentService(client, connectorUriGenerator);
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact capturePayment(PactDslWithProvider builder) {
        return builder
                .given("a charge with delayed capture true and awaiting capture request status exists",
                        Map.of("gateway_account_id", ACCOUNT_ID,
                                "charge_id", CHARGE_ID))
                .uponReceiving("a capture charge request with delayed capture true")
                .path("/v1/api/accounts/" + ACCOUNT_ID + "/charges/" + CHARGE_ID + "/capture")
                .method("POST")
                .willRespondWith()
                .status(204)
                .toPact();
    }

    @Test
    @PactVerification(fragment = "capturePayment")
    public void capturePayment() {
        Account account = new Account(ACCOUNT_ID, TokenPaymentType.CARD, "a-token-link");

        Response capturePaymentResponse = capturePaymentService.capture(account, CHARGE_ID);

        assertThat(capturePaymentResponse.getStatus(), is(204));
    }
}
