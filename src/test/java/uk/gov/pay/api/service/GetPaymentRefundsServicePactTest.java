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
import uk.gov.pay.api.model.RefundsResponse;
import uk.gov.pay.api.model.TokenPaymentType;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.matchesRegex;
import static org.hamcrest.core.Is.is;
import static org.mockito.Mockito.when;

@RunWith(MockitoJUnitRunner.class)
public class GetPaymentRefundsServicePactTest {

    private static final String ACCOUNT_ID = "123456";
    
    @Rule
    public PactProviderRule ledgerRule = new PactProviderRule("ledger", this);
    
    @Mock
    private PublicApiConfig mockConfiguration;
    
    private GetPaymentRefundsService getPaymentRefundsService;

    @Before
    public void setUp() {
        when(mockConfiguration.getLedgerUrl()).thenReturn(ledgerRule.getUrl());
        when(mockConfiguration.getBaseUrl()).thenReturn("http://publicapi.test.localhost/");

        PublicApiUriGenerator publicApiUriGenerator = new PublicApiUriGenerator(mockConfiguration);
        LedgerUriGenerator ledgerUriGenerator = new LedgerUriGenerator(mockConfiguration);

        Client client = RestClientFactory.buildClient(new RestClientConfig(false));
        LedgerService ledgerService = new LedgerService(client, ledgerUriGenerator);

        getPaymentRefundsService = new GetPaymentRefundsService(ledgerService, publicApiUriGenerator);
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact returnRefundsForPaymentCorrectlyFromLedger(PactDslWithProvider builder) {
        return builder
                .given("refund transactions for a transaction exist",
                        Map.of("gateway_account_id", ACCOUNT_ID,
                                "transaction_external_id","ch_123abc456xyz"))
                .uponReceiving("get refund transactions for a transaction")
                .method("GET")
                .path("/v1/transaction/ch_123abc456xyz/transaction")
                .matchQuery("gateway_account_id", ACCOUNT_ID)
                .matchQuery("transaction_type", "REFUND")
                .willRespondWith()
                .status(200)
                .matchHeader("Content-Type", "application/json")
                .body(new PactDslJsonBody()
                        .stringType("parent_transaction_id", "ch_123abc456xyz")
                        .array("transactions")
                            .object()
                                .stringType("transaction_id", "refund-transaction-id1")
                                .numberType("amount", 100)
                                .numberType("fee", 2)
                                .numberType("net_amount", -102)
                                .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                        Date.from(Instant.parse("2018-09-22T10:14:16.067Z")))
                                .object("state", new PactDslJsonBody()
                                        .stringType("status", "submitted")
                                        .booleanType("finished", false))
                            .closeObject()
                            .object()
                                .stringType("transaction_id", "refund-transaction-id2")
                                .numberType("amount", 200)
                                .numberType("fee", 3)
                                .numberType("net_amount", -203)
                                .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                        Date.from(Instant.parse("2018-09-22T10:14:16.067Z")))
                                .object("state", new PactDslJsonBody()
                                        .stringType("status", "error")
                                        .booleanType("finished", true)
                                        .stringType("code", "P0050")
                                        .stringType("message", "Payment provider returned an error"))
                            .closeObject()
                        .closeArray()
                .asBody())
                .toPact();
    }

    @Test
    @PactVerification(fragment = "returnRefundsForPaymentCorrectlyFromLedger")
    public void testReturnRefundsForPaymentCorrectlyFromLedger() {
        Account account = new Account(ACCOUNT_ID, TokenPaymentType.CARD, "a-token-link");
        RefundsResponse response = getPaymentRefundsService.getLedgerTransactionTransactions(account, "ch_123abc456xyz");
        assertThat(response.getPaymentId(), is("ch_123abc456xyz"));
        assertThat(response.getLinks().getSelf().getHref(), is("http://publicapi.test.localhost/v1/payments/ch_123abc456xyz/refunds"));
        assertThat(response.getLinks().getPayment().getHref(), is("http://publicapi.test.localhost/v1/payments/ch_123abc456xyz"));

        List<RefundResponse> refunds = response.getEmbedded().getRefunds();
        assertThat(refunds.size(), is(2));
        
        assertThat(refunds.get(0).getRefundId(), is("refund-transaction-id1"));
        assertThat(refunds.get(0).getStatus(), is("submitted"));
        assertThat(refunds.get(0).getAmount(), is(100L));
        assertThat(refunds.get(0).getFee(), is(2L));
        assertThat(refunds.get(0).getNetAmount(), is(-102L));
        assertThat(refunds.get(0).getCreatedDate(), matchesRegex("(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})\\.(\\d{3})Z"));
        assertThat(refunds.get(0).getLinks().getPayment().getHref(), is("http://publicapi.test.localhost/v1/payments/ch_123abc456xyz"));
        assertThat(refunds.get(0).getLinks().getSelf().getHref(), is("http://publicapi.test.localhost/v1/payments/ch_123abc456xyz/refunds/refund-transaction-id1"));

        assertThat(refunds.get(1).getRefundId(), is("refund-transaction-id2"));
        assertThat(refunds.get(1).getStatus(), is("error"));
        assertThat(refunds.get(1).getAmount(), is(200L));
        assertThat(refunds.get(1).getFee(), is(3L));
        assertThat(refunds.get(1).getNetAmount(), is(-203L));
        assertThat(refunds.get(1).getCreatedDate(), matchesRegex("(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})\\.(\\d{3})Z"));
        assertThat(refunds.get(1).getLinks().getPayment().getHref(), is("http://publicapi.test.localhost/v1/payments/ch_123abc456xyz"));
        assertThat(refunds.get(1).getLinks().getSelf().getHref(), is("http://publicapi.test.localhost/v1/payments/ch_123abc456xyz/refunds/refund-transaction-id2"));
    }
}
