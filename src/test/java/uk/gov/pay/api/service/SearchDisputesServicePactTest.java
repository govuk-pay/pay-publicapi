package uk.gov.pay.api.service;

import au.com.dius.pact.consumer.dsl.PactDslJsonBody;
import au.com.dius.pact.consumer.dsl.PactDslWithProvider;
import au.com.dius.pact.consumer.junit.PactProviderRule;
import au.com.dius.pact.consumer.junit.PactVerification;
import au.com.dius.pact.core.model.RequestResponsePact;
import au.com.dius.pact.core.model.annotations.Pact;
import jakarta.ws.rs.client.Client;
import org.hamcrest.Matchers;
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
import uk.gov.pay.api.exception.SearchDisputesException;
import uk.gov.pay.api.ledger.service.LedgerUriGenerator;
import uk.gov.pay.api.model.TokenPaymentType;
import uk.gov.pay.api.model.search.PaginationDecorator;
import uk.gov.pay.api.model.search.dispute.DisputeForSearchResult;
import uk.gov.pay.api.model.search.dispute.DisputesSearchResults;
import uk.gov.service.payments.commons.testing.pact.consumers.Pacts;

import java.time.Instant;
import java.util.Date;
import java.util.Map;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.hasProperty;
import static org.hamcrest.Matchers.matchesRegex;
import static org.junit.Assert.assertThrows;
import static org.mockito.Mockito.when;

@RunWith(MockitoJUnitRunner.class)
public class SearchDisputesServicePactTest {
    @Rule
    public PactProviderRule ledgerRule = new PactProviderRule("ledger", this);

    @Mock
    private PublicApiConfig mockConfiguration;

    private SearchDisputesService service;

    private static final String accountId = "123456";
    private static final String tokenLink = "a-token-link";

    @Before
    public void setUp() {
        when(mockConfiguration.getLedgerUrl()).thenReturn(ledgerRule.getUrl());
        when(mockConfiguration.getBaseUrl()).thenReturn("http://publicapi.test.localhost/");

        Client client = RestClientFactory.buildClient(new RestClientConfig(false));
        LedgerUriGenerator ledgerUriGenerator = new LedgerUriGenerator(mockConfiguration);

        service = new SearchDisputesService(new LedgerService(client, ledgerUriGenerator),
                new PublicApiUriGenerator(mockConfiguration),
                new PaginationDecorator(mockConfiguration));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact searchDisputesBySettledDates(PactDslWithProvider builder) {
        return builder
                .given("a dispute lost transaction exists",
                        Map.of("gateway_account_id", accountId,
                                "transaction_external_id", "dispute97837509646393e3C",
                                "parent_external_id", "parent-abcde-12345"))
                .uponReceiving("search disputes by settled dates")
                .path("/v1/transaction")
                .method("GET")
                .matchQuery("page", "1")
                .matchQuery("display_size", "500")
                .matchQuery("from_settled_date", "2022-05-27")
                .matchQuery("to_settled_date", "2022-05-27")
                .matchQuery("account_id", "123456")
                .matchQuery("transaction_type", "DISPUTE")
                .matchQuery("status_version", "1")
                .willRespondWith()
                .status(200)
                .headers(Map.of("Content-Type", "application/json"))
                .body(new PactDslJsonBody()
                        .numberValue("count", 1)
                        .numberValue("total", 1)
                        .numberValue("page", 1)
                        .array("results")
                            .object()
                                .stringType("transaction_id", "dispute97837509646393e3C")
                                .numberType("amount", 1000)
                                .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                        Date.from(Instant.parse("2022-05-20T19:05:00.000Z")))
                                .datetime("evidence_due_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                        Date.from(Instant.parse("2022-05-27T19:05:00.000Z")))
                                .numberType("fee", 1500)
                                .numberType("net_amount", -2500)
                                .stringType("parent_transaction_id", "parent-abcde-12345")
                                .stringType("reason", "fraudulent")
                                .object("settlement_summary", new PactDslJsonBody()
                                        .date("settled_date", "yyyy-MM-dd"))
                                .object("state", new PactDslJsonBody()
                                        .booleanValue("finished", true)
                                        .stringValue("status", "lost"))
                                .stringType("transaction_type", "DISPUTE")
                            .closeObject()
                        .closeArray()
                        .object("_links")
                            .object("self", new PactDslJsonBody()
                                    .matchUrl("href","http://ledger.service.backend", "v1", "transaction" +
                                            "?account_id=123456&transaction_type=DISPUTE&from_settled_date=2022-05-27&to_settled_date=2022-05-27&page=1&display_size=500"))
                            .object("last_page", new PactDslJsonBody()
                                    .matchUrl("href","http://ledger.service.backend", "v1", "transaction" +
                                            "?account_id=123456&transaction_type=DISPUTE&from_settled_date=2022-05-27&to_settled_date=2022-05-27&page=1&display_size=500"))
                            .object("first_page", new PactDslJsonBody()
                                    .matchUrl("href","http://ledger.service.backend", "v1", "transaction" +
                                            "?account_id=123456&transaction_type=DISPUTE&from_settled_date=2022-05-27&to_settled_date=2022-05-27&page=1&display_size=500"))
                        .closeObject()
                        .asBody())
                .toPact();
    }

    @Test
    @PactVerification(fragment = "searchDisputesBySettledDates")
    public void testSearchDisputesBySettledDates() {
        Account account = new Account(accountId, TokenPaymentType.CARD, tokenLink);
        DisputesSearchParams.Builder paramsBuilder = new DisputesSearchParams.Builder();
        DisputesSearchParams params = paramsBuilder
                .withFromSettledDate("2022-05-27")
                .withToSettledDate("2022-05-27")
                .build();
        DisputesSearchResults results = service.searchDisputes(account, params);
        assertThat(results.getResults().size(), is(1));
        assertThat(results.getCount(), is(1));
        assertThat(results.getPage(), is(1));
        assertThat(results.getTotal(), is(1));
        assertThat(results.getLinks().getSelf().getHref(), is("http://publicapi.test.localhost/v1/disputes?from_settled_date=2022-05-27&to_settled_date=2022-05-27&display_size=500&page=1"));
        assertThat(results.getLinks().getFirstPage().getHref(), is("http://publicapi.test.localhost/v1/disputes?from_settled_date=2022-05-27&to_settled_date=2022-05-27&display_size=500&page=1"));
        assertThat(results.getLinks().getLastPage().getHref(), is("http://publicapi.test.localhost/v1/disputes?from_settled_date=2022-05-27&to_settled_date=2022-05-27&display_size=500&page=1"));

        DisputeForSearchResult dispute = results.getResults().get(0);
        assertThat(dispute.getDisputeId(), is("dispute97837509646393e3C"));
        assertThat(dispute.getReason(), is("fraudulent"));
        assertThat(dispute.getAmount(), is(1000L));
        assertThat(dispute.getFee(), is(1500L));
        assertThat(dispute.getNetAmount(), is(-2500L));
        assertThat(dispute.getPaymentId(), is("parent-abcde-12345"));
        assertThat(dispute.getCreatedDate(), matchesRegex("(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})\\.(\\d{3})Z"));
        assertThat(dispute.getEvidenceDueDate(), matchesRegex("(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})\\.(\\d{3})Z"));
        assertThat(dispute.getSettlementSummary().getSettledDate(), matchesRegex("(\\d{4})-(\\d{2})-(\\d{2})"));
        assertThat(dispute.getStatus(), is("lost"));
        assertThat(dispute.getLinks().getPayment().getHref(), is("http://publicapi.test.localhost/v1/payments/parent-abcde-12345"));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact searchDisputesByStatusShouldReturnFromLedgerandShouldRewriteQueryParamsAndLinks(PactDslWithProvider builder) {
        return builder
                .given("a dispute lost transaction exists",
                        Map.of("gateway_account_id", accountId,
                                "transaction_external_id", "dispute97837509646393e3C",
                                "parent_external_id", "parent-abcde-12345"))
                .uponReceiving("search disputes by state")
                .path("/v1/transaction")
                .method("GET")
                .matchQuery("page", "1")
                .matchQuery("display_size", "500")
                .matchQuery("state", "lost")
                .matchQuery("account_id", "123456")
                .matchQuery("transaction_type", "DISPUTE")
                .matchQuery("status_version", "1")
                .willRespondWith()
                .status(200)
                .headers(Map.of("Content-Type", "application/json"))
                .body(new PactDslJsonBody()
                        .numberValue("count", 1)
                        .numberValue("total", 1)
                        .numberValue("page", 1)
                        .array("results")
                            .object()
                                .stringType("transaction_id", "dispute97837509646393e3C")
                                .numberType("amount", 1000)
                                .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                        Date.from(Instant.parse("2022-05-20T19:05:00.000Z")))
                                .datetime("evidence_due_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                        Date.from(Instant.parse("2022-05-27T19:05:00.000Z")))
                                .numberType("fee", 1500)
                                .numberType("net_amount", -2500)
                                .stringType("parent_transaction_id", "parent-abcde-12345")
                                .stringType("reason", "fraudulent")
                                .object("settlement_summary", new PactDslJsonBody()
                                        .date("settled_date", "yyyy-MM-dd"))
                                .object("state", new PactDslJsonBody()
                                        .booleanValue("finished", true)
                                        .stringValue("status", "lost"))
                                .stringType("transaction_type", "DISPUTE")
                            .closeObject()
                        .closeArray()
                        .object("_links")
                        .object("self", new PactDslJsonBody()
                                .matchUrl("href","http://ledger.service.backend", "v1", "transaction" +
                                        "?account_id=123456&state=lost&transaction_type=DISPUTE&page=1&display_size=500"))
                        .object("last_page", new PactDslJsonBody()
                                .matchUrl("href","http://ledger.service.backend", "v1", "transaction" +
                                        "?account_id=123456&state=lost&transaction_type=DISPUTE&page=1&display_size=500"))
                        .object("first_page", new PactDslJsonBody()
                                .matchUrl("href","http://ledger.service.backend", "v1", "transaction" +
                                        "?account_id=123456&state=lost&transaction_type=DISPUTE&page=1&display_size=500"))
                        .closeObject()
                        .asBody())
                .toPact();
    }

    @Test
    @PactVerification(fragment = "searchDisputesByStatusShouldReturnFromLedgerandShouldRewriteQueryParamsAndLinks")
    public void testSearchDisputesByStatusShouldReturnFromLedgerandShouldRewriteQueryParamsAndLinks() {
        Account account = new Account(accountId, TokenPaymentType.CARD, tokenLink);
        DisputesSearchParams.Builder paramsBuilder = new DisputesSearchParams.Builder();
        DisputesSearchParams params = paramsBuilder
                .withStatus("lost")
                .build();
        DisputesSearchResults results = service.searchDisputes(account, params);
        assertThat(results.getResults().size(), is(1));
        assertThat(results.getCount(), is(1));
        assertThat(results.getPage(), is(1));
        assertThat(results.getTotal(), is(1));
        assertThat(results.getLinks().getSelf().getHref(), is("http://publicapi.test.localhost/v1/disputes?display_size=500&page=1&status=lost"));
        assertThat(results.getLinks().getFirstPage().getHref(), is("http://publicapi.test.localhost/v1/disputes?display_size=500&page=1&status=lost"));
        assertThat(results.getLinks().getLastPage().getHref(), is("http://publicapi.test.localhost/v1/disputes?display_size=500&page=1&status=lost"));

        DisputeForSearchResult dispute = results.getResults().get(0);
        assertThat(dispute.getDisputeId(), is("dispute97837509646393e3C"));
        assertThat(dispute.getReason(), is("fraudulent"));
        assertThat(dispute.getAmount(), is(1000L));
        assertThat(dispute.getFee(), is(1500L));
        assertThat(dispute.getNetAmount(), is(-2500L));
        assertThat(dispute.getPaymentId(), is("parent-abcde-12345"));
        assertThat(dispute.getCreatedDate(), matchesRegex("(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})\\.(\\d{3})Z"));
        assertThat(dispute.getEvidenceDueDate(), matchesRegex("(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})\\.(\\d{3})Z"));
        assertThat(dispute.getSettlementSummary().getSettledDate(), matchesRegex("(\\d{4})-(\\d{2})-(\\d{2})"));
        assertThat(dispute.getStatus(), is("lost"));
        assertThat(dispute.getLinks().getPayment().getHref(), is("http://publicapi.test.localhost/v1/payments/parent-abcde-12345"));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact searchDisputesByDatesShouldReturnFromLedger(PactDslWithProvider builder) {
        return builder
                .given("a dispute lost transaction exists",
                        Map.of("gateway_account_id", accountId,
                                "transaction_external_id", "dispute97837509646393e3C",
                                "parent_external_id", "parent-abcde-12345"))
                .uponReceiving("search disputes by dates")
                .path("/v1/transaction")
                .method("GET")
                .matchQuery("page", "1")
                .matchQuery("display_size", "500")
                .matchQuery("from_date", "2022-05-20T19:04:00Z")
                .matchQuery("to_date", "2022-05-20T19:06:00Z")
                .matchQuery("account_id", "123456")
                .matchQuery("transaction_type", "DISPUTE")
                .matchQuery("status_version", "1")
                .willRespondWith()
                .status(200)
                .headers(Map.of("Content-Type", "application/json"))
                .body(new PactDslJsonBody()
                        .numberValue("count", 1)
                        .numberValue("total", 1)
                        .numberValue("page", 1)
                        .array("results")
                            .object()
                                .stringType("transaction_id", "dispute97837509646393e3C")
                                .numberType("amount", 1000)
                                .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                        Date.from(Instant.parse("2022-05-20T19:05:00.000Z")))
                                .datetime("evidence_due_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                        Date.from(Instant.parse("2022-05-27T19:05:00.000Z")))
                                .numberType("fee", 1500)
                                .numberType("net_amount", -2500)
                                .stringType("parent_transaction_id", "parent-abcde-12345")
                                .stringType("reason", "fraudulent")
                                .object("settlement_summary", new PactDslJsonBody()
                                        .date("settled_date", "yyyy-MM-dd"))
                                .object("state", new PactDslJsonBody()
                                        .booleanValue("finished", true)
                                        .stringValue("status", "lost"))
                                .stringType("transaction_type", "DISPUTE")
                            .closeObject()
                        .closeArray()
                        .object("_links")
                        .object("self", new PactDslJsonBody()
                                .matchUrl("href","http://ledger.service.backend", "v1", "transaction" +
                                        "?account_id=123456&from_date=2022-05-20T19%3A04%3A00Z&to_date=2022-05-20T19%3A06%3A00Z&transaction_type=DISPUTE&page=1&display_size=500"))
                        .object("last_page", new PactDslJsonBody()
                                .matchUrl("href","http://ledger.service.backend", "v1", "transaction" +
                                        "?account_id=123456&from_date=2022-05-20T19%3A04%3A00Z&to_date=2022-05-20T19%3A06%3A00Z&transaction_type=DISPUTE&page=1&display_size=500"))
                        .object("first_page", new PactDslJsonBody()
                                .matchUrl("href","http://ledger.service.backend", "v1", "transaction" +
                                        "?account_id=123456&from_date=2022-05-20T19%3A04%3A00Z&to_date=2022-05-20T19%3A06%3A00Z&transaction_type=DISPUTE&page=1&display_size=500"))
                        .closeObject()
                        .asBody())
                .toPact();
    }

    @Test
    @PactVerification(fragment = "searchDisputesByDatesShouldReturnFromLedger")
    public void testSearchDisputesByDatesShouldReturnFromLedger() {
        Account account = new Account(accountId, TokenPaymentType.CARD, tokenLink);
        DisputesSearchParams.Builder paramsBuilder = new DisputesSearchParams.Builder();
        DisputesSearchParams params = paramsBuilder
                .withFromDate("2022-05-20T19:04:00Z")
                .withToDate("2022-05-20T19:06:00Z")
                .build();
        DisputesSearchResults results = service.searchDisputes(account, params);
        assertThat(results.getResults().size(), is(1));
        assertThat(results.getCount(), is(1));
        assertThat(results.getPage(), is(1));
        assertThat(results.getTotal(), is(1));
        assertThat(results.getLinks().getSelf().getHref(), is("http://publicapi.test.localhost/v1/disputes?from_date=2022-05-20T19%3A04%3A00Z&to_date=2022-05-20T19%3A06%3A00Z&display_size=500&page=1"));
        assertThat(results.getLinks().getFirstPage().getHref(), is("http://publicapi.test.localhost/v1/disputes?from_date=2022-05-20T19%3A04%3A00Z&to_date=2022-05-20T19%3A06%3A00Z&display_size=500&page=1"));
        assertThat(results.getLinks().getLastPage().getHref(), is("http://publicapi.test.localhost/v1/disputes?from_date=2022-05-20T19%3A04%3A00Z&to_date=2022-05-20T19%3A06%3A00Z&display_size=500&page=1"));

        DisputeForSearchResult dispute = results.getResults().get(0);
        assertThat(dispute.getDisputeId(), is("dispute97837509646393e3C"));
        assertThat(dispute.getReason(), is("fraudulent"));
        assertThat(dispute.getAmount(), is(1000L));
        assertThat(dispute.getFee(), is(1500L));
        assertThat(dispute.getNetAmount(), is(-2500L));
        assertThat(dispute.getPaymentId(), is("parent-abcde-12345"));
        assertThat(dispute.getCreatedDate(), matchesRegex("(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})\\.(\\d{3})Z"));
        assertThat(dispute.getEvidenceDueDate(), matchesRegex("(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})\\.(\\d{3})Z"));
        assertThat(dispute.getSettlementSummary().getSettledDate(), matchesRegex("(\\d{4})-(\\d{2})-(\\d{2})"));
        assertThat(dispute.getStatus(), is("lost"));
        assertThat(dispute.getLinks().getPayment().getHref(), is("http://publicapi.test.localhost/v1/payments/parent-abcde-12345"));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact searchDisputesNoResult(PactDslWithProvider builder) {
        return builder
                .given("a dispute lost transaction exists",
                        Map.of("gateway_account_id", accountId,
                                "transaction_external_id", "dispute97837509646393e3C",
                                "parent_external_id", "parent-abcde-12345"))
                .uponReceiving("search disputes by dates")
                .path("/v1/transaction")
                .method("GET")
                .matchQuery("page", "1")
                .matchQuery("display_size", "500")
                .matchQuery("from_date", "2021-05-20T19:04:00Z")
                .matchQuery("to_date", "2021-05-20T19:06:00Z")
                .matchQuery("account_id", "123456")
                .matchQuery("transaction_type", "DISPUTE")
                .matchQuery("status_version", "1")
                .willRespondWith()
                .status(200)
                .headers(Map.of("Content-Type", "application/json"))
                .body(new PactDslJsonBody()
                        .numberValue("count", 0)
                        .numberValue("total", 0)
                        .numberValue("page", 1)
                        .array("results")
                        .closeArray()
                        .object("_links")
                            .object("self", new PactDslJsonBody()
                                    .matchUrl("href","http://ledger.service.backend", "v1", "transaction" +
                                            "?account_id=123456&from_date=2021-05-20T19%3A04%3A00Z&to_date=2021-05-20T19%3A06%3A00Z&transaction_type=DISPUTE&page=1&display_size=500"))
                            .object("last_page", new PactDslJsonBody()
                                    .matchUrl("href","http://ledger.service.backend", "v1", "transaction" +
                                            "?account_id=123456&from_date=2021-05-20T19%3A04%3A00Z&to_date=2021-05-20T19%3A06%3A00Z&transaction_type=DISPUTE&page=1&display_size=500"))
                            .object("first_page", new PactDslJsonBody()
                                    .matchUrl("href","http://ledger.service.backend", "v1", "transaction" +
                                            "?account_id=123456&from_date=2021-05-20T19%3A04%3A00Z&to_date=2021-05-20T19%3A06%3A00Z&transaction_type=DISPUTE&page=1&display_size=500"))
                        .closeObject()
                        .asBody())
                .toPact();
    }

    @Test
    @PactVerification(fragment = "searchDisputesNoResult")
    public void searchDisputesNoResult() {
        Account account = new Account(accountId, TokenPaymentType.CARD, tokenLink);
        DisputesSearchParams.Builder paramsBuilder = new DisputesSearchParams.Builder();
        DisputesSearchParams params = paramsBuilder
                .withFromDate("2021-05-20T19:04:00Z")
                .withToDate("2021-05-20T19:06:00Z")
                .build();
        DisputesSearchResults results = service.searchDisputes(account, params);
        assertThat(results.getResults().size(), is(0));
        assertThat(results.getCount(), is(0));
        assertThat(results.getPage(), is(1));
        assertThat(results.getTotal(), is(0));
        assertThat(results.getLinks().getSelf().getHref(), is("http://publicapi.test.localhost/v1/disputes?from_date=2021-05-20T19%3A04%3A00Z&to_date=2021-05-20T19%3A06%3A00Z&display_size=500&page=1"));
        assertThat(results.getLinks().getFirstPage().getHref(), is("http://publicapi.test.localhost/v1/disputes?from_date=2021-05-20T19%3A04%3A00Z&to_date=2021-05-20T19%3A06%3A00Z&display_size=500&page=1"));
        assertThat(results.getLinks().getLastPage().getHref(), is("http://publicapi.test.localhost/v1/disputes?from_date=2021-05-20T19%3A04%3A00Z&to_date=2021-05-20T19%3A06%3A00Z&display_size=500&page=1"));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact shouldReturn404WhenSearchingWithNonExistentPageNumber(PactDslWithProvider builder) {
        return builder
                .given("a dispute lost transaction exists",
                        Map.of("gateway_account_id", accountId,
                                "transaction_external_id", "dispute97837509646393e3C",
                                "parent_external_id", "parent-abcde-12345"))
                .uponReceiving("search disputes by dates")
                .path("/v1/transaction")
                .method("GET")
                .matchQuery("page", "999")
                .matchQuery("display_size", "500")
                .matchQuery("account_id", "123456")
                .matchQuery("transaction_type", "DISPUTE")
                .matchQuery("status_version", "1")
                .willRespondWith()
                .status(404)
                .headers(Map.of("Content-Type", "application/json"))
                .toPact();
    }

    @Test
    @PactVerification(fragment = "shouldReturn404WhenSearchingWithNonExistentPageNumber")
    public void testShouldReturn404WhenSearchingWithNonExistentPageNumber() {
        Account account = new Account(accountId, TokenPaymentType.CARD, tokenLink);
        DisputesSearchParams.Builder paramsBuilder = new DisputesSearchParams.Builder();
        DisputesSearchParams params = paramsBuilder
                .withPage("999")
                .build();

        SearchDisputesException searchDisputesException = assertThrows(SearchDisputesException.class,
                () -> service.searchDisputes(account, params));

        assertThat(searchDisputesException, hasProperty("errorStatus", Matchers.is(404)));
    }
}
