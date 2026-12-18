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
import uk.gov.pay.api.model.RefundResponse;
import uk.gov.pay.api.model.TokenPaymentType;

import java.time.Instant;
import java.util.Date;
import java.util.Map;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.matchesRegex;
import static org.hamcrest.core.Is.is;
import static org.mockito.Mockito.when;

@RunWith(MockitoJUnitRunner.class)
public class GetPaymentRefundServicePactTest {

    private static final String ACCOUNT_ID = "123456";
    private static final String CHARGE_ID = "123456789";
    private static final String REFUND_ID = "r_123abc456def";

    private GetPaymentRefundService getPaymentService;

    @Rule
    public PactProviderRule connectorRule = new PactProviderRule("connector", this);
    
    @Rule
    public PactProviderRule ledgerRule = new PactProviderRule("ledger", this);

    @Mock
    private PublicApiConfig mockConfiguration;

    @Before
    public void setup() {
        when(mockConfiguration.getConnectorUrl()).thenReturn(connectorRule.getUrl());
        when(mockConfiguration.getLedgerUrl()).thenReturn(ledgerRule.getUrl());
        when(mockConfiguration.getBaseUrl()).thenReturn("http://publicapi.test.localhost/");

        PublicApiUriGenerator publicApiUriGenerator = new PublicApiUriGenerator(mockConfiguration);
        ConnectorUriGenerator connectorUriGenerator = new ConnectorUriGenerator(mockConfiguration);
        LedgerUriGenerator ledgerUriGenerator = new LedgerUriGenerator(mockConfiguration);
        Client client = RestClientFactory.buildClient(new RestClientConfig(false));
        getPaymentService = new GetPaymentRefundService(new ConnectorService(client, connectorUriGenerator),
                new LedgerService(client, ledgerUriGenerator), publicApiUriGenerator);
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact getConnectorRefund(PactDslWithProvider builder) {
        return builder
                .given("a payment refund exists",
                        Map.of("gateway_account_id", ACCOUNT_ID,
                                "charge_id", CHARGE_ID,
                                "refund_id", REFUND_ID,
                                "created_date", "2018-09-22T10:14:16.067Z"))
                .uponReceiving("get payment refund from connector")
                .method("GET")
                .path("/v1/api/accounts/" + ACCOUNT_ID + "/charges/" + CHARGE_ID + "/refunds/" + REFUND_ID)
                .willRespondWith()
                .status(200)
                .matchHeader("Content-Type", "application/json")
                .body(new PactDslJsonBody()
                        .stringType("refund_id", "r_123abc456def")
                        .numberType("amount", 100)
                        .numberType("fee", 2)
                        .numberType("net_amount", -102)
                        .stringType("status", "success")
                        .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                Date.from(Instant.parse("2018-09-22T10:14:16.067Z"))))
                .toPact();
    }
    
    @Test
    @PactVerification(value = {"connector"}, fragment = "getConnectorRefund")
    public void testGetConnectorRefund() {
        Account account = new Account(ACCOUNT_ID, TokenPaymentType.CARD, "a-token-link");

        RefundResponse refund = getPaymentService.getConnectorPaymentRefund(account, CHARGE_ID, REFUND_ID);

        assertThat(refund.getRefundId(), is(REFUND_ID));
        assertThat(refund.getStatus(), is("success"));
        assertThat(refund.getAmount(), is(100L));
        assertThat(refund.getFee(), is(2L));
        assertThat(refund.getNetAmount(), is(-102L));
        assertThat(refund.getCreatedDate(), matchesRegex("(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})\\.(\\d{3})Z"));
        assertThat(refund.getLinks().getPayment().getHref(), is("http://publicapi.test.localhost/v1/payments/123456789"));
        assertThat(refund.getLinks().getSelf().getHref(), is("http://publicapi.test.localhost/v1/payments/123456789/refunds/r_123abc456def"));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact getLedgerPaymentRefund(PactDslWithProvider builder) {
        return builder
                .given("a refund transaction for a transaction exists",
                        Map.of("gateway_account_id", ACCOUNT_ID,
                                "transaction_external_id", REFUND_ID,
                                "parent_external_id", CHARGE_ID))
                .uponReceiving("get a refund transaction for a transaction")
                .method("GET")
                .path("/v1/transaction/" + REFUND_ID)
                .matchQuery("account_id", ACCOUNT_ID)
                .matchQuery("parent_external_id", CHARGE_ID)
                .matchQuery("transaction_type", "REFUND")
                .matchQuery("status_version", "1")
                .willRespondWith()
                .status(200)
                .matchHeader("Content-Type", "application/json")
                .body(new PactDslJsonBody()
                        .stringType("transaction_id", "r_123abc456def")
                        .numberType("amount", 100)
                        .numberType("fee", 2)
                        .numberType("net_amount", -102)
                        .object("state", new PactDslJsonBody()
                                .stringType("status", "success")
                                .booleanType("finished", true))
                        .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                Date.from(Instant.parse("2018-09-22T10:14:16.067Z"))))
                .toPact();
    }
    
    @Test
    @PactVerification(value = {"ledger"}, fragment = "getLedgerPaymentRefund")
    public void testGetLedgerPaymentRefund() {
        Account account = new Account(ACCOUNT_ID, TokenPaymentType.CARD, "a-token-link");

        RefundResponse refund = getPaymentService.getLedgerPaymentRefund(account, CHARGE_ID, REFUND_ID);

        assertThat(refund.getRefundId(), is(REFUND_ID));
        assertThat(refund.getStatus(), is("success"));
        assertThat(refund.getAmount(), is(100L));
        assertThat(refund.getFee(), is(2L));
        assertThat(refund.getNetAmount(), is(-102L));
        assertThat(refund.getCreatedDate(), matchesRegex("(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})\\.(\\d{3})Z"));
        assertThat(refund.getLinks().getPayment().getHref(), is("http://publicapi.test.localhost/v1/payments/123456789"));
        assertThat(refund.getLinks().getSelf().getHref(), is("http://publicapi.test.localhost/v1/payments/123456789/refunds/r_123abc456def"));
    }
}
