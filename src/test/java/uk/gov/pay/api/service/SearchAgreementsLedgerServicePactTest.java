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
import uk.gov.pay.api.ledger.model.AgreementSearchParams;
import uk.gov.pay.api.ledger.model.SearchResults;
import uk.gov.pay.api.ledger.service.LedgerUriGenerator;
import uk.gov.pay.api.model.TokenPaymentType;
import uk.gov.service.payments.commons.testing.pact.consumers.Pacts;

import java.time.Instant;
import java.util.Date;
import java.util.Map;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.mockito.Mockito.when;

@RunWith(MockitoJUnitRunner.class)
public class SearchAgreementsLedgerServicePactTest {
    @Rule
    public PactProviderRule ledgerRule = new PactProviderRule("ledger", this);
    @Mock
    private PublicApiConfig mockConfiguration;

    private LedgerService ledgerService;

    private static final String LEDGER_SERVICE_URL = "http://ledger.service.backend/";

    @Before
    public void setUp() {
        when(mockConfiguration.getLedgerUrl()).thenReturn(ledgerRule.getUrl());

        Client client = RestClientFactory.buildClient(new RestClientConfig(false));
        LedgerUriGenerator ledgerUriGenerator = new LedgerUriGenerator(mockConfiguration);

        ledgerService = new LedgerService(client, ledgerUriGenerator);
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact searchWithPageAndDisplaySizeShouldReturnCorrectPageAndPaginationLinks(PactDslWithProvider builder) {
        return builder
                .given("3 agreements exist for account",
                        Map.of("account_id", "777"))
                .uponReceiving("search agreements with page and display size params")
                .path("/v1/agreement")
                .method("GET")
                .matchQuery("display_size", "1")
                .matchQuery("page", "2")
                .matchQuery("account_id", "777")
                .matchQuery("exact_reference_match", "true")
                .willRespondWith()
                .headers(Map.of("Content-Type", "application/json"))
                .status(200)
                .body(new PactDslJsonBody()
                        .numberValue("page", 2)
                        .numberValue("total", 3)
                        .numberValue("count", 1)
                        .array("results")
                            .object()
                                .stringType("external_id", "5f8cgoad1k3q216rul5v2m3v0c")
                                .stringType("service_id", "bbd0591e01dc4410839978a6ef5a8a81")
                                .stringType("reference", "ref")
                                .stringType("description", "descr")
                                .stringType("status", "CREATED")
                                .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                        Date.from(Instant.parse("2023-01-10T11:09:17.443Z")))
                            .closeObject()
                        .closeArray()
                        .object("_links")
                            .object("self", new PactDslJsonBody()
                                    .matchUrl("href","http://ledger.service.backend", "v1", "agreement?account_id=777&page=2&display_size=1"))
                            .object("last_page", new PactDslJsonBody()
                                    .matchUrl("href","http://ledger.service.backend", "v1", "agreement?account_id=777&page=3&display_size=1"))
                            .object("first_page", new PactDslJsonBody()
                                    .matchUrl("href","http://ledger.service.backend", "v1", "agreement?account_id=777&page=1&display_size=1"))
                            .object("prev_page", new PactDslJsonBody()
                                    .matchUrl("href","http://ledger.service.backend", "v1", "agreement?account_id=777&page=1&display_size=1"))
                            .object("next_page", new PactDslJsonBody()
                                    .matchUrl("href","http://ledger.service.backend", "v1", "agreement?account_id=777&page=3&display_size=1"))
                        .closeObject()
                        .asBody())
                .toPact();
    }

    @Test
    @PactVerification(fragment = "searchWithPageAndDisplaySizeShouldReturnCorrectPageAndPaginationLinks")
    public void testSearchWithPageAndDisplaySizeShouldReturnCorrectPageAndPaginationLinks() {
        AgreementSearchParams params = new AgreementSearchParams(null, null, "2", "1");
        Account account = new Account("777", TokenPaymentType.CARD, "a-token-link");
        SearchResults<AgreementLedgerResponse> results = ledgerService.searchAgreements(account, params);

        assertThat(results.getResults().size(), is(1));
        assertThat(results.getCount(), is(1));
        assertThat(results.getTotal(), is(3));
        assertThat(results.getPage(), is(2));
        assertThat(results.getLinks().getSelf().getHref(), is(LEDGER_SERVICE_URL + "v1/agreement?account_id=777&page=2&display_size=1"));
        assertThat(results.getLinks().getFirstPage().getHref(), is(LEDGER_SERVICE_URL + "v1/agreement?account_id=777&page=1&display_size=1"));
        assertThat(results.getLinks().getLastPage().getHref(), is(LEDGER_SERVICE_URL + "v1/agreement?account_id=777&page=3&display_size=1"));
        assertThat(results.getLinks().getPrevPage().getHref(), is(LEDGER_SERVICE_URL + "v1/agreement?account_id=777&page=1&display_size=1"));
        assertThat(results.getLinks().getNextPage().getHref(), is(LEDGER_SERVICE_URL + "v1/agreement?account_id=777&page=3&display_size=1"));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact searchWithStatusShouldReturnCorrectAgreement(PactDslWithProvider builder) {
        return builder
                .given("3 agreements exist for account",
                        Map.of("account_id", "777"))
                .uponReceiving("search agreements with status")
                .path("/v1/agreement")
                .method("GET")
                .matchQuery("display_size", "20")
                .matchQuery("page", "1")
                .matchQuery("status", "active")
                .matchQuery("account_id", "777")
                .matchQuery("exact_reference_match", "true")
                .willRespondWith()
                .headers(Map.of("Content-Type", "application/json"))
                .status(200)
                .body(new PactDslJsonBody()
                        .numberValue("page", 1)
                        .numberValue("total", 1)
                        .numberValue("count", 1)
                        .array("results")
                        .object()
                        .stringType("external_id", "5f8cgoad1k3q216rul5v2m3v0c")
                        .stringType("service_id", "bbd0591e01dc4410839978a6ef5a8a81")
                        .stringType("reference", "ref")
                        .stringType("description", "descr")
                        .stringType("status", "ACTIVE")
                        .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                Date.from(Instant.parse("2023-01-10T11:09:17.443Z")))
                        .closeObject()
                        .closeArray()
                        .object("_links")
                        .object("self", new PactDslJsonBody()
                                .matchUrl("href","http://ledger.service.backend", "v1", "agreement?account_id=777&status=ACTIVE&page=1&display_size=20"))
                        .object("last_page", new PactDslJsonBody()
                                .matchUrl("href","http://ledger.service.backend", "v1", "agreement?account_id=777&status=ACTIVE&page=1&display_size=20"))
                        .object("first_page", new PactDslJsonBody()
                                .matchUrl("href","http://ledger.service.backend", "v1", "agreement?account_id=777&status=ACTIVE&page=1&display_size=20"))
                        .closeObject()
                        .asBody())
                .toPact();
    }

    @Test
    @PactVerification(fragment = "searchWithStatusShouldReturnCorrectAgreement")
    public void testSearchWithStatusShouldReturnCorrectAgreement() {
        AgreementSearchParams params = new AgreementSearchParams(null, "active", "1", "20");
        Account account = new Account("777", TokenPaymentType.CARD, "a-token-link");
        SearchResults<AgreementLedgerResponse> results = ledgerService.searchAgreements(account, params);
        assertThat(results.getResults().size(), is(1));
        assertThat(results.getResults().get(0).getStatus(), is("ACTIVE"));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact searchWithReferenceShouldReturnCorrectAgreement(PactDslWithProvider builder) {
        return builder
                .given("an agreement with payment instrument exists",
                        Map.of("account_id", "3456",
                                "agreement_external_id", "abcdefghijklmnopqrstuvwxyz",
                                "reference", "a-valid-reference"))
                .uponReceiving("search agreements with reference")
                .path("/v1/agreement")
                .method("GET")
                .matchQuery("display_size", "20")
                .matchQuery("page", "1")
                .matchQuery("reference", "a-valid-reference")
                .matchQuery("account_id", "3456")
                .matchQuery("exact_reference_match", "true")
                .willRespondWith()
                .headers(Map.of("Content-Type", "application/json"))
                .status(200)
                .body(new PactDslJsonBody()
                        .numberValue("page", 1)
                        .numberValue("total", 1)
                        .numberValue("count", 1)
                        .array("results")
                        .object()
                        .stringType("external_id", "5f8cgoad1k3q216rul5v2m3v0c")
                        .stringType("service_id", "bbd0591e01dc4410839978a6ef5a8a81")
                        .stringValue("reference", "a-valid-reference")
                        .stringType("description", "descr")
                        .stringType("status", "ACTIVE")
                        .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                Date.from(Instant.parse("2023-01-10T11:09:17.443Z")))
                        .closeObject()
                        .closeArray()
                        .object("_links")
                        .object("self", new PactDslJsonBody()
                                .matchUrl("href","http://ledger.service.backend", "v1", "agreement?account_id=3456&reference=a-valid-reference&page=1&display_size=20"))
                        .object("last_page", new PactDslJsonBody()
                                .matchUrl("href","http://ledger.service.backend", "v1", "agreement?account_id=3456&reference=a-valid-reference&page=1&display_size=20"))
                        .object("first_page", new PactDslJsonBody()
                                .matchUrl("href","http://ledger.service.backend", "v1", "agreement?account_id=3456&reference=a-valid-reference&page=1&display_size=20"))
                        .closeObject()
                        .asBody())
                .toPact();
    }

    @Test
    @PactVerification(fragment = "searchWithReferenceShouldReturnCorrectAgreement")
    public void testSearchWithReferenceShouldReturnCorrectAgreement() {
        AgreementSearchParams params = new AgreementSearchParams("a-valid-reference", null, "1", "20");
        Account account = new Account("3456", TokenPaymentType.CARD, "a-token-link");
        SearchResults<AgreementLedgerResponse> results = ledgerService.searchAgreements(account, params);
        assertThat(results.getResults().size(), is(1));
        assertThat(results.getResults().get(0).getReference(), is("a-valid-reference"));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact getOneAgreementNotFound(PactDslWithProvider builder) {
        return builder
                .given("an agreement with payment instrument exists",
                        Map.of("account_id", "3456",
                                "agreement_external_id", "abcdefghijklmnopqrstuvwxyz",
                                "reference", "a-valid-reference"))
                .uponReceiving("search agreement not found")
                .path("/v1/agreement")
                .method("GET")
                .matchQuery("display_size", "20")
                .matchQuery("page", "1")
                .matchQuery("reference", "invalid-reference")
                .matchQuery("account_id", "3456")
                .matchQuery("exact_reference_match", "true")
                .willRespondWith()
                .headers(Map.of("Content-Type", "application/json"))
                .status(200)
                .body(new PactDslJsonBody()
                        .numberValue("page", 1)
                        .numberValue("total", 0)
                        .numberValue("count", 0)
                        .array("results")
                        .closeArray()
                        .object("_links")
                        .object("self", new PactDslJsonBody()
                                .matchUrl("href","http://ledger.service.backend", "v1", "agreement?account_id=3456&reference=invalid-reference&page=1&display_size=20"))
                        .object("last_page", new PactDslJsonBody()
                                .matchUrl("href","http://ledger.service.backend", "v1", "agreement?account_id=3456&reference=invalid-reference&page=1&display_size=20"))
                        .object("first_page", new PactDslJsonBody()
                                .matchUrl("href","http://ledger.service.backend", "v1", "agreement?account_id=3456&reference=invalid-reference&page=1&display_size=20"))
                        .closeObject()
                        .asBody())
                .toPact();
    }

    @Test
    @PactVerification(fragment = "getOneAgreementNotFound")
    public void testGetOneAgreementNotFound() {
        AgreementSearchParams params = new AgreementSearchParams("invalid-reference", null, "1", "20");
        Account account = new Account("3456", TokenPaymentType.CARD, "a-token-link");
        SearchResults<AgreementLedgerResponse> results = ledgerService.searchAgreements(account, params);
        assertThat(results.getResults().size(), is(0));
        assertThat(results.getCount(), is(0));
        assertThat(results.getTotal(), is(0));
    }
}
