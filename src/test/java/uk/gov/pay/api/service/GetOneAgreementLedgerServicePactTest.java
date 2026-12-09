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
import uk.gov.pay.api.agreement.model.AgreementLedgerResponse;
import uk.gov.pay.api.app.RestClientFactory;
import uk.gov.pay.api.app.config.PublicApiConfig;
import uk.gov.pay.api.app.config.RestClientConfig;
import uk.gov.pay.api.auth.Account;
import uk.gov.pay.api.exception.GetAgreementException;
import uk.gov.pay.api.ledger.service.LedgerUriGenerator;
import uk.gov.pay.api.model.TokenPaymentType;

import java.time.Instant;
import java.util.Date;
import java.util.Map;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.hasProperty;
import static org.hamcrest.core.Is.is;
import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.when;

@RunWith(MockitoJUnitRunner.class)
public class GetOneAgreementLedgerServicePactTest {

    private final String ACCOUNT_ID = "3456";
    private final Account ACCOUNT = new Account(ACCOUNT_ID, TokenPaymentType.CARD, "a-token-link");
    private final String AGREEMENT_ID = "abcdefghijklmnopqrstuvwxyz";

    @Rule
    public PactProviderRule ledgerRule = new PactProviderRule("ledger", this);

    private LedgerService ledgerService;
    @Mock
    private PublicApiConfig mockConfiguration;

    @Before
    public void setUp() {
        when(mockConfiguration.getLedgerUrl()).thenReturn(ledgerRule.getUrl());
        LedgerUriGenerator ledgerUriGenerator = new LedgerUriGenerator(mockConfiguration);
        Client client = RestClientFactory.buildClient(new RestClientConfig(false));
        ledgerService = new LedgerService(client, ledgerUriGenerator);
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact getOneAgreement(PactDslWithProvider builder) {
        return builder
                .given("an agreement with payment instrument exists",
                        Map.of("account_id", ACCOUNT_ID,
                                "agreement_external_id", AGREEMENT_ID,
                                "created_date", "2023-06-20T11:07:17.021Z"))
                .uponReceiving("get one agreement")
                .path("/v1/agreement/" + AGREEMENT_ID)
                .method("GET")
                .headers(Map.of("X-Consistent", "true"))
                .query("account_id=" + ACCOUNT_ID)
                .willRespondWith()
                .status(200)
                .matchHeader("Content-Type", "application/json")
                .body(new PactDslJsonBody()
                        .stringValue("external_id", AGREEMENT_ID)
                        .stringValue("service_id", "a-service-id")
                        .stringValue("reference", "a-reference")
                        .stringValue("description", "a description")
                        .stringValue("status", "ACTIVE")
                        .booleanValue("live", false)
                        .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                Date.from(Instant.parse("2020-02-13T16:26:04.204Z")))
                        .object("payment_instrument")
                            .stringValue("external_id", "a-payment-instrument-id")
                            .stringValue("agreement_external_id", AGREEMENT_ID)
                            .stringValue("type", "CARD")
                            .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                Date.from(Instant.parse("2020-02-13T16:26:04.204Z")))
                            .object("card_details")
                                .stringValue("cardholder_name", "J Doe")
                                .stringValue("card_brand", "visa")
                                .stringValue("last_digits_card_number", "4242")
                                .stringValue("first_digits_card_number", "424242")
                                .stringValue("expiry_date", "10/21")
                                .stringValue("card_type", "credit")
                                .object("billing_address")
                                    .stringValue("line1", "Address line 1")
                                    .stringValue("line2", "Address line 2")
                                    .stringValue("postcode", "EC3R8BT")
                                    .stringValue("city", "London")
                                    .stringValue("country", "UK")
                                .closeObject()
                            .closeObject()
                        .closeObject()
                ).toPact();
    }
    
    @Test
    @PactVerification(fragment = "getOneAgreement")
    public void testGetOneAgreement() {
        AgreementLedgerResponse getAgreementResponse = ledgerService.getAgreement(ACCOUNT, AGREEMENT_ID);
        assertThat(getAgreementResponse.getStatus(), is("ACTIVE"));
        assertThat(getAgreementResponse.getExternalId(), is(AGREEMENT_ID));
        assertThat(getAgreementResponse.getPaymentInstrument().getAgreementExternalId(), is(AGREEMENT_ID));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact getOneAgreementNotFound(PactDslWithProvider builder) {
        return builder
                .given("an agreement with payment instrument exists",
                        Map.of("agreement_external_id", AGREEMENT_ID,
                                "gateway_account_id", ACCOUNT_ID))
                .uponReceiving("get one agreement no result")
                .path("/v1/agreement/non-existent-agreement-id")
                .method("GET")
                .query("account_id=" + ACCOUNT_ID)
                .willRespondWith()
                .status(404)
                .headers(Map.of("Content-Type", "application/json"))
                .body(new PactDslJsonBody()
                        .numberValue("code", 404)
                        .stringValue("message", "HTTP 404 Not Found"))
                .toPact();
    }

    @Test
    @PactVerification(fragment = "getOneAgreementNotFound")
    public void testGetOneAgreementNotFound() {
        GetAgreementException getAgreementException = assertThrows(GetAgreementException.class,
        () -> ledgerService.getAgreement(ACCOUNT, "non-existent-agreement-id"));
        assertThat(getAgreementException, hasProperty("errorStatus", is(404)));
    }
}
