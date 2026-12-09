package uk.gov.pay.api.service;

import au.com.dius.pact.consumer.dsl.PactDslJsonBody;
import au.com.dius.pact.consumer.dsl.PactDslWithProvider;
import au.com.dius.pact.consumer.junit.PactProviderRule;
import au.com.dius.pact.consumer.junit.PactVerification;
import au.com.dius.pact.core.model.RequestResponsePact;
import au.com.dius.pact.core.model.annotations.Pact;
import jakarta.ws.rs.client.Client;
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
import uk.gov.pay.api.exception.CreateRefundException;
import uk.gov.pay.api.model.CreatePaymentRefundRequest;
import uk.gov.pay.api.model.TokenPaymentType;
import uk.gov.service.payments.commons.model.ErrorIdentifier;

import java.util.Map;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.core.Is.is;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.when;

@RunWith(MockitoJUnitRunner.class)
public class CreateRefundServicePactTest {
    
    private CreateRefundService createRefundService;

    @Rule
    public PactProviderRule connectorRule = new PactProviderRule("connector", this);

    @Mock
    private PublicApiConfig configuration;
    
    @Mock
    private GetPaymentService getPaymentService;

    private Account account;

    private final String ACCOUNT_ID = "123456";
    private final String CHARGE_ID = "654321";

    @Before
    public void setup() {
        when(configuration.getConnectorUrl()).thenReturn(connectorRule.getUrl()); // We will actually send real requests here, which will be intercepted by pact
        when(configuration.getBaseUrl()).thenReturn("http://publicapi.test.localhost/");

        Client client = RestClientFactory.buildClient(new RestClientConfig(false));
        
        createRefundService = new CreateRefundService(getPaymentService, client, configuration);
        account = new Account(ACCOUNT_ID, TokenPaymentType.CARD, "a-token-link");
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact createRefundForDisabledAccountReturn403(PactDslWithProvider builder) {
        return builder
                .given("a charge exists",
                        Map.of("gateway_account_id", ACCOUNT_ID,
                                "charge_id", CHARGE_ID))
                .given("the gateway account is disabled",
                        Map.of("gateway_account_id", ACCOUNT_ID))
                .uponReceiving("a create refund request for disabled account")
                .method("POST")
                .path("/v1/api/accounts/" + ACCOUNT_ID + "/charges/" + CHARGE_ID + "/refunds")
                .body(new PactDslJsonBody()
                        .numberValue("amount", 100)
                        .numberValue("refund_amount_available", 100))
                .headers(Map.of("Content-Type", "application/json"))
                .willRespondWith()
                .status(403)
                .headers(Map.of("Content-Type", "application/json"))
                .body(new PactDslJsonBody()
                        .stringValue("error_identifier", "ACCOUNT_DISABLED")
                )
                .toPact();
    }
    
    @Test
    @PactVerification(fragment = "createRefundForDisabledAccountReturn403")
    public void testCreateRefundForDisabledAccountReturn403() {
        var requestPayload = new CreatePaymentRefundRequest(100, 100);

        try {
            createRefundService.createRefund(account, CHARGE_ID, requestPayload);
            fail("Expected CreateRefundException to be thrown");
        } catch (CreateRefundException e) {
            assertThat(e.getErrorIdentifier(), is(ErrorIdentifier.ACCOUNT_DISABLED));
        }
    }
}
