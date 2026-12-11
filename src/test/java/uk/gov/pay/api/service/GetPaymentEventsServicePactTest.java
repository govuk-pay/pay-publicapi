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
import uk.gov.pay.api.ledger.service.LedgerUriGenerator;
import uk.gov.pay.api.model.PaymentEventsResponse;
import uk.gov.pay.api.model.TokenPaymentType;

import java.time.Instant;
import java.util.Date;
import java.util.Map;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.matchesRegex;
import static org.hamcrest.core.Is.is;
import static org.mockito.Mockito.when;

@RunWith(MockitoJUnitRunner.class)
public class GetPaymentEventsServicePactTest {

    @Rule
    public PactProviderRule connectorRule = new PactProviderRule("connector", this);

    @Rule
    public PactProviderRule ledgerRule = new PactProviderRule("ledger", this);

    @Mock
    private PublicApiConfig mockConfiguration;

    private GetPaymentEventsService getPaymentEventsService;
    private static final String ACCOUNT_ID = "42";
    private static final String PAYMENT_ID = "abc123";

    @Before
    public void setUp() {
        when(mockConfiguration.getConnectorUrl()).thenReturn(connectorRule.getUrl());
        when(mockConfiguration.getLedgerUrl()).thenReturn(ledgerRule.getUrl());
        when(mockConfiguration.getBaseUrl()).thenReturn("http://publicapi.test.localhost/");

        PublicApiUriGenerator publicApiUriGenerator = new PublicApiUriGenerator(mockConfiguration);
        ConnectorUriGenerator connectorUriGenerator = new ConnectorUriGenerator(mockConfiguration);
        LedgerUriGenerator ledgerUriGenerator = new LedgerUriGenerator(mockConfiguration);
        
        Client client = RestClientFactory.buildClient(new RestClientConfig(false));
        ConnectorService connectorService = new ConnectorService(client, connectorUriGenerator);
        LedgerService ledgerService = new LedgerService(client, ledgerUriGenerator);

        getPaymentEventsService = new GetPaymentEventsService(publicApiUriGenerator, connectorService, ledgerService);
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact shouldReturnPaymentEventsWhenCallingConnector(PactDslWithProvider builder) {
        return builder
                .given("Gateway account 42 exists and has a charge with id abc123 and has CREATED and AUTHORISATION_REJECTED charge events")
                .uponReceiving("get payment events")
                .path("/v1/api/accounts/" + ACCOUNT_ID + "/charges/" + PAYMENT_ID + "/events")
                .method("GET")
                .willRespondWith()
                .status(200)
                .headers(Map.of("Content-Type", "application/json"))
                .body(new PactDslJsonBody()
                        .stringValue("charge_id", PAYMENT_ID)
                        .array("events")
                            .object()
                                .stringType("type", "PAYMENT")
                                .nullValue("submitted_by")
                                .numberType("amount", 100)
                                .nullValue("refund_reference")
                                .datetime("updated", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                    Date.from(Instant.parse("2019-08-06T10:34:43.487Z")))
                                .object("state", new PactDslJsonBody()
                                    .stringValue("status", "created")
                                    .booleanValue("finished", false))
                            .closeObject()
                            .object()
                                .stringType("type", "PAYMENT")
                                .nullValue("submitted_by")
                                .numberType("amount", 100)
                                .nullValue("refund_reference")
                                .datetime("updated", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                        Date.from(Instant.parse("2019-08-06T10:34:43.487Z")))
                                .object("state", new PactDslJsonBody()
                                    .stringValue("status", "failed")
                                    .booleanValue("finished", true)
                                    .stringValue("code", "P0010")
                                    .stringValue("message", "Payment method rejected"))
                            .closeObject()
                        .closeArray()
                .asBody())
                .toPact();
    }

    @Test
    @PactVerification(value = {"connector"}, fragment = "shouldReturnPaymentEventsWhenCallingConnector")
    public void testShouldReturnPaymentEventsWhenCallingConnector() {
        Account account = new Account(ACCOUNT_ID, TokenPaymentType.CARD, "a-token-link");
        PaymentEventsResponse paymentEventsResponse = getPaymentEventsService.getPaymentEventsFromConnector(account, PAYMENT_ID);
        assertThat(paymentEventsResponse.getPaymentId(), is(PAYMENT_ID));
        assertThat(paymentEventsResponse.getLinks().getSelf().getHref(), is("http://publicapi.test.localhost/v1/payments/abc123/events"));
        assertThat(paymentEventsResponse.getEvents().size(), is(2));
        assertThat(paymentEventsResponse.getEvents().get(0).getPaymentId(), is(PAYMENT_ID));
        assertThat(paymentEventsResponse.getEvents().get(0).getPaymentLink().getPaymentLink().getHref(), is("http://publicapi.test.localhost/v1/payments/abc123"));
        assertThat(paymentEventsResponse.getEvents().get(0).getState().getStatus(), is("created"));
        assertThat(paymentEventsResponse.getEvents().get(0).getState().isFinished(), is(false));
        assertThat(paymentEventsResponse.getEvents().get(0).getUpdated(), matchesRegex("(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})\\.(\\d{3})Z"));
        assertThat(paymentEventsResponse.getEvents().get(1).getPaymentId(), is(PAYMENT_ID));
        assertThat(paymentEventsResponse.getEvents().get(1).getPaymentLink().getPaymentLink().getHref(), is("http://publicapi.test.localhost/v1/payments/abc123"));
        assertThat(paymentEventsResponse.getEvents().get(1).getState().getStatus(), is("failed"));
        assertThat(paymentEventsResponse.getEvents().get(1).getState().isFinished(), is(true));
        assertThat(paymentEventsResponse.getEvents().get(1).getState().getCode(), is("P0010"));
        assertThat(paymentEventsResponse.getEvents().get(1).getState().getMessage(), is("Payment method rejected"));
        assertThat(paymentEventsResponse.getEvents().get(1).getUpdated(), matchesRegex("(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})\\.(\\d{3})Z"));;
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact shouldReturnPaymentEventsWhenCallingLedger(PactDslWithProvider builder) {
        return builder
                .given("a transaction has CREATED and AUTHORISATION_REJECTED payment events",
                        Map.of( "gateway_account_id", ACCOUNT_ID,
                                "transaction_id",    PAYMENT_ID))
                .uponReceiving("get payment events")
                .path("/v1/transaction/" + PAYMENT_ID + "/event")
                .matchQuery("gateway_account_id", "42")
                .matchQuery("status_version", "1")
                .method("GET")
                .willRespondWith()
                .status(200)
                .matchHeader("Content-Type", "application/json")
                .body(new PactDslJsonBody()
                        .stringValue("transaction_id", PAYMENT_ID)
                        .array("events")
                        .object()
                        .datetime("timestamp", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                Date.from(Instant.parse("2019-08-06T10:34:43.487Z")))
                        .object("state", new PactDslJsonBody()
                            .stringValue("status", "created")
                            .booleanValue("finished", false))
                        .closeObject()
                        .object()
                        .datetime("timestamp", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                Date.from(Instant.parse("2019-08-06T10:34:43.487Z")))
                        .object("state", new PactDslJsonBody()
                            .stringValue("status", "failed")
                            .booleanValue("finished", true)
                            .stringValue("code", "P0010")
                            .stringValue("message", "Payment method rejected"))
                        .closeObject()
                        .closeArray()
                        .asBody())
                .toPact();
    }

    @Test
    @PactVerification(value = {"ledger"}, fragment = "shouldReturnPaymentEventsWhenCallingLedger")
    public void testShouldReturnPaymentEventsWhenCallingLedger() {
        Account account = new Account(ACCOUNT_ID, TokenPaymentType.CARD, "a-token-link");
        PaymentEventsResponse paymentEventsResponse = getPaymentEventsService.getPaymentEventsFromLedger(account, PAYMENT_ID);
        assertThat(paymentEventsResponse.getPaymentId(), is(PAYMENT_ID));
        assertThat(paymentEventsResponse.getLinks().getSelf().getHref(), is("http://publicapi.test.localhost/v1/payments/abc123/events"));
        assertThat(paymentEventsResponse.getEvents().size(), is(2));
        assertThat(paymentEventsResponse.getEvents().get(0).getPaymentId(), is(PAYMENT_ID));
        assertThat(paymentEventsResponse.getEvents().get(0).getPaymentLink().getPaymentLink().getHref(), is("http://publicapi.test.localhost/v1/payments/abc123"));
        assertThat(paymentEventsResponse.getEvents().get(0).getState().getStatus(), is("created"));
        assertThat(paymentEventsResponse.getEvents().get(0).getState().isFinished(), is(false));
        assertThat(paymentEventsResponse.getEvents().get(0).getUpdated(), matchesRegex("(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})\\.(\\d{3})Z"));
        assertThat(paymentEventsResponse.getEvents().get(1).getPaymentId(), is(PAYMENT_ID));
        assertThat(paymentEventsResponse.getEvents().get(1).getPaymentLink().getPaymentLink().getHref(), is("http://publicapi.test.localhost/v1/payments/abc123"));
        assertThat(paymentEventsResponse.getEvents().get(1).getState().getStatus(), is("failed"));
        assertThat(paymentEventsResponse.getEvents().get(1).getState().isFinished(), is(true));
        assertThat(paymentEventsResponse.getEvents().get(1).getState().getCode(), is("P0010"));
        assertThat(paymentEventsResponse.getEvents().get(1).getState().getMessage(), is("Payment method rejected"));
        assertThat(paymentEventsResponse.getEvents().get(1).getUpdated(), matchesRegex("(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})\\.(\\d{3})Z"));
    }
}
