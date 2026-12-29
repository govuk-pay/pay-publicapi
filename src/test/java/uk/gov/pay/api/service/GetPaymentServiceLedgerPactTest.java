package uk.gov.pay.api.service;

import au.com.dius.pact.consumer.dsl.PactDslJsonBody;
import au.com.dius.pact.consumer.dsl.PactDslWithProvider;
import au.com.dius.pact.consumer.junit.PactProviderRule;
import au.com.dius.pact.consumer.junit.PactVerification;
import au.com.dius.pact.core.model.RequestResponsePact;
import au.com.dius.pact.core.model.annotations.Pact;
import com.github.tomakehurst.wiremock.junit.WireMockClassRule;
import jakarta.ws.rs.client.Client;
import org.junit.Before;
import org.junit.ClassRule;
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
import uk.gov.pay.api.model.PaymentState;
import uk.gov.pay.api.model.TokenPaymentType;
import uk.gov.pay.api.model.Wallet;
import uk.gov.pay.api.model.links.PaymentWithAllLinks;
import uk.gov.pay.api.utils.mocks.ConnectorMockClient;
import uk.gov.service.payments.commons.model.AuthorisationMode;
import uk.gov.service.payments.commons.model.SupportedLanguage;
import uk.gov.service.payments.commons.testing.pact.consumers.Pacts;

import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.Optional;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesRegex;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.core.Is.is;
import static org.mockito.Mockito.when;
import static uk.gov.service.payments.commons.testing.port.PortFactory.findFreePort;

@RunWith(MockitoJUnitRunner.class)
public class GetPaymentServiceLedgerPactTest {

    private static final String ACCOUNT_ID = "123456";
    private static final String tokenLink = "a-token-link";
    private static final String CHARGE_ID_NON_EXISTENT_IN_CONNECTOR = "ch_123abc456xyz";
    private static final int CONNECTOR_PORT = findFreePort();

    private GetPaymentService getPaymentService;

    @ClassRule
    public static WireMockClassRule connectorRule = new WireMockClassRule(CONNECTOR_PORT);

    @Rule
    public PactProviderRule ledgerRule = new PactProviderRule("ledger", this);

    @Mock
    private PublicApiConfig mockConfiguration;

    @Before
    public void setup() {
        connectorRule.resetAll();
        when(mockConfiguration.getConnectorUrl()).thenReturn("http://localhost:" + CONNECTOR_PORT);
        when(mockConfiguration.getLedgerUrl()).thenReturn(ledgerRule.getUrl());
        when(mockConfiguration.getBaseUrl()).thenReturn("http://publicapi.test.localhost/");

        ConnectorMockClient connectorMockClient = new ConnectorMockClient(connectorRule);
        connectorMockClient.respondChargeNotFound(ACCOUNT_ID, CHARGE_ID_NON_EXISTENT_IN_CONNECTOR, "not found");

        PublicApiUriGenerator publicApiUriGenerator = new PublicApiUriGenerator(mockConfiguration);
        ConnectorUriGenerator connectorUriGenerator = new ConnectorUriGenerator(mockConfiguration);
        LedgerUriGenerator ledgerUriGenerator = new LedgerUriGenerator(mockConfiguration);
        Client client = RestClientFactory.buildClient(new RestClientConfig(false));
        getPaymentService = new GetPaymentService(publicApiUriGenerator,
                new ConnectorService(client, connectorUriGenerator),
                new LedgerService(client, ledgerUriGenerator));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact getPaymentWithMetadataFromLedger(PactDslWithProvider builder) {
        String chargeId = "ch_123abc456xyz";
        return builder
                .given("a transaction with metadata exists",
                        Map.of("account_id", "123456",
                                "charge_id", chargeId,
                                "metadata", "{\"ledger_code\":123, \"some_key\":\"key\"}"))
                .uponReceiving("get a charge with metadata")
                .path("/v1/transaction/" + chargeId)
                .method("GET")
                .matchQuery("account_id", ACCOUNT_ID)
                .matchQuery("transaction_type", "PAYMENT")
                .matchQuery("status_version", "1")
                .willRespondWith()
                .status(200)
                .headers(Map.of("Content-Type", "application/json"))
                .body(new PactDslJsonBody()
                        .object("metadata", new PactDslJsonBody()
                                .stringValue("some_key", "key")
                                .numberValue("ledger_code", 123))
                        .numberValue("amount", 100)
                        .object("state", new PactDslJsonBody()
                                .booleanValue("finished", false)
                                .stringValue("status", "created"))
                        .stringType("transaction_id", chargeId)
                        .stringType("return_url", "https://example.org/transactions")
                        .stringType("payment_provider", "sandbox")
                        .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                Date.from(Instant.parse("2018-10-16T10:46:02.121Z")))
                        .booleanValue("delayed_capture", false)
                        .object("refund_summary", new PactDslJsonBody()
                                .stringValue("status", "available")
                                .nullValue("user_external_id")
                                .numberType("amount_available", 100)
                                .numberValue("amount_submitted", 0))
                        .object("settlement_summary", new PactDslJsonBody()
                                .nullValue("capture_submit_time")
                                .nullValue("captured_date"))
                        .booleanType("delayed_capture", false)
                        .asBody()
                ).toPact();
    }

    @Test
    @PactVerification(fragment = "getPaymentWithMetadataFromLedger")
    public void testGetPaymentWithMetadataFromLedger() {
        Account account = new Account(ACCOUNT_ID, TokenPaymentType.CARD, tokenLink);
        PaymentWithAllLinks paymentResponse = getPaymentService.getPayment(account, CHARGE_ID_NON_EXISTENT_IN_CONNECTOR);
        assertThat(paymentResponse.getMetadata(), is(notNullValue()));
        assertThat(paymentResponse.getMetadata().getMetadata().isEmpty(), is(false));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact providerIdIsAvailableWhenPaymentIsSubmittedLedger(PactDslWithProvider builder) {
        String chargeId = "ch_123abc456xyz";
        return builder
                .given("a transaction with a gateway transaction id exists",
                        Map.of("account_id", "123456",
                                "charge_id", chargeId,
                                "gateway_transaction_id", "gateway-tx-123456"))
                .uponReceiving("get a charge request with authorisation success state")
                .path("/v1/transaction/" + chargeId)
                .method("GET")
                .matchQuery("account_id", ACCOUNT_ID)
                .matchQuery("transaction_type", "PAYMENT")
                .matchQuery("status_version", "1")
                .willRespondWith()
                .status(200)
                .headers(Map.of("Content-Type", "application/json"))
                .body(new PactDslJsonBody()
                        .numberValue("amount", 100)
                        .stringValue("gateway_transaction_id", "gateway-tx-123456")
                        .object("state", new PactDslJsonBody()
                                .booleanValue("finished", false)
                                .stringValue("status", "created"))
                        .stringType("description", "Test description")
                        .stringType("reference", "aReference")
                        .stringType("language", "en")
                        .stringType("transaction_id", chargeId)
                        .stringType("return_url", "https://example.org/transactions")
                        .stringType("payment_provider", "sandbox")
                        .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                Date.from(Instant.parse("2020-09-19T00:00:01.000Z")))
                        .booleanValue("delayed_capture", false)
                        .object("refund_summary", new PactDslJsonBody()
                                .stringValue("status", "available")
                                .nullValue("user_external_id")
                                .numberType("amount_available", 100)
                                .numberValue("amount_submitted", 0))
                        .object("settlement_summary", new PactDslJsonBody()
                                .nullValue("capture_submit_time")
                                .nullValue("captured_date"))
                        .asBody()
                ).toPact();
    }
    
    @Test
    @PactVerification(fragment = "providerIdIsAvailableWhenPaymentIsSubmittedLedger")
    public void testProviderIdIsAvailableWhenPaymentIsSubmittedLedger() {
        Account account = new Account(ACCOUNT_ID, TokenPaymentType.CARD, tokenLink);
        PaymentWithAllLinks paymentResponse = getPaymentService.getPayment(account, CHARGE_ID_NON_EXISTENT_IN_CONNECTOR);
        assertThat(paymentResponse.getProviderId(), is("gateway-tx-123456"));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact getPaymentFromLedger(PactDslWithProvider builder) {
        String chargeId = "ch_123abc456xyz";
        return builder
                .given("a transaction with delayed capture true exists",
                        Map.of("account_id", "123456",
                                "charge_id", chargeId))
                .uponReceiving("get a charge request with delayed capture true")
                .path("/v1/transaction/" + chargeId)
                .method("GET")
                .matchQuery("account_id", ACCOUNT_ID)
                .matchQuery("transaction_type", "PAYMENT")
                .matchQuery("status_version", "1")
                .willRespondWith()
                .status(200)
                .headers(Map.of("Content-Type", "application/json"))
                .body(new PactDslJsonBody()
                        .numberValue("amount", 100)
                        .object("state", new PactDslJsonBody()
                                .booleanValue("finished", false)
                                .stringValue("status", "created"))
                        .stringType("description", "Test description")
                        .stringType("reference", "aReference")
                        .stringType("language", "en")
                        .stringType("transaction_id", chargeId)
                        .stringType("return_url", "https://somewhere.gov.uk/rainbow/1")
                        .stringType("payment_provider", "sandbox")
                        .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                Date.from(Instant.parse("2018-09-07T13:12:02.121Z")))
                        .booleanValue("delayed_capture", true)
                        .stringValue("authorisation_mode", "web")
                        .object("refund_summary", new PactDslJsonBody()
                                .stringValue("status", "pending")
                                .nullValue("user_external_id")
                                .numberType("amount_available", 100)
                                .numberValue("amount_submitted", 0))
                        .object("settlement_summary", new PactDslJsonBody()
                                .nullValue("capture_submit_time")
                                .nullValue("captured_date"))
                        .asBody()
                ).toPact();
    }

    @Test
    @PactVerification(fragment = "getPaymentFromLedger")
    public void testGetPaymentFromLedger() {
        Account account = new Account(ACCOUNT_ID, TokenPaymentType.CARD, tokenLink);

        PaymentWithAllLinks paymentResponse = getPaymentService.getPayment(account, CHARGE_ID_NON_EXISTENT_IN_CONNECTOR);

        assertThat(paymentResponse.getAmount(), is(100L));
        assertThat(paymentResponse.getState(), is(new PaymentState("created", false)));
        assertThat(paymentResponse.getDescription(), is("Test description"));
        assertThat(paymentResponse.getReference(), is("aReference"));
        assertThat(paymentResponse.getLanguage(), is(SupportedLanguage.ENGLISH));
        assertThat(paymentResponse.getPaymentId(), is(CHARGE_ID_NON_EXISTENT_IN_CONNECTOR));
        assertThat(paymentResponse.getReturnUrl().get(), is("https://somewhere.gov.uk/rainbow/1"));
        assertThat(paymentResponse.getPaymentProvider(), is("sandbox"));
        assertThat(paymentResponse.getCreatedDate(), matchesRegex("(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})\\.(\\d{3})Z"));
        assertThat(paymentResponse.getDelayedCapture(), is(true));
        assertThat(paymentResponse.getCorporateCardSurcharge(), is(Optional.empty()));
        assertThat(paymentResponse.getTotalAmount(), is(Optional.empty()));
        assertThat(paymentResponse.getAuthorisationMode(), is(AuthorisationMode.WEB));
        assertThat(paymentResponse.getLinks().getSelf().getHref(), containsString("v1/payments/" + CHARGE_ID_NON_EXISTENT_IN_CONNECTOR));
        assertThat(paymentResponse.getLinks().getSelf().getMethod(), is("GET"));
        assertThat(paymentResponse.getLinks().getRefunds().getHref(), containsString("v1/payments/" + CHARGE_ID_NON_EXISTENT_IN_CONNECTOR + "/refunds"));
        assertThat(paymentResponse.getLinks().getRefunds().getMethod(), is("GET"));
        assertThat(paymentResponse.getLinks().getNextUrl(), is(nullValue()));
        assertThat(paymentResponse.getLinks().getNextUrlPost(), is(nullValue()));
        assertThat(paymentResponse.getLinks().getCapture(), is(nullValue()));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact getPaymentFromLedgerWithWalletType(PactDslWithProvider builder) {
        String chargeId = "ch_123abc456xyz";
        return builder
                .given("a transaction with wallet type APPLE_PAY exists",
                        Map.of("account_id", "123456",
                                "charge_id", chargeId))
                .uponReceiving("get a charge request for a wallet payment - ledger")
                .path("/v1/transaction/" + chargeId)
                .method("GET")
                .matchQuery("account_id", ACCOUNT_ID)
                .matchQuery("transaction_type", "PAYMENT")
                .matchQuery("status_version", "1")
                .willRespondWith()
                .status(200)
                .headers(Map.of("Content-Type", "application/json"))
                .body(new PactDslJsonBody()
                        .numberValue("amount", 100)
                        .object("state", new PactDslJsonBody()
                                .booleanValue("finished", false)
                                .stringValue("status", "capturable"))
                        .stringType("transaction_id", chargeId)
                        .stringType("payment_provider", "sandbox")
                        .booleanType("delayed_capture", false)
                        .stringValue("authorisation_mode", "web")
                        .stringType("wallet_type", "APPLE_PAY")
                        .object("card_details", new PactDslJsonBody()
                                .stringValue("cardholder_name", "J Doe"))
                        .asBody()
                ).toPact();
    }

    @Test
    @PactVerification(fragment = "getPaymentFromLedgerWithWalletType")
    public void testGetPaymentFromLedgerWithWalletType() {
        Account account = new Account(ACCOUNT_ID, TokenPaymentType.CARD, tokenLink);

        PaymentWithAllLinks paymentResponse = getPaymentService.getPayment(account, CHARGE_ID_NON_EXISTENT_IN_CONNECTOR);

        assertThat(paymentResponse.getAmount(), is(100L));
        assertThat(paymentResponse.getState(), is(new PaymentState("capturable", false)));
        assertThat(paymentResponse.getPaymentId(), is(CHARGE_ID_NON_EXISTENT_IN_CONNECTOR));
        assertThat(paymentResponse.getPaymentProvider(), is("sandbox"));
        assertThat(paymentResponse.getAuthorisationMode(), is(AuthorisationMode.WEB));
        assertThat(paymentResponse.getCardDetails().get().getCardHolderName(), is("J Doe"));
        assertThat(paymentResponse.getCardDetails().get().getWalletType().get(), is(Wallet.APPLE_PAY.getTitleCase()));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact getPaymentWithCorporateCardSurchargeFromLedger(PactDslWithProvider builder) {
        String chargeId = "ch_123abc456xyz";
        return builder
                .given("a transaction with corporate surcharge exists",
                        Map.of("account_id", "123456",
                                "charge_id", chargeId))
                .uponReceiving("get a charge request with corporate surcharge")
                .path("/v1/transaction/" + chargeId)
                .method("GET")
                .matchQuery("account_id", ACCOUNT_ID)
                .matchQuery("transaction_type", "PAYMENT")
                .matchQuery("status_version", "1")
                .willRespondWith()
                .status(200)
                .headers(Map.of("Content-Type", "application/json"))
                .body(new PactDslJsonBody()
                        .numberValue("amount", 2000)
                        .numberValue("corporate_card_surcharge", 250)
                        .numberValue("total_amount", 2250)
                        .object("state", new PactDslJsonBody()
                                .booleanValue("finished", false)
                                .stringValue("status", "created"))
                        .stringType("description", "Test description")
                        .stringType("reference", "aReference")
                        .stringType("language", "en")
                        .stringType("transaction_id", chargeId)
                        .stringType("return_url", "https://example.org/transactions")
                        .stringType("payment_provider", "sandbox")
                        .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                Date.from(Instant.parse("2020-09-19T00:00:01.000Z")))
                        .booleanType("delayed_capture", false)
                        .stringValue("authorisation_mode", "web")
                        .object("refund_summary", new PactDslJsonBody()
                                .stringValue("status", "available")
                                .nullValue("user_external_id")
                                .numberType("amount_available", 1000)
                                .numberValue("amount_submitted", 0))
                        .object("settlement_summary", new PactDslJsonBody()
                                .datetime("capture_submit_time", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                        Date.from(Instant.parse("2020-09-19T00:00:01.000Z")))
                                .date("captured_date", "yyyy-MM-dd"))
                        .asBody()
                ).toPact();
    }

    @Test
    @PactVerification(fragment = "getPaymentWithCorporateCardSurchargeFromLedger")
    public void testGetPaymentWithCorporateCardSurchargeFromLedger() {
        Account account = new Account(ACCOUNT_ID, TokenPaymentType.CARD, tokenLink);

        PaymentWithAllLinks paymentResponse = getPaymentService.getPayment(account, CHARGE_ID_NON_EXISTENT_IN_CONNECTOR);
        assertThat(paymentResponse.getCorporateCardSurcharge().get(), is(250L));
        assertThat(paymentResponse.getTotalAmount().get(), is(2250L));
        assertThat(paymentResponse.getLinks().getCapture(), is(nullValue()));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact getPaymentWithFeeAndNetAmountFromLedger(PactDslWithProvider builder) {
        String chargeId = "ch_123abc456xyz";
        return builder
                .given("a transaction with fee and net_amount exists",
                        Map.of("account_id", "123456",
                                "charge_id", chargeId))
                .uponReceiving("get a charge with fee and net amount")
                .path("/v1/transaction/" + chargeId)
                .method("GET")
                .matchQuery("account_id", ACCOUNT_ID)
                .matchQuery("transaction_type", "PAYMENT")
                .matchQuery("status_version", "1")
                .willRespondWith()
                .status(200)
                .headers(Map.of("Content-Type", "application/json"))
                .body(new PactDslJsonBody()
                        .numberValue("amount", 100)
                        .numberValue("fee", 5)
                        .numberValue("net_amount", 95)
                        .object("state", new PactDslJsonBody()
                                .booleanValue("finished", false)
                                .stringValue("status", "created"))
                        .stringType("description", "Test description")
                        .stringType("reference", "aReference")
                        .stringType("language", "en")
                        .stringType("transaction_id", chargeId)
                        .stringType("return_url", "https://example.org/transactions")
                        .stringType("payment_provider", "sandbox")
                        .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                Date.from(Instant.parse("2020-09-19T00:00:01.000Z")))
                        .booleanType("delayed_capture", false)
                        .stringValue("authorisation_mode", "web")
                        .object("refund_summary", new PactDslJsonBody()
                                .stringValue("status", "available")
                                .nullValue("user_external_id")
                                .numberType("amount_available", 1000)
                                .numberValue("amount_submitted", 0))
                        .object("settlement_summary", new PactDslJsonBody()
                                .nullValue("capture_submit_time")
                                .nullValue("captured_date"))
                        .asBody()
                ).toPact();
    }

    @Test
    @PactVerification(fragment = "getPaymentWithFeeAndNetAmountFromLedger")
    public void testGetPaymentWithFeeAndNetAmountFromLedger() {
        Account account = new Account(ACCOUNT_ID, TokenPaymentType.CARD, tokenLink);

        PaymentWithAllLinks paymentResponse = getPaymentService.getPayment(account, CHARGE_ID_NON_EXISTENT_IN_CONNECTOR);

        assertThat(paymentResponse.getPaymentId(), is(CHARGE_ID_NON_EXISTENT_IN_CONNECTOR));
        assertThat(paymentResponse.getPaymentProvider(), is("sandbox"));
        assertThat(paymentResponse.getAmount(), is(100L));
        assertThat(paymentResponse.getFee().get(), is(5L));
        assertThat(paymentResponse.getNetAmount().get(), is(95L));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact getPaymentWithSettledDate(PactDslWithProvider builder) {
        String chargeId = "ch_123abc456settlement";
        return builder
                .given("a payment with payout date exists",
                        Map.of("account_id", "123456",
                                "charge_id", chargeId,
                                "created_date", "2020-09-19T00:00:01.000Z",
                                "settled_date", "2020-09-19T19:05:01.000Z"))
                .uponReceiving("get a charge request with settlement date")
                .path("/v1/transaction/" + chargeId)
                .method("GET")
                .matchQuery("account_id", ACCOUNT_ID)
                .matchQuery("transaction_type", "PAYMENT")
                .matchQuery("status_version", "1")
                .willRespondWith()
                .status(200)
                .headers(Map.of("Content-Type", "application/json"))
                .body(new PactDslJsonBody()
                        .numberType("amount", 1000)
                        .object("state", new PactDslJsonBody()
                                .booleanValue("finished", true)
                                .stringValue("status", "success"))
                        .stringType("description", "Test description")
                        .stringType("reference", "aReference")
                        .stringType("language", "en")
                        .stringType("transaction_id", chargeId)
                        .stringType("return_url", "https://example.org/transactions")
                        .stringType("payment_provider", "sandbox")
                        .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                Date.from(Instant.parse("2020-09-19T00:00:01.000Z")))
                        .booleanType("delayed_capture", false)
                        .stringValue("authorisation_mode", "web")
                        .object("refund_summary", new PactDslJsonBody()
                                .stringValue("status", "available")
                                .nullValue("user_external_id")
                                .numberType("amount_available", 1000)
                                .numberValue("amount_submitted", 0))
                        .object("settlement_summary", new PactDslJsonBody()
                                .date("settled_date", "yyyy-MM-dd")
                                .datetime("capture_submit_time", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                        Date.from(Instant.parse("2020-09-19T00:00:01.000Z")))
                                .date("captured_date", "yyyy-MM-dd"))
                        .asBody()
                ).toPact();
    }

    @Test
    @PactVerification(fragment = "getPaymentWithSettledDate")
    public void testGetPaymentWithSettledDate() {
        Account account = new Account(ACCOUNT_ID, TokenPaymentType.CARD, tokenLink);

        PaymentWithAllLinks paymentResponse = getPaymentService.getPayment(account, "ch_123abc456settlement");
        assertThat(paymentResponse.getSettlementSummary().isPresent(), is(true));
        assertThat(paymentResponse.getSettlementSummary().get().getSettledDate(), matchesRegex("(\\d{4})-(\\d{2})-(\\d{2})"));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact getPaymentWithAuthorisationSummaryFromLedger(PactDslWithProvider builder) {
        String chargeId = "ch_123abc456xyz";
        return builder
                .given("a transaction with 3ds version exists",
                        Map.of("account_id", "123456",
                                "charge_id", chargeId))
                .uponReceiving("get a payment request with 3d secure version")
                .path("/v1/transaction/" + chargeId)
                .method("GET")
                .matchQuery("account_id", ACCOUNT_ID)
                .matchQuery("transaction_type", "PAYMENT")
                .matchQuery("status_version", "1")
                .willRespondWith()
                .status(200)
                .headers(Map.of("Content-Type", "application/json"))
                .body(new PactDslJsonBody()
                        .numberType("amount", 1000)
                        .object("state", new PactDslJsonBody()
                                .booleanValue("finished", false)
                                .stringValue("status", "created"))
                        .stringType("description", "Test description")
                        .stringType("reference", "aReference")
                        .stringType("language", "en")
                        .stringType("transaction_id", chargeId)
                        .stringType("return_url", "https://example.org/transactions")
                        .stringType("payment_provider", "sandbox")
                        .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                Date.from(Instant.parse("2020-09-19T00:00:01.000Z")))
                        .booleanType("delayed_capture", false)
                        .stringValue("authorisation_mode", "web")
                        .object("refund_summary", new PactDslJsonBody()
                                .stringValue("status", "pending")
                                .nullValue("user_external_id")
                                .numberType("amount_available", 1000)
                                .numberValue("amount_submitted", 0))
                        .object("settlement_summary", new PactDslJsonBody()
                                .nullValue("capture_submit_time")
                                .nullValue("captured_date"))
                        .object("authorisation_summary", new PactDslJsonBody()
                                .object("three_d_secure", new PactDslJsonBody()
                                        .booleanValue("required", true)
                                        .stringValue("version", "2.1.0")))
                        .asBody()
                ).toPact();
    }

    @Test
    @PactVerification(fragment = "getPaymentWithAuthorisationSummaryFromLedger")
    public void testGetPaymentWithAuthorisationSummaryFromLedger() {
        Account account = new Account(ACCOUNT_ID, TokenPaymentType.CARD, tokenLink);

        PaymentWithAllLinks paymentResponse = getPaymentService.getPayment(account, CHARGE_ID_NON_EXISTENT_IN_CONNECTOR);
        assertThat(paymentResponse.getAuthorisationSummary().getThreeDSecure().isRequired(), is(true));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact getRejectedPaymentWithCanRetryTrueFromLedger(PactDslWithProvider builder) {
        String chargeId = "ch_123abc456xyz";
        return builder
                .given("a recurring card payment with rejected state and can_retry equal to true exists",
                        Map.of("account_id", "123456",
                                "agreement_id", "123abc456agreement",
                                "charge_id", chargeId))
                .uponReceiving("get a recurring charge request with rejected state and can_retry equal to true")
                .path("/v1/transaction/" + chargeId)
                .method("GET")
                .matchQuery("account_id", ACCOUNT_ID)
                .matchQuery("transaction_type", "PAYMENT")
                .matchQuery("status_version", "1")
                .willRespondWith()
                .status(200)
                .headers(Map.of("Content-Type", "application/json"))
                .body(new PactDslJsonBody()
                        .numberType("amount", 1000)
                        .object("state", new PactDslJsonBody()
                                .booleanValue("finished", true)
                                .stringValue("code", "P0010")
                                .booleanValue("can_retry", true)
                                .stringValue("status", "failed"))
                        .stringType("description", "Test description")
                        .stringType("reference", "aReference")
                        .stringType("language", "en")
                        .stringType("transaction_id", chargeId)
                        .stringType("return_url", "https://example.org/transactions")
                        .stringType("payment_provider", "sandbox")
                        .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                Date.from(Instant.parse("2020-09-19T00:00:01.000Z")))
                        .booleanType("delayed_capture", false)
                        .stringValue("authorisation_mode", "agreement")
                        .object("refund_summary", new PactDslJsonBody()
                                .stringValue("status", "available")
                                .nullValue("user_external_id")
                                .numberType("amount_available", 1000)
                                .numberValue("amount_submitted", 0))
                        .object("settlement_summary", new PactDslJsonBody()
                                .nullValue("capture_submit_time")
                                .nullValue("captured_date"))
                        .asBody()
                ).toPact();
    }

    @Test
    @PactVerification(fragment = "getRejectedPaymentWithCanRetryTrueFromLedger")
    public void testGetRejectedPaymentWithCanRetryTrueFromLedger() {
        Account account = new Account(ACCOUNT_ID, TokenPaymentType.CARD, tokenLink);

        PaymentWithAllLinks paymentResponse = getPaymentService.getPayment(account, CHARGE_ID_NON_EXISTENT_IN_CONNECTOR);
        assertThat(paymentResponse.getState().getCanRetry(), is(true));
        assertThat(paymentResponse.getAuthorisationMode(), is(AuthorisationMode.AGREEMENT));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact getPaymentWithExemptionFromLedger(PactDslWithProvider builder) {
        String chargeId = "ch_123abc456xyz";
        return builder
                .given("a transaction with honoured corporate exemption exists",
                        Map.of("gateway_account_id", ACCOUNT_ID,
                                "charge_id", chargeId))
                .uponReceiving("get a charge request with honoured corporate exemption")
                .path("/v1/transaction/" + chargeId)
                .method("GET")
                .matchQuery("account_id", ACCOUNT_ID)
                .matchQuery("transaction_type", "PAYMENT")
                .matchQuery("status_version", "1")
                .willRespondWith()
                .status(200)
                .headers(Map.of("Content-Type", "application/json"))
                .body(new PactDslJsonBody()
                        .numberType("amount", 100)
                        .object("state", new PactDslJsonBody()
                                .booleanValue("finished", true)
                                .stringType("status", "success"))
                        .stringType("description", "Test description")
                        .stringType("reference", "aReference")
                        .stringType("language", "en")
                        .stringType("transaction_id", chargeId)
                        .stringType("return_url", "https://somewhere.gov.uk/rainbow/1")
                        .stringType("payment_provider", "sandbox")
                        .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                Date.from(Instant.parse("2018-10-16T10:46:02.121Z")))
                        .booleanType("delayed_capture", false)
                        .object("refund_summary", new PactDslJsonBody()
                                .stringValue("status", "available")
                                .nullValue("user_external_id")
                                .numberType("amount_available", 100)
                                .numberValue("amount_submitted", 0))
                        .object("settlement_summary", new PactDslJsonBody()
                                .nullValue("capture_submit_time")
                                .nullValue("captured_date"))
                        .object("exemption", new PactDslJsonBody()
                                .booleanValue("requested", true)
                                .stringValue("type", "corporate")
                                .object("outcome", new PactDslJsonBody()
                                        .stringValue("result", "honoured")))       
                        .asBody()
                ).toPact();
    }
    
    @Test
    @PactVerification(fragment = "getPaymentWithExemptionFromLedger")
    public void testGetPaymentWithExemptionFromLedger() {
        Account account = new Account(ACCOUNT_ID, TokenPaymentType.CARD, tokenLink);

        PaymentWithAllLinks paymentResponse = getPaymentService.getPayment(account, CHARGE_ID_NON_EXISTENT_IN_CONNECTOR);

        assertThat(paymentResponse.getExemption(), is(notNullValue()));
        assertThat(paymentResponse.getExemption().getRequested(), is(true));
        assertThat(paymentResponse.getExemption().getType(), is("corporate"));
        assertThat(paymentResponse.getExemption().getOutcome().getResult(), is("honoured"));
    }
}
