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
import uk.gov.pay.api.exception.SearchRefundsException;
import uk.gov.pay.api.ledger.service.LedgerUriGenerator;
import uk.gov.pay.api.model.TokenPaymentType;
import uk.gov.pay.api.model.search.PaginationDecorator;
import uk.gov.pay.api.model.search.card.SearchRefundsResults;

import java.time.Instant;
import java.util.Date;
import java.util.Map;

import static java.lang.String.format;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.hasProperty;
import static org.hamcrest.Matchers.matchesRegex;
import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.when;

@RunWith(MockitoJUnitRunner.class)
public class SearchRefundsServicePactTest {

    @Rule
    public PactProviderRule ledgerRule = new PactProviderRule("ledger", this);
    @Mock
    private PublicApiConfig mockConfiguration;

    private SearchRefundsService searchRefundsService;
    private String ACCOUNT_ID = "888";
    private static final String tokenLink = "a-token-link";

    @Before
    public void setUp() {
        when(mockConfiguration.getLedgerUrl()).thenReturn(ledgerRule.getUrl());
        when(mockConfiguration.getBaseUrl()).thenReturn("http://publicapi.test.localhost/");

        Client client = RestClientFactory.buildClient(new RestClientConfig(false));
        LedgerUriGenerator ledgerUriGenerator = new LedgerUriGenerator(mockConfiguration);

        searchRefundsService = new SearchRefundsService(
                new LedgerService(client, ledgerUriGenerator),
                new PublicApiUriGenerator(mockConfiguration),
                new PaginationDecorator(mockConfiguration));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact getAllRefundsShouldReturnFromLedger(PactDslWithProvider builder) {
        return builder
                .given("refund transactions exists for a gateway account",
                        Map.of("gateway_account_id", "777"))
                .uponReceiving("Return all refunds when refunds exist, filtering by from and to date")
                .path("/v1/transaction")
                .method("GET")
                .matchQuery("from_date", "2018-09-21T13:22:55Z")
                .matchQuery("to_date", "2018-10-23T13:24:55Z")
                .matchQuery("page", "1")
                .matchQuery("display_size", "500")
                .matchQuery("account_id","777")
                .matchQuery("transaction_type", "REFUND")
                .matchQuery("status_version", "1")
                .willRespondWith()
                .status(200)
                .matchHeader("Content-Type", "application/json")
                .body(new PactDslJsonBody()
                        .numberValue("total", 2)
                        .numberValue("count", 2)
                        .numberValue("page", 1)
                        .array("results")
                                .object()
                                        .stringType("transaction_id", "111111")
                                        .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                                Date.from(Instant.parse("2018-09-22T10:14:16.067Z")))
                                        .stringType("parent_transaction_id", "someExternalId1")
                                        .numberType("amount", 150)
                                        .numberType("fee", 2)
                                        .numberType("net_amount", -152)
                                        .object("state", new PactDslJsonBody()
                                            .stringType("status", "success")
                                            .booleanType("finished", true))
                                .closeObject()
                                .object()
                                    .stringType("transaction_id", "222222")
                                    .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                            Date.from(Instant.parse("2018-10-22T10:16:16.067Z")))
                                    .stringType("parent_transaction_id", "someExternalId2")
                                    .numberType("amount", 250)
                                    .numberType("fee", 3)
                                    .numberType("net_amount", -253)
                                    .object("state", new PactDslJsonBody()
                                        .stringType("status", "success")
                                        .booleanType("finished", true))
                                .closeObject()
                        .closeArray()
                        .object("_links")
                            .object("self", new PactDslJsonBody()
                                .matchUrl("href","http://ledger.service.backend", "v1", "transaction?account_id=777" +
                                "&from_date=2018-09-21T13%3A22%3A55Z&to_date=2018-10-23T13%3A24%3A55Z&transaction_type=REFUND&page=1&display_size=500"))
                        .asBody())
                .toPact();
    }

    @Test
    @PactVerification(fragment = "getAllRefundsShouldReturnFromLedger")
    public void testGetAllRefundsShouldReturnFromLedger() {
        RefundsParams params = new RefundsParams("2018-09-21T13:22:55Z", "2018-10-23T13:24:55Z", "1", "500", null, null);
        String accountId = "777";
        String refundId1 = "111111";
        String refundId2 = "222222";
        Account account = new Account(accountId, TokenPaymentType.CARD, tokenLink);
        SearchRefundsResults results = searchRefundsService.searchLedgerRefunds(account, params);

        assertThat(results.getResults().size(), is(2));
        assertThat(results.getCount(), is(2));
        assertThat(results.getTotal(), is(2));
        assertThat(results.getPage(), is(1));
        assertThat(results.getResults().get(0).getStatus(), is("success"));
        assertThat(results.getResults().get(0).getCreatedDate(), matchesRegex("(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})\\.(\\d{3})Z"));
        assertThat(results.getResults().get(0).getRefundId(), is(refundId1));
        assertThat(results.getResults().get(0).getChargeId(), is("someExternalId1"));
        assertThat(results.getResults().get(0).getAmount(), is(150L));
        assertThat(results.getResults().get(0).getFee(), is(2L));
        assertThat(results.getResults().get(0).getNetAmount(), is(-152L));
        assertThat(results.getResults().get(0).getLinks().getSelf().getHref(), is(format("http://publicapi.test.localhost/v1/payments/someExternalId1/refunds/%s", refundId1)));
        assertThat(results.getResults().get(0).getLinks().getPayment().getHref(), is("http://publicapi.test.localhost/v1/payments/someExternalId1"));

        assertThat(results.getResults().get(1).getStatus(), is("success"));
        assertThat(results.getResults().get(1).getCreatedDate(), matchesRegex("(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})\\.(\\d{3})Z"));
        assertThat(results.getResults().get(1).getRefundId(), is(refundId2));
        assertThat(results.getResults().get(1).getChargeId(), is("someExternalId2"));
        assertThat(results.getResults().get(1).getAmount(), is(250L));
        assertThat(results.getResults().get(1).getFee(), is(3L));
        assertThat(results.getResults().get(1).getNetAmount(), is(-253L));
        assertThat(results.getResults().get(1).getLinks().getSelf().getHref(), is(format("http://publicapi.test.localhost/v1/payments/someExternalId2/refunds/%s", refundId2)));
        assertThat(results.getResults().get(1).getLinks().getPayment().getHref(), is("http://publicapi.test.localhost/v1/payments/someExternalId2"));

        assertThat(results.getLinks().getSelf().getHref(), is("http://publicapi.test.localhost/v1/refunds?from_date=2018-09-21T13%3A22%3A55Z&to_date=2018-10-23T13%3A24%3A55Z&display_size=500&page=1"));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact searchForAllExistingRefundsWithDisplaySizeTwo(PactDslWithProvider builder) {
        return builder
                .given("refund transactions exists for a gateway account",
                        Map.of("gateway_account_id", "777"))
                .uponReceiving("Return all refunds when refunds exist, filtering by from and to date, with display size of two")
                .path("/v1/transaction")
                .method("GET")
                .matchQuery("page", "1")
                .matchQuery("display_size", "2")
                .matchQuery("account_id","777")
                .matchQuery("transaction_type", "REFUND")
                .matchQuery("status_version", "1")
                .willRespondWith()
                .status(200)
                .matchHeader("Content-Type", "application/json")
                .body(new PactDslJsonBody()
                        .numberValue("total", 2)
                        .numberValue("count", 2)
                        .numberValue("page", 1)
                        .array("results")
                            .object()
                                .stringType("transaction_id", "111111")
                                .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                        Date.from(Instant.parse("2018-09-22T10:14:16.067Z")))
                                .stringType("parent_transaction_id", "someExternalId1")
                                .numberType("amount", 150)
                                .numberType("fee", 2)
                                .numberType("net_amount", -152)
                                .object("state", new PactDslJsonBody()
                                    .stringType("status", "success")
                                    .booleanType("finished", true))
                            .closeObject()
                            .object()
                                .stringType("transaction_id", "222222")
                                .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                        Date.from(Instant.parse("2018-10-22T10:16:16.067Z")))
                                .stringType("parent_transaction_id", "someExternalId2")
                                .numberType("amount", 250)
                                .numberType("fee", 3)
                                .numberType("net_amount", -253)
                                .object("state", new PactDslJsonBody()
                                    .stringType("status", "success")
                                    .booleanType("finished", true))
                            .closeObject()
                        .closeArray()
                        .object("_links")
                            .object("self", new PactDslJsonBody()
                                .matchUrl("href","http://ledger.service.backend", "v1", 
                                    "transaction?account_id=777&transaction_type=REFUND&page=1&display_size=2"))
                        .asBody())
                .toPact();
    }

    @Test
    @PactVerification(fragment = "searchForAllExistingRefundsWithDisplaySizeTwo")
    public void testSearchForAllExistingRefundsWithDisplaySizeTwo() {
        String accountId = "777";
        Account account = new Account(accountId, TokenPaymentType.CARD, tokenLink);
        RefundsParams params = new RefundsParams(null, null, "1", "2", null, null);
        SearchRefundsResults results = searchRefundsService.searchLedgerRefunds(account, params);
        assertThat(results.getResults().size(), is(2));
        assertThat(results.getCount(), is(2));
        assertThat(results.getTotal(), is(2));
        assertThat(results.getPage(), is(1));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact getAllRefundsShouldReturnNoRefundsFromLedgerWhenThereAreNone(PactDslWithProvider builder) {
        return builder
                .given("a payment transaction exists",
                        Map.of("transaction_external_id", "charge97837509646393e3C",
                                "gateway_account_id", "888",
                                "cardholder_name", "J. Smith"))
                .uponReceiving("Return no refunds when no refunds exist")
                .path("/v1/transaction")
                .method("GET")
                .matchQuery("page", "1")
                .matchQuery("display_size", "1")
                .matchQuery("account_id", "888")
                .matchQuery("transaction_type", "REFUND")
                .matchQuery("status_version", "1")
                .willRespondWith()
                .status(200)
                .matchHeader("Content-Type", "application/json")
                .body(new PactDslJsonBody()
                        .numberValue("total", 0)
                        .numberValue("count", 0)
                        .numberValue("page", 1)
                        .array("results")
                        .closeArray()
                        .asBody()
                ).toPact();
    }

    @Test
    @PactVerification(fragment = "getAllRefundsShouldReturnNoRefundsFromLedgerWhenThereAreNone")
    public void testGetAllRefundsShouldReturnNoRefundsFromLedgerWhenThereAreNone() {
        Account account = new Account(ACCOUNT_ID, TokenPaymentType.CARD, tokenLink);
        RefundsParams params = new RefundsParams(null, null, "1", "1", null, null);
        SearchRefundsResults results = searchRefundsService.searchLedgerRefunds(account, params);
        assertThat(results.getCount(), is(0));
        assertThat(results.getTotal(), is(0));
        assertThat(results.getPage(), is(1));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact return404WhenSearchingWithNonExistentPageNumber(PactDslWithProvider builder) {
        return builder
                .given("refund transactions exists for a gateway account",
                        Map.of("gateway_account_id", "888"))
                .uponReceiving("Return not found when no refunds exist")
                .path("/v1/transaction")
                .method("GET")
                .matchQuery("page", "999")
                .matchQuery("display_size", "500")
                .matchQuery("account_id", "888")
                .matchQuery("transaction_type", "REFUND")
                .matchQuery("status_version", "1")
                .willRespondWith()
                .status(404)
                .toPact();
    }

    @Test
    @PactVerification(fragment = "return404WhenSearchingWithNonExistentPageNumber")
    public void testReturn404WhenSearchingWithNonExistentPageNumber() {
        Account account = new Account(ACCOUNT_ID, TokenPaymentType.CARD, tokenLink);
        RefundsParams params = new RefundsParams(null, null, "999", "500", null, null);

        SearchRefundsException searchRefundsException = assertThrows(SearchRefundsException.class,
                () -> searchRefundsService.searchLedgerRefunds(account, params));

        assertThat(searchRefundsException, hasProperty("errorStatus", is(404)));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact returnARefundWhenSearchingWithSettledDates(PactDslWithProvider builder) {
        return builder
                .given("three payments with payout dates exists",
                        Map.of("gateway_account_id", "123456"))
                .uponReceiving("Return all refunds when refunds exist, filtering by settled dates")
                .path("/v1/transaction")
                .method("GET")
                .matchQuery("page", "1")
                .matchQuery("display_size", "500")
                .matchQuery("account_id", "123456")
                .matchQuery("from_settled_date", "2020-09-19")
                .matchQuery("to_settled_date", "2020-09-20")
                .matchQuery("transaction_type", "REFUND")
                .matchQuery("status_version", "1")
                .willRespondWith()
                .status(200)
                .matchHeader("Content-Type", "application/json")
                .body(new PactDslJsonBody()
                        .numberValue("total", 1)
                        .numberValue("count", 1)
                        .numberValue("page", 1)
                        .array("results")
                            .object()
                                .stringType("transaction_id", "111111")
                                .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                        Date.from(Instant.parse("2018-09-22T10:14:16.067Z")))
                                .stringType("parent_transaction_id", "someExternalId1")
                                .numberType("amount", 150)
                                .object("settlement_summary", new PactDslJsonBody()
                                    .date("settled_date", "yyyy-MM-dd"))
                                .object("state", new PactDslJsonBody()
                                    .stringType("status", "submitted")
                                    .booleanType("finished", false))
                            .closeObject()
                        .closeArray()
                        .object("_links")
                            .object("self", new PactDslJsonBody()
                                .matchUrl("href","http://ledger.service.backend", "v1", "transaction?account_id=123456" +
                                    "&transaction_type=REFUND&from_settled_date=2020-09-19&to_settled_date=2020-09-20&page=1&display_size=500"))
                        .asBody())
                .toPact();
    }

    @Test
    @PactVerification(fragment = "returnARefundWhenSearchingWithSettledDates")
    public void testReturnARefundWhenSearchingWithSettledDates() {
        String accountId = "123456";
        Account account = new Account(accountId, TokenPaymentType.CARD, tokenLink);
        RefundsParams params = new RefundsParams(null, null, "1", "500", "2020-09-19", "2020-09-20");
        SearchRefundsResults results = searchRefundsService.searchLedgerRefunds(account, params);
        assertThat(results.getResults().size(), is(1));
        assertThat(results.getCount(), is(1));
        assertThat(results.getTotal(), is(1));
        assertThat(results.getPage(), is(1));
        assertThat(results.getResults().get(0).getSettlementSummary().getSettledDate(), matchesRegex("(\\d{4})-(\\d{2})-(\\d{2})"));
    }
}
