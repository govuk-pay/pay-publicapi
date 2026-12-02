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
import uk.gov.pay.api.agreement.model.AgreementCreatedResponse;
import uk.gov.pay.api.agreement.model.CreateAgreementRequest;
import uk.gov.pay.api.app.RestClientFactory;
import uk.gov.pay.api.app.config.PublicApiConfig;
import uk.gov.pay.api.app.config.RestClientConfig;
import uk.gov.pay.api.auth.Account;
import uk.gov.pay.api.exception.CreateAgreementException;
import uk.gov.pay.api.model.CreateAgreementRequestBuilder;
import uk.gov.pay.api.model.TokenPaymentType;

import java.time.Instant;
import java.util.Date;
import java.util.Map;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.core.Is.is;
import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.when;
import static uk.gov.service.payments.commons.model.ErrorIdentifier.RECURRING_CARD_PAYMENTS_NOT_ALLOWED;

@RunWith(MockitoJUnitRunner.class)
public class CreateAgreementLedgerServicePactTest {

    @Rule
    public PactProviderRule connectorRule = new PactProviderRule("connector", this);

    @Mock
    private PublicApiConfig configuration;

    private ConnectorService connectorService;

    private Account account;

    @Before
    public void setup() {
        when(configuration.getConnectorUrl()).thenReturn(connectorRule.getUrl());

        Client client = RestClientFactory.buildClient(new RestClientConfig(false));

        ConnectorUriGenerator connectorUriGenerator = new ConnectorUriGenerator(configuration);
        connectorService = new ConnectorService(client, connectorUriGenerator);
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact createAgreement(PactDslWithProvider builder) {
        return builder
                .given("a gateway account with external id and recurring payment enabled exists",
                        Map.of("gateway_account_id", "123456"))
                .uponReceiving("a create agreement request")
                .method("POST")
                .path("/v1/api/accounts/123456/agreements")
                .body(new PactDslJsonBody()
                        .stringValue("description", "Description for the paying user describing the purpose of the agreement")
                        .stringValue("reference", "Service agreement reference")
                        .stringValue("user_identifier", "Reference for the paying user"))
                .headers(Map.of("Content-Type", "application/json"))
                .willRespondWith()
                .status(201)
                .body(new PactDslJsonBody()
                        .stringType("agreement_id", "1jikqomeib6j18vp2i153b9dtu")
                        .stringType("reference", "Service agreement reference")
                        .stringType("description", "Description for the paying user describing the purpose of the agreement")
                        .stringType("user_identifier", "Reference for the paying user")
                        .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                Date.from(Instant.parse("2023-06-14T13:49:06.367Z")))
                )
                .toPact();
    }

    @Test
    @PactVerification(fragment = "createAgreement")
    public void testCreateAgreement() {
        account = new Account("123456", TokenPaymentType.CARD, "a-token-link");
        CreateAgreementRequest agreementCreateRequest = new CreateAgreementRequest(CreateAgreementRequestBuilder
                .builder()
                .description("Description for the paying user describing the purpose of the agreement")
                .userIdentifier("Reference for the paying user")
                .reference("Service agreement reference"));

        AgreementCreatedResponse agreementResponse = connectorService.createAgreement(account, agreementCreateRequest);

        assertThat(agreementResponse.getAgreementId(), is("1jikqomeib6j18vp2i153b9dtu"));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact createAgreementForNonRCPAccount(PactDslWithProvider builder) {
        return builder
                .given("a gateway account with external id exists",
                        Map.of("gateway_account_id", "123456789"))
                .uponReceiving("a create agreement request for an non RCP account")
                .method("POST")
                .path("/v1/api/accounts/123456789/agreements")
                .body(new PactDslJsonBody()
                        .stringValue("description", "Description for the paying user")
                        .stringValue("reference", "Service agreement reference")
                        .stringValue("user_identifier", "Reference for the paying user"))
                .headers(Map.of("Content-Type", "application/json"))
                .willRespondWith()
                .status(422)
                .body(new PactDslJsonBody()
                        .stringValue("error_identifier", "RECURRING_CARD_PAYMENTS_NOT_ALLOWED")
                )
                .toPact();
    }

    @Test
    @PactVerification(fragment = "createAgreementForNonRCPAccount")
    public void testCreateAgreementForNonRCPAccount() {
        account = new Account("123456789", TokenPaymentType.CARD, "a-token-link");
        CreateAgreementRequest agreementCreateRequest = new CreateAgreementRequest(CreateAgreementRequestBuilder
                .builder()
                .description("Description for the paying user")
                .userIdentifier("Reference for the paying user")
                .reference("Service agreement reference"));

        CreateAgreementException exception = assertThrows(CreateAgreementException.class, () -> {
            connectorService.createAgreement(account, agreementCreateRequest);
        });

        assertThat(exception.getErrorIdentifier(), is(RECURRING_CARD_PAYMENTS_NOT_ALLOWED));
    }
}
