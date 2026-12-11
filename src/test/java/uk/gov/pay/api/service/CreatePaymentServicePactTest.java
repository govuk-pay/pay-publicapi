package uk.gov.pay.api.service;

import au.com.dius.pact.consumer.dsl.PactDslJsonBody;
import au.com.dius.pact.consumer.dsl.PactDslWithProvider;
import au.com.dius.pact.consumer.junit.PactProviderRule;
import au.com.dius.pact.consumer.junit.PactVerification;
import au.com.dius.pact.core.model.RequestResponsePact;
import au.com.dius.pact.core.model.annotations.Pact;
import jakarta.ws.rs.client.Client;
import org.hamcrest.CoreMatchers;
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
import uk.gov.pay.api.exception.CreateChargeException;
import uk.gov.pay.api.model.Address;
import uk.gov.pay.api.model.CreateCardPaymentRequestBuilder;
import uk.gov.pay.api.model.CreatedPaymentWithAllLinks;
import uk.gov.pay.api.model.PaymentState;
import uk.gov.pay.api.model.TokenPaymentType;
import uk.gov.pay.api.model.links.Link;
import uk.gov.pay.api.model.links.PaymentWithAllLinks;
import uk.gov.pay.api.model.links.PostLink;
import uk.gov.service.payments.commons.model.AgreementPaymentType;
import uk.gov.service.payments.commons.model.AuthorisationMode;
import uk.gov.service.payments.commons.model.ErrorIdentifier;
import uk.gov.service.payments.commons.model.SupportedLanguage;
import uk.gov.service.payments.commons.model.charge.ExternalMetadata;

import java.time.Instant;
import java.util.Collections;
import java.util.Date;
import java.util.Map;
import java.util.Optional;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesRegex;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.core.Is.is;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.when;
import static uk.gov.service.payments.commons.model.ErrorIdentifier.CARD_NUMBER_IN_PAYMENT_LINK_REFERENCE_REJECTED;
import static uk.gov.service.payments.commons.model.Source.CARD_PAYMENT_LINK;

@RunWith(MockitoJUnitRunner.class)
public class CreatePaymentServicePactTest {

    private CreatePaymentService createPaymentService;

    @Rule
    public PactProviderRule connectorRule = new PactProviderRule("connector", this);

    @Mock
    private PublicApiConfig configuration;

    private Account account;
    
    private final String ACCOUNT_ID = "123456";

    @Before
    public void setup() {
        when(configuration.getConnectorUrl()).thenReturn(connectorRule.getUrl()); // We will actually send real requests here, which will be intercepted by pact
        when(configuration.getBaseUrl()).thenReturn("http://publicapi.test.localhost/");

        PublicApiUriGenerator publicApiUriGenerator = new PublicApiUriGenerator(configuration);
        ConnectorUriGenerator connectorUriGenerator = new ConnectorUriGenerator(configuration);
        Client client = RestClientFactory.buildClient(new RestClientConfig(false));
        createPaymentService = new CreatePaymentService(client, publicApiUriGenerator, connectorUriGenerator);
        account = new Account(ACCOUNT_ID, TokenPaymentType.CARD, "a-token-link");
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact createPaymentWithMinimumFields(PactDslWithProvider builder) {
        return builder
                .given("a gateway account with external id exists",
                        Map.of("gateway_account_id", ACCOUNT_ID))
                .uponReceiving("a create charge request with minimum fields")
                .method("POST")
                .path("/v1/api/accounts/" + ACCOUNT_ID + "/charges")
                .body(new PactDslJsonBody()
                        .numberValue("amount", 100)
                        .stringValue("reference", "a reference")
                        .stringValue("description", "a description")
                        .stringValue("return_url", "https://somewhere.gov.uk/rainbow/1"))
                .headers(Map.of("Content-Type", "application/json"))
                .willRespondWith()
                .status(201)
                .matchHeader("Content-Type", "application/json")
                .matchHeader("Location", "https?://[^/]+/v1/api/accounts/123456/charges/[a-z0-9]+")
                .body(new PactDslJsonBody()
                        .stringType("charge_id", "ch_ab2341da231434l")
                        .numberType("amount", 100)
                        .object("state", new PactDslJsonBody()
                                .stringValue("status", "created")
                                .booleanValue("finished", false))
                        .stringType("description", "a description")
                        .stringType("reference", "a reference")
                        .stringValue("language", "en")
                        .stringType("return_url", "https://somewhere.gov.uk/rainbow/1")
                        .stringValue("payment_provider", "sandbox")
                        .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                Date.from(Instant.parse("2020-02-13T16:26:04.204Z")))
                        .object("refund_summary", new PactDslJsonBody()
                                .stringType("status", "available")
                                .nullValue("user_external_id")
                                .numberValue("amount_submitted", 0)
                                .numberType("amount_available", 0))
                        .object("settlement_summary", new PactDslJsonBody()
                                .nullValue("capture_submit_time")
                                .nullValue("captured_date"))
                        .booleanValue("delayed_capture", false)
                        .booleanValue("moto", false)
                        .array("links")
                            .object()
                                .stringValue("rel", "self")
                                .stringValue("method", "GET")
                                .stringMatcher("href", "https?://.*/v1/api/accounts/" + ACCOUNT_ID + "/charges/[a-z0-9]+")
                            .closeObject()
                            .object()
                                .stringValue("rel", "refunds")
                                .stringValue("method", "GET")
                                .stringMatcher("href", "https?://.*/v1/api/accounts/" + ACCOUNT_ID + "/charges/[a-z0-9]+/refunds")
                            .closeObject()
                            .object()
                                .stringValue("rel", "next_url")
                                .stringValue("method", "GET")
                                .stringMatcher("href", "https?://.*/secure/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
                            .closeObject()
                            .object()
                                .stringValue("rel", "next_url_post")
                                .stringValue("method", "POST")
                                .stringValue("type", "application/x-www-form-urlencoded")
                                .stringMatcher("href", "https?://.*/secure")
                                .object("params", new PactDslJsonBody()
                                    .stringType("chargeTokenId", "ae749781-6562-4e0e-8f56-32d9639079dc"))
                            .closeObject()
                        .closeArray()
                        .asBody())
                .toPact();
    }

    @Test
    @PactVerification(fragment = "createPaymentWithMinimumFields")
    public void testCreatePaymentWithMinimumFields() {
        Account account = new Account(ACCOUNT_ID, TokenPaymentType.CARD, "a-token-link");
        String chargeId = "ch_ab2341da231434l";
        var requestPayload = CreateCardPaymentRequestBuilder.builder()
                .amount(100)
                .returnUrl("https://somewhere.gov.uk/rainbow/1")
                .reference("a reference")
                .description("a description")
                .build();

        CreatedPaymentWithAllLinks createdPaymentWithAllLinks = createPaymentService.create(account, requestPayload, null);
        PaymentWithAllLinks paymentResponse = createdPaymentWithAllLinks.getPayment();

        assertThat(paymentResponse.getPaymentId(), is(chargeId));
        assertThat(paymentResponse.getAmount(), is(100L));
        assertThat(paymentResponse.getReference(), is("a reference"));
        assertThat(paymentResponse.getDescription(), is("a description"));
        assertThat(paymentResponse.getEmail(), is(Optional.empty()));
        assertThat(paymentResponse.getState(), is(new PaymentState("created", false)));
        assertThat(paymentResponse.getReturnUrl().get(), is("https://somewhere.gov.uk/rainbow/1"));
        assertThat(paymentResponse.getPaymentProvider(), is("sandbox"));
        assertThat(paymentResponse.getCreatedDate(), matchesRegex("(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})\\.(\\d{3})Z"));
        assertThat(paymentResponse.getLanguage(), is(SupportedLanguage.ENGLISH));
        assertThat(paymentResponse.getDelayedCapture(), is(false));
        assertThat(paymentResponse.getMoto(), is(false));
        assertThat(paymentResponse.getLinks().getSelf().getHref(), containsString("v1/payments/"));
        assertThat(paymentResponse.getLinks().getSelf().getMethod(), is("GET"));
        assertThat(paymentResponse.getLinks().getRefunds().getHref(), containsString("v1/payments/" + chargeId + "/refunds"));
        assertThat(paymentResponse.getLinks().getRefunds().getMethod(), is("GET"));
        assertThat(paymentResponse.getLinks().getNextUrl().getHref().matches("https?://.*/secure/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"), is(true));
        assertThat(paymentResponse.getLinks().getNextUrl().getMethod(), is("GET"));
        assertThat(paymentResponse.getLinks().getNextUrlPost().getMethod(), is("POST"));
        assertThat(paymentResponse.getLinks().getNextUrlPost().getHref(), containsString("/secure"));
        assertThat(paymentResponse.getLinks().getNextUrlPost().getParams().size(), CoreMatchers.is(1));
        assertThat(paymentResponse.getLinks().getNextUrlPost().getParams().get("chargeTokenId").toString().matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"), is(true));
        assertThat(paymentResponse.getLinks().getCapture(), is(nullValue()));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact createPayment(PactDslWithProvider builder) {
        return builder
                .given("a gateway account with external id exists",
                        Map.of("gateway_account_id", ACCOUNT_ID))
                .given("a gateway account has moto payments enabled",
                        Map.of("gateway_account_id", ACCOUNT_ID))
                .uponReceiving("a create charge request")
                .method("POST")
                .path("/v1/api/accounts/" + ACCOUNT_ID + "/charges")
                .body(new PactDslJsonBody()
                        .numberValue("amount", 100)
                        .stringValue("reference", "a reference")
                        .stringValue("description", "a description")
                        .stringValue("return_url", "https://somewhere.gov.uk/rainbow/1")
                        .stringValue("email", "joe.bogs@example.org")
                        .stringValue("language", "cy")
                        .object("prefilled_cardholder_details", 
                                new PactDslJsonBody()
                                        .stringValue("cardholder_name", "J. Bogs")
                                        .object("billing_address", new PactDslJsonBody()
                                                        .stringValue("line1", "address line 1")
                                                        .stringValue("line2", "address line 2")
                                                        .stringValue("postcode", "AB1 CD2")
                                                        .stringValue("country", "GB")
                                                        .stringValue("city", "address city")))
                        .booleanValue("delayed_capture", true)
                        .booleanValue("moto", true)
                        .object("metadata", new PactDslJsonBody()
                                        .numberValue("ledger_code", 123)
                                        .stringValue("fund_code", "ISIN122038")
                                        .booleanValue("cancellable", false)))
                .headers(Map.of("Content-Type", "application/json"))
                .willRespondWith()
                .status(201)
                .matchHeader("Content-Type", "application/json")
                .matchHeader("Location", "https?://[^/]+/v1/api/accounts/123456/charges/[a-z0-9]+")
                .body(new PactDslJsonBody()
                        .stringType("charge_id", "ch_ab2341da231434l")
                        .numberType("amount", 100)
                        .object("state", new PactDslJsonBody()
                                .stringValue("status", "created")
                                .booleanValue("finished", false))
                        .stringType("description", "a description")
                        .stringType("reference", "a reference")
                        .stringValue("language", "cy")
                        .stringType("return_url", "https://somewhere.gov.uk/rainbow/1")
                        .stringValue("payment_provider", "sandbox")
                        .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                Date.from(Instant.parse("2020-02-13T16:26:04.204Z")))
                        .stringValue("email", "joe.bogs@example.org")
                        .object("card_details", new PactDslJsonBody()
                                        .stringValue("cardholder_name", "J. Bogs")
                                        .object("billing_address",
                                                new PactDslJsonBody()
                                                        .stringValue("line1", "address line 1")
                                                        .stringValue("line2", "address line 2")
                                                        .stringValue("postcode", "AB1 CD2")
                                                        .stringValue("country", "GB")
                                                        .stringValue("city", "address city")))
                        .object("refund_summary", new PactDslJsonBody()
                                .stringType("status", "available")
                                .nullValue("user_external_id")
                                .numberValue("amount_submitted", 0)
                                .numberType("amount_available", 0))
                        .object("settlement_summary", new PactDslJsonBody()
                                .nullValue("capture_submit_time")
                                .nullValue("captured_date"))
                        .booleanValue("delayed_capture", true)
                        .booleanValue("moto", true)
                        .object("metadata",
                                new PactDslJsonBody()
                                        .numberValue("ledger_code", 123)
                                        .stringValue("fund_code", "ISIN122038")
                                        .booleanValue("cancellable", false))
                        .array("links")
                            .object()
                                .stringValue("rel", "self")
                                .stringValue("method", "GET")
                                .stringMatcher("href", "https?://.*/v1/api/accounts/" + ACCOUNT_ID + "/charges/[a-z0-9]+")
                            .closeObject()
                            .object()
                                .stringValue("rel", "refunds")
                                .stringValue("method", "GET")
                                .stringMatcher("href", "https?://.*/v1/api/accounts/" + ACCOUNT_ID + "/charges/[a-z0-9]+/refunds")
                            .closeObject()
                            .object()
                                .stringValue("rel", "next_url")
                                .stringValue("method", "GET")
                                .stringMatcher("href", "https?://.*/secure/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
                            .closeObject()
                            .object()
                                .stringValue("rel", "next_url_post")
                                .stringValue("method", "POST")
                                .stringValue("type", "application/x-www-form-urlencoded")
                                .stringMatcher("href", "https?://.*/secure")
                                .object("params", new PactDslJsonBody()
                                        .stringType("chargeTokenId", "ae749781-6562-4e0e-8f56-32d9639079dc"))
                            .closeObject()
                        .closeArray()
                        .asBody())
                .toPact();
    }

    @Test
    @PactVerification(fragment = "createPayment")
    public void testCreatePayment() {
        Map<String, Object> metadata = Map.of(
                "ledger_code", 123,
                "fund_code", "ISIN122038",
                "cancellable", false);
        var requestPayload = CreateCardPaymentRequestBuilder.builder()
                .amount(100)
                .returnUrl("https://somewhere.gov.uk/rainbow/1")
                .reference("a reference")
                .description("a description")
                .metadata(new ExternalMetadata(metadata))
                .delayedCapture(Boolean.TRUE)
                .moto(Boolean.TRUE)
                .language(SupportedLanguage.WELSH)
                .email("joe.bogs@example.org")
                .cardholderName("J. Bogs")
                .addressLine1("address line 1")
                .addressLine2("address line 2")
                .city("address city")
                .postcode("AB1 CD2")
                .country("GB")
                .build();
        
        String chargeId = "ch_ab2341da231434l";

        CreatedPaymentWithAllLinks paymentWithAllLinks = createPaymentService.create(account, requestPayload, null);
        PaymentWithAllLinks paymentResponse = paymentWithAllLinks.getPayment();

        assertThat(paymentResponse.getPaymentId(), is("ch_ab2341da231434l"));
        assertThat(paymentResponse.getAmount(), is(100L));
        assertThat(paymentResponse.getReference(), is("a reference"));
        assertThat(paymentResponse.getDescription(), is("a description"));
        assertThat(paymentResponse.getState(), is(new PaymentState("created", false)));
        assertThat(paymentResponse.getReturnUrl().get(), is("https://somewhere.gov.uk/rainbow/1"));
        assertThat(paymentResponse.getPaymentProvider(), is("sandbox"));
        assertThat(paymentResponse.getCreatedDate(), matchesRegex("(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})\\.(\\d{3})Z"));
        assertThat(paymentResponse.getLinks().getSelf().getHref(), containsString("v1/payments/"));
        assertThat(paymentResponse.getLinks().getSelf().getMethod(), is("GET"));
        assertThat(paymentResponse.getLinks().getRefunds().getHref(), containsString("v1/payments/" + chargeId + "/refunds"));
        assertThat(paymentResponse.getLinks().getRefunds().getMethod(), is("GET"));
        assertThat(paymentResponse.getLinks().getNextUrl().getHref().matches("https?://.*/secure/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"), is(true));
        assertThat(paymentResponse.getLinks().getNextUrl().getMethod(), is("GET"));
        assertThat(paymentResponse.getLinks().getNextUrlPost().getMethod(), is("POST"));
        assertThat(paymentResponse.getLinks().getNextUrlPost().getHref(), containsString("/secure"));
        assertThat(paymentResponse.getLinks().getNextUrlPost().getParams().size(), CoreMatchers.is(1));
        assertThat(paymentResponse.getLinks().getNextUrlPost().getParams().get("chargeTokenId").toString().matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"), is(true));
        assertThat(paymentResponse.getLinks().getCapture(), is(nullValue()));
        assertThat(paymentResponse.getMetadata().getMetadata(), is(metadata));
        assertThat(paymentResponse.getDelayedCapture(), is(true));
        assertThat(paymentResponse.getLanguage(), is(SupportedLanguage.WELSH));
        assertThat(paymentResponse.getEmail().isPresent(), is(true));
        assertThat(paymentResponse.getEmail().get(), is("joe.bogs@example.org"));
        assertThat(paymentResponse.getCardDetails().isPresent(), is(true));
        assertThat(paymentResponse.getCardDetails().get().getCardHolderName(), is("J. Bogs"));
        assertThat(paymentResponse.getCardDetails().get().getBillingAddress().isPresent(), is(true));
        Address billingAddress = paymentResponse.getCardDetails().get().getBillingAddress().get();
        assertThat(billingAddress.getLine1(), is("address line 1"));
        assertThat(billingAddress.getLine2(), is("address line 2"));
        assertThat(billingAddress.getCity(), is("address city"));
        assertThat(billingAddress.getPostcode(), is("AB1 CD2"));
        assertThat(billingAddress.getCountry(), is("GB"));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact createPaymentForDisabledAccountReturn403(PactDslWithProvider builder) {
        return builder
                .given("a gateway account with external id exists",
                        Map.of("gateway_account_id", ACCOUNT_ID))
                .given("the gateway account is disabled",
                        Map.of("gateway_account_id", ACCOUNT_ID))
                .uponReceiving("a create charge request for disabled account")
                .method("POST")
                .path("/v1/api/accounts/" + ACCOUNT_ID + "/charges")
                .body(new PactDslJsonBody()
                        .numberValue("amount", 100)
                        .stringValue("reference", "a reference")
                        .stringValue("description", "a description")
                        .stringValue("return_url", "https://somewhere.gov.uk/rainbow/1"))
                .headers(Map.of("Content-Type", "application/json"))
                .willRespondWith()
                .status(403)
                .headers(Map.of("Content-Type", "application/json"))
                .body(new PactDslJsonBody()
                        .stringValue("error_identifier", "ACCOUNT_DISABLED"))
                .toPact();
    }

    @Test
    @PactVerification(fragment = "createPaymentForDisabledAccountReturn403")
    public void testCreatePaymentForDisabledAccountReturn403() {
        var requestPayload = CreateCardPaymentRequestBuilder.builder()
                .amount(100)
                .returnUrl("https://somewhere.gov.uk/rainbow/1")
                .reference("a reference")
                .description("a description")
                .build();

        try {
            createPaymentService.create(account, requestPayload, null);
            fail("Expected CreateChargeException to be thrown");
        } catch (CreateChargeException e) {
            assertThat(e.getErrorIdentifier(), is(ErrorIdentifier.ACCOUNT_DISABLED));
        }
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact createPaymentWithAuthorisationModeMotoApi(PactDslWithProvider builder) {
        return builder
                .given("a gateway account with external id exists",
                        Map.of("gateway_account_id", ACCOUNT_ID))
                .given("a gateway account has authorisation_api enabled",
                        Map.of("gateway_account_id", ACCOUNT_ID))
                .uponReceiving("a create charge request with authorisation_mode of moto_api")
                .method("POST")
                .path("/v1/api/accounts/" + ACCOUNT_ID + "/charges")
                .body(new PactDslJsonBody()
                        .numberValue("amount", 100)
                        .stringValue("reference", "a reference")
                        .stringValue("description", "a description")
                        .stringValue("authorisation_mode", "moto_api"))
                .headers(Map.of("Content-Type", "application/json"))
                .willRespondWith()
                .status(201)
                .matchHeader("Content-Type", "application/json")
                .matchHeader("Location", "https?://[^/]+/v1/api/accounts/123456/charges/[a-z0-9]+")
                .body(new PactDslJsonBody()
                        .stringType("charge_id", "ch_ab2341da231434l")
                        .numberType("amount", 100)
                        .object("state", new PactDslJsonBody()
                                .stringValue("status", "created")
                                .booleanValue("finished", false))
                        .stringType("description", "a description")
                        .stringType("reference", "a reference")
                        .stringValue("language", "en")
                        .stringValue("payment_provider", "sandbox")
                        .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                Date.from(Instant.parse("2020-02-13T16:26:04.204Z")))
                        .booleanValue("delayed_capture", false)
                        .booleanValue("moto", true)
                        .stringValue("authorisation_mode", "moto_api")
                        .array("links")
                            .object()
                                .stringValue("rel", "self")
                                .stringValue("method", "GET")
                                .stringType("href", "https://connector/v1/api/accounts/123456/charges/ch_123abc456def")
                            .closeObject()
                            .object()
                                .stringValue("rel", "refunds")
                                .stringValue("method", "GET")
                                .stringType("href", "https://connector/v1/api/accounts/123456/charges/ch_123abc456def")
                            .closeObject()
                            .object()
                                .stringValue("rel", "auth_url_post")
                                .stringValue("method", "POST")
                                .stringValue("type", "application/json")
                                .stringType("href", "https://connector/v1/api/charges/authorise")
                                .object("params", new PactDslJsonBody()
                                    .stringType("one_time_token","token_1234567asdf"))
                            .closeObject()
                        .closeArray()
                        .asBody())
                .toPact();
    }
    
    @Test
    @PactVerification(fragment = "createPaymentWithAuthorisationModeMotoApi")
    public void testCreatePaymentWithAuthorisationModeMotoApi() {
        Account account = new Account(ACCOUNT_ID, TokenPaymentType.CARD, "a-token-link");
        var requestPayload = CreateCardPaymentRequestBuilder.builder()
                .amount(100)
                .reference("a reference")
                .description("a description")
                .authorisationMode(AuthorisationMode.MOTO_API)
                .build();

        CreatedPaymentWithAllLinks paymentWithAllLinks = createPaymentService.create(account, requestPayload, null);
        PaymentWithAllLinks paymentResponse = paymentWithAllLinks.getPayment();
        assertThat(paymentResponse.getLinks().getAuthUrlPost(), is(new PostLink("http://publicapi.test.localhost/v1/auth", "POST", "application/json", Collections.singletonMap("one_time_token", "token_1234567asdf"))));
        assertThat(paymentResponse.getPaymentId(), is("ch_ab2341da231434l"));
        assertThat(paymentResponse.getAuthorisationMode(), is(AuthorisationMode.MOTO_API));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact createPaymentWithAuthorisationModeMotoApiWhenNotAllowedForAccountReturn422(PactDslWithProvider builder) {
        return builder
                .given("a gateway account with MOTO enabled and an external id 667 exists in the database",
                        Map.of("gateway_account_id", "667"))
                .uponReceiving("a create charge request for gateway account with moto_api auth mode disabled")
                .method("POST")
                .path("/v1/api/accounts/667/charges")
                .body(new PactDslJsonBody()
                        .numberValue("amount", 100)
                        .stringValue("reference", "a reference")
                        .stringValue("description", "a description")
                        .stringValue("authorisation_mode", "moto_api"))
                .headers(Map.of("Content-Type", "application/json"))
                .willRespondWith()
                .status(422)
                .headers(Map.of("Content-Type", "application/json"))
                .body(new PactDslJsonBody()
                        .stringValue("error_identifier", "AUTHORISATION_API_NOT_ALLOWED"))
                .toPact();
    }

    @Test
    @PactVerification(fragment = "createPaymentWithAuthorisationModeMotoApiWhenNotAllowedForAccountReturn422")
    public void testCreatePaymentWithAuthorisationModeMotoApiWhenNotAllowedForAccountReturn422() {
        Account account = new Account("667", TokenPaymentType.CARD, "a-token-link");
        var requestPayload = CreateCardPaymentRequestBuilder.builder()
                .amount(100)
                .reference("a reference")
                .description("a description")
                .authorisationMode(AuthorisationMode.MOTO_API)
                .build();
        try {
            createPaymentService.create(account, requestPayload, null);
            fail("Expected CreateChargeException to be thrown");
        } catch (CreateChargeException e) {
            assertThat(e.getErrorIdentifier(), is(ErrorIdentifier.AUTHORISATION_API_NOT_ALLOWED));
        }
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact createPaymentWithZeroAmountWhenNotAllowedForAccountReturn422(PactDslWithProvider builder) {
        return builder
                .given("a gateway account with external id exists",
                        Map.of("gateway_account_id", ACCOUNT_ID))
                .uponReceiving("a create charge request with zero amount when zero amount is not allowed")
                .method("POST")
                .path("/v1/api/accounts/" + ACCOUNT_ID + "/charges")
                .body(new PactDslJsonBody()
                        .numberValue("amount", 0)
                        .stringValue("reference", "a reference")
                        .stringValue("description", "a description")
                        .stringValue("return_url", "https://somewhere.gov.uk/rainbow/1"))
                .headers(Map.of("Content-Type", "application/json"))
                .willRespondWith()
                .status(422)
                .headers(Map.of("Content-Type", "application/json"))
                .body(new PactDslJsonBody()
                        .stringValue("error_identifier", "ZERO_AMOUNT_NOT_ALLOWED"))
                .toPact();
    }

    @Test
    @PactVerification(fragment = "createPaymentWithZeroAmountWhenNotAllowedForAccountReturn422")
    public void testCreatePaymentWithZeroAmountWhenNotAllowedForAccountReturn422() {
        var requestPayload = CreateCardPaymentRequestBuilder.builder()
                .amount(0)
                .returnUrl("https://somewhere.gov.uk/rainbow/1")
                .reference("a reference")
                .description("a description")
                .build();

        try {
            createPaymentService.create(account, requestPayload, null);
            fail("Expected CreateChargeException to be thrown");
        } catch (CreateChargeException e) {
            assertThat(e.getErrorIdentifier(), is(ErrorIdentifier.ZERO_AMOUNT_NOT_ALLOWED));
        }
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact createPaymentWithMotoWhenNotAllowedForAccountReturn422(PactDslWithProvider builder) {
        return builder
                .given("a gateway account with external id exists",
                        Map.of("gateway_account_id", ACCOUNT_ID))
                .uponReceiving("a create charge request when gateway account has moto disabled")
                .method("POST")
                .path("/v1/api/accounts/" + ACCOUNT_ID + "/charges")
                .body(new PactDslJsonBody()
                        .numberValue("amount", 100)
                        .stringValue("reference", "a reference")
                        .stringValue("description", "a description")
                        .stringValue("return_url", "https://somewhere.gov.uk/rainbow/1")
                        .booleanValue("moto", true))
                .headers(Map.of("Content-Type", "application/json"))
                .willRespondWith()
                .status(422)
                .headers(Map.of("Content-Type", "application/json"))
                .body(new PactDslJsonBody()
                        .stringValue("error_identifier", "MOTO_NOT_ALLOWED"))
                .toPact();
    }

    @Test
    @PactVerification(fragment = "createPaymentWithMotoWhenNotAllowedForAccountReturn422")
    public void testCreatePaymentWithMotoWhenNotAllowedForAccountReturn422() {
        var requestPayload = CreateCardPaymentRequestBuilder.builder()
                .amount(100)
                .returnUrl("https://somewhere.gov.uk/rainbow/1")
                .reference("a reference")
                .description("a description")
                .moto(true)
                .build();

        try {
            createPaymentService.create(account, requestPayload, null);
            fail("Expected CreateChargeException to be thrown");
        } catch (CreateChargeException e) {
            assertThat(e.getErrorIdentifier(), is(ErrorIdentifier.MOTO_NOT_ALLOWED));
        }
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact shouldThrowExceptionWithIdentifierAccountNotLinkedToPSPWhenGatewayAccountCredentialIsNotConfiguredInConnector(PactDslWithProvider builder) {
        return builder
                .given("a Worldpay gateway account with id 444 with gateway account credentials with id 555 and valid credentials")
                .uponReceiving("a create charge request with gateway account credentials in CREATED state is not allowed")
                .method("POST")
                .path("/v1/api/accounts/444/charges")
                .body(new PactDslJsonBody()
                        .numberValue("amount", 100)
                        .stringValue("reference", "a reference")
                        .stringValue("description", "a description")
                        .stringValue("return_url", "https://somewhere.gov.uk/rainbow/1"))
                .headers(Map.of("Content-Type", "application/json"))
                .willRespondWith()
                .status(400)
                .headers(Map.of("Content-Type", "application/json"))
                .body(new PactDslJsonBody()
                        .stringValue("error_identifier", "ACCOUNT_NOT_LINKED_WITH_PSP"))
                .toPact();
    }

    @Test
    @PactVerification(fragment = "shouldThrowExceptionWithIdentifierAccountNotLinkedToPSPWhenGatewayAccountCredentialIsNotConfiguredInConnector")
    public void testShouldThrowExceptionWithIdentifierAccountNotLinkedToPSPWhenGatewayAccountCredentialIsNotConfiguredInConnector() {
        Account account = new Account("444", TokenPaymentType.CARD, "a-token-link");
        var requestPayload = CreateCardPaymentRequestBuilder.builder()
                .amount(100)
                .returnUrl("https://somewhere.gov.uk/rainbow/1")
                .reference("a reference")
                .description("a description")
                .build();

        try {
            createPaymentService.create(account, requestPayload, null);
            fail("Expected CreateChargeException to be thrown");
        } catch (CreateChargeException e) {
            assertThat(e.getErrorIdentifier(), is(ErrorIdentifier.ACCOUNT_NOT_LINKED_WITH_PSP));
        }
    }
    
    @Pact(consumer = "publicapi")
    public RequestResponsePact shouldThrowExceptionWithIdentifierInvalidAttributeValueWhenReturnUrlInvalid(PactDslWithProvider builder) {
        return builder
                .given("a gateway account with external id exists",
                        Map.of("gateway_account_id", ACCOUNT_ID))
                .uponReceiving("a create web payment request with invalid return_url")
                .method("POST")
                .path("/v1/api/accounts/" + ACCOUNT_ID + "/charges")
                .body(new PactDslJsonBody()
                        .numberValue("amount", 100)
                        .stringValue("reference", "a reference")
                        .stringValue("description", "a description")
                        .stringValue("return_url", "invalid"))
                .headers(Map.of("Content-Type", "application/json"))
                .willRespondWith()
                .status(422)
                .headers(Map.of("Content-Type", "application/json"))
                .body(new PactDslJsonBody()
                        .stringValue("error_identifier", "INVALID_ATTRIBUTE_VALUE")
                        .array("message")
                            .stringValue("Invalid attribute value: return_url. Must be a valid URL format")
                        .closeArray()
                .asBody())
                .toPact();
    }
    
    @Test
    @PactVerification(fragment = "shouldThrowExceptionWithIdentifierInvalidAttributeValueWhenReturnUrlInvalid")
    public void testShouldThrowExceptionWithIdentifierInvalidAttributeValueWhenReturnUrlInvalid() {
        Account account = new Account(ACCOUNT_ID, TokenPaymentType.CARD, "a-token-link");
        var requestPayload = CreateCardPaymentRequestBuilder.builder()
                .amount(100)
                .returnUrl("invalid")
                .reference("a reference")
                .description("a description")
                .build();

        try {
            createPaymentService.create(account, requestPayload, null);
            fail("Expected CreateChargeException to be thrown");
        } catch (CreateChargeException e) {
            assertThat(e.getErrorIdentifier(), is(ErrorIdentifier.INVALID_ATTRIBUTE_VALUE));
            assertThat(e.getConnectorErrorMessage(), is("Invalid attribute value: return_url. Must be a valid URL format"));
        }
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact shouldThrowExceptionWithIdentifierMissingMandatoryAttributeWhenReturnUrlMissing(PactDslWithProvider builder) {
        return builder
                .given("a gateway account with external id exists",
                        Map.of("gateway_account_id", ACCOUNT_ID))
                .uponReceiving("a create web payment request with missing return_url")
                .method("POST")
                .path("/v1/api/accounts/" + ACCOUNT_ID + "/charges")
                .body(new PactDslJsonBody()
                        .numberValue("amount", 100)
                        .stringValue("reference", "a reference")
                        .stringValue("description", "a description"))
                .headers(Map.of("Content-Type", "application/json"))
                .willRespondWith()
                .status(422)
                .headers(Map.of("Content-Type", "application/json"))
                .body(new PactDslJsonBody()
                        .stringValue("error_identifier", "MISSING_MANDATORY_ATTRIBUTE")
                        .array("message")
                            .stringValue("Missing mandatory attribute: return_url")
                        .closeArray()
                .asBody())
                .toPact();
    }
    
    @Test
    @PactVerification(fragment = "shouldThrowExceptionWithIdentifierMissingMandatoryAttributeWhenReturnUrlMissing")
    public void testShouldThrowExceptionWithIdentifierMissingMandatoryAttributeWhenReturnUrlMissing() {
        Account account = new Account(ACCOUNT_ID, TokenPaymentType.CARD, "a-token-link");
        var requestPayload = CreateCardPaymentRequestBuilder.builder()
                .amount(100)
                .reference("a reference")
                .description("a description")
                .build();

        try {
            createPaymentService.create(account, requestPayload, null);
            fail("Expected CreateChargeException to be thrown");
        } catch (CreateChargeException e) {
            assertThat(e.getErrorIdentifier(), is(ErrorIdentifier.MISSING_MANDATORY_ATTRIBUTE));
            assertThat(e.getConnectorErrorMessage(), is("Missing mandatory attribute: return_url"));
        }
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact shouldThrowExceptionWhenCardNumberIsEnteredInAReferenceForPaymentLinkPayment(PactDslWithProvider builder) {
        return builder
                .given("a gateway account with external id exists",
                        Map.of("gateway_account_id", ACCOUNT_ID))
                .uponReceiving("a create payment link payment request with card number in reference")
                .method("POST")
                .path("/v1/api/accounts/" + ACCOUNT_ID + "/charges")
                .body(new PactDslJsonBody()
                        .numberValue("amount", 100)
                        .stringValue("reference", "4242 4242 4242 4242")
                        .stringValue("description", "a description")
                        .stringValue("return_url", "https://gov.uk")
                        .stringValue("source", "CARD_PAYMENT_LINK"))
                .headers(Map.of("Content-Type", "application/json"))
                .willRespondWith()
                .status(400)
                .headers(Map.of("Content-Type", "application/json"))
                .body(new PactDslJsonBody()
                        .stringValue("error_identifier", "CARD_NUMBER_IN_PAYMENT_LINK_REFERENCE_REJECTED")
                        .array("message")
                            .stringValue("Card number entered in a payment link reference")
                        .closeArray()
                .asBody())
                .toPact();
    }

    @Test
    @PactVerification(fragment = "shouldThrowExceptionWhenCardNumberIsEnteredInAReferenceForPaymentLinkPayment")
    public void shouldThrowExceptionWhenCardNumberIsEnteredInAReferenceForPaymentLinkPayment() {
        Account account = new Account(ACCOUNT_ID, TokenPaymentType.CARD, "a-token-link");
        var requestPayload = CreateCardPaymentRequestBuilder.builder()
                .amount(100)
                .reference("4242 4242 4242 4242")
                .description("a description")
                .returnUrl("https://gov.uk")
                .source(CARD_PAYMENT_LINK)
                .build();

        var exception = assertThrows(CreateChargeException.class, () -> {
            createPaymentService.create(account, requestPayload, null);
        });

        assertThat(exception.getErrorIdentifier(), is(CARD_NUMBER_IN_PAYMENT_LINK_REFERENCE_REJECTED));
        assertThat(exception.getConnectorErrorMessage(), is("Card number entered in a payment link reference"));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact createPaymentWithMatchingBodyAndSameIdempotencyKeyAsExistingPayment(PactDslWithProvider builder) {
        String chargeId = "chargeable";
        return builder
                .given("a gateway account and an active agreement exists",
                        Map.of("gateway_account_id", ACCOUNT_ID,
                                "agreement_external_id", "abcdefghijklmnopqrstuvwxyz"))
                .given("a charge created with an idempotency key for an agreement exists",
                        Map.of("created", "2023-04-20T13:30:00.000Z",
                                "gateway_account_id", ACCOUNT_ID,
                                "agreement_external_id", "abcdefghijklmnopqrstuvwxyz",
                                "charge_external_id", chargeId,
                                "idempotency_key", "Ida the idempotency key",
                                "amount", "2046",
                                "reference", "referential",
                                "description", "describable"))
                .uponReceiving("a create charge request with idempotency key and same request body")
                .method("POST")
                .path("/v1/api/accounts/" + ACCOUNT_ID + "/charges")
                .body(new PactDslJsonBody()
                        .numberValue("amount", 2046)
                        .stringValue("reference", "referential")
                        .stringValue("description", "describable")
                        .stringValue("agreement_id", "abcdefghijklmnopqrstuvwxyz")
                        .stringValue("authorisation_mode", "agreement"))
                .headers(Map.of("Content-Type", "application/json",
                                "Idempotency-Key", "Ida the idempotency key"))
                .willRespondWith()
                .status(200)
                .headers(Map.of("Content-Type", "application/json"))
                .body(new PactDslJsonBody()
                        .stringType("charge_id", chargeId)
                        .numberType("amount", 2046)
                        .object("state", new PactDslJsonBody()
                                .stringValue("status", "created")
                                .booleanValue("finished", false))
                        .stringType("description", "describable")
                        .stringType("reference", "referential")
                        .stringType("agreement_id", "abcdefghijklmnopqrstuvwxyz")
                        .stringType("authorisation_mode", "agreement")
                        .stringValue("agreement_payment_type", "recurring")
                        .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                Date.from(Instant.parse("2023-04-20T13:30:00.000Z")))
                        .array("links")
                            .object()
                                .stringValue("rel", "self")
                                .stringValue("method", "GET")
                                .stringMatcher("href", "https?://.*/v1/api/accounts/" + ACCOUNT_ID + "/charges/[a-z0-9]+")
                            .closeObject()
                            .object()
                                .stringValue("rel", "refunds")
                                .stringValue("method", "GET")
                                .stringMatcher("href", "https?://.*/v1/api/accounts/" + ACCOUNT_ID + "/charges/[a-z0-9]+/refunds")
                            .closeObject()
                        .closeArray()
                .asBody())
                .toPact();
    }
    
    @Test
    @PactVerification(fragment = "createPaymentWithMatchingBodyAndSameIdempotencyKeyAsExistingPayment")
    public void testCreatePaymentWithMatchingBodyAndSameIdempotencyKeyAsExistingPayment() {
        var idempotencyKey = "Ida the idempotency key";
        var requestPayload = CreateCardPaymentRequestBuilder.builder()
                .amount(2046)
                .reference("referential")
                .description("describable")
                .agreementId("abcdefghijklmnopqrstuvwxyz")
                .authorisationMode(AuthorisationMode.AGREEMENT)
                .build();

        CreatedPaymentWithAllLinks paymentResponse = createPaymentService.create(account, requestPayload, idempotencyKey);
        PaymentWithAllLinks paymentWithAllLinks = paymentResponse.getPayment();

        assertThat(paymentWithAllLinks.getPaymentId(), is("chargeable"));
        assertThat(paymentWithAllLinks.getAmount(), is(2046L));
        assertThat(paymentWithAllLinks.getReference(), is("referential"));
        assertThat(paymentWithAllLinks.getDescription(), is("describable"));
        assertThat(paymentWithAllLinks.getAgreementId(), is("abcdefghijklmnopqrstuvwxyz"));
        assertThat(paymentWithAllLinks.getAuthorisationMode(), is(AuthorisationMode.AGREEMENT));
        assertThat(paymentWithAllLinks.getAgreementPaymentType(), is(AgreementPaymentType.RECURRING));
        assertThat(paymentWithAllLinks.getState(), is(new PaymentState("created", false)));
        assertThat(paymentWithAllLinks.getCreatedDate(), matchesRegex("(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})\\.(\\d{3})Z"));
        assertThat(paymentWithAllLinks.getLinks().getSelf().getHref(), containsString("v1/payments/"));
        assertThat(paymentWithAllLinks.getLinks().getSelf().getMethod(), is("GET"));
        assertThat(paymentWithAllLinks.getLinks().getRefunds().getHref(), containsString("v1/payments/chargeable/refunds"));
        assertThat(paymentWithAllLinks.getLinks().getRefunds().getMethod(), is("GET"));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact createPaymentWithDifferentBodyAndSameIdempotencyKeyAsExistingPayment(PactDslWithProvider builder) {
        String chargeId = "chargeable";
        return builder
                .given("a gateway account and an active agreement exists",
                        Map.of("gateway_account_id", ACCOUNT_ID,
                                "agreement_external_id", "abcdefghijklmnopqrstuvwxyz"))
                .given("a charge created with an idempotency key for an agreement exists",
                        Map.of("created", "2023-04-20T13:30:00.000Z",
                                "gateway_account_id", ACCOUNT_ID,
                                "agreement_external_id", "abcdefghijklmnopqrstuvwxyz",
                                "charge_external_id", "chargeable",
                                "idempotency_key", "Ida the idempotency key",
                                "amount", "2046",
                                "reference", "referential",
                                "description", "describable"))
                .uponReceiving("a create charge request with idempotency key and different request body")
                .method("POST")
                .path("/v1/api/accounts/" + ACCOUNT_ID + "/charges")
                .body(new PactDslJsonBody()
                        .numberValue("amount", 2046)
                        .stringValue("reference", "different referential")
                        .stringValue("description", "describable")
                        .stringValue("agreement_id", "abcdefghijklmnopqrstuvwxyz")
                        .stringValue("authorisation_mode", "agreement"))
                .headers(Map.of("Content-Type", "application/json",
                        "Idempotency-Key", "Ida the idempotency key"))
                .willRespondWith()
                .status(409)
                .headers(Map.of("Content-Type", "application/json"))
                .body(new PactDslJsonBody()
                        .stringValue("error_identifier", "IDEMPOTENCY_KEY_USED")
                        .array("message")
                            .stringValue("The Idempotency-Key has already been used to create a payment")
                        .closeArray()
                .asBody())
                .toPact();
    }

    @Test
    @PactVerification(fragment = "createPaymentWithDifferentBodyAndSameIdempotencyKeyAsExistingPayment")
    public void testCreatePaymentWithDifferentBodyAndSameIdempotencyKeyAsExistingPayment() {
        var idempotencyKey = "Ida the idempotency key";
        var requestPayload = CreateCardPaymentRequestBuilder.builder()
                .amount(2046)
                .reference("different referential")
                .description("describable")
                .agreementId("abcdefghijklmnopqrstuvwxyz")
                .authorisationMode(AuthorisationMode.AGREEMENT)
                .build();

        CreateChargeException cr = assertThrows(CreateChargeException.class,
                () -> createPaymentService.create(account, requestPayload, idempotencyKey));

        assertThat(cr.getErrorStatus(), is(409));
        assertThat(cr.getErrorIdentifier(), is(ErrorIdentifier.IDEMPOTENCY_KEY_USED));
        assertThat(cr.getConnectorErrorMessage(), is("The Idempotency-Key has already been used to create a payment"));
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact takeARecurringPayment(PactDslWithProvider builder) {
        String chargeId = "valid-charge-id";
        return builder
                .given("a gateway account and an active agreement exists",
                        Map.of("gateway_account_id", ACCOUNT_ID,
                                "agreement_external_id", "abcdefghijklmnopqrstuvwxyz"))
                .uponReceiving("a take a recurring payment request")
                .method("POST")
                .path("/v1/api/accounts/" + ACCOUNT_ID + "/charges")
                .body(new PactDslJsonBody()
                        .numberValue("amount", 2046)
                        .stringValue("reference", "a-reference")
                        .stringValue("description", "a description")
                        .stringValue("agreement_id", "abcdefghijklmnopqrstuvwxyz")
                        .stringValue("authorisation_mode", "agreement")
                        .stringValue("agreement_payment_type", "instalment"))
                .headers(Map.of("Content-Type", "application/json"))
                .willRespondWith()
                .status(201)
                .headers(Map.of("Content-Type", "application/json"))
                .body(new PactDslJsonBody()
                        .stringType("charge_id", chargeId)
                        .numberType("amount", 2046)
                        .object("state", new PactDslJsonBody()
                                .stringValue("status", "created")
                                .booleanValue("finished", false))
                        .stringType("description", "a description")
                        .stringType("reference", "a-reference")
                        .stringType("agreement_id", "abcdefghijklmnopqrstuvwxyz")
                        .stringType("authorisation_mode", "agreement")
                        .stringValue("agreement_payment_type", "instalment")
                        .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                Date.from(Instant.parse("2023-04-20T13:30:00.000Z")))
                        .stringValue("payment_provider", "sandbox")
                        .array("links")
                            .object()
                                .stringValue("rel", "self")
                                .stringValue("method", "GET")
                                .stringMatcher("href", "https?://.*/v1/api/accounts/" + ACCOUNT_ID + "/charges/[a-z0-9]+")
                            .closeObject()
                            .object()
                                .stringValue("rel", "refunds")
                                .stringValue("method", "GET")
                                .stringMatcher("href", "https?://.*/v1/api/accounts/" + ACCOUNT_ID + "/charges/[a-z0-9]+/refunds")
                            .closeObject()
                        .closeArray()
                .asBody())
                .toPact();
    }

    @Test
    @PactVerification(fragment = "takeARecurringPayment")
    public void testTakeARecurringPayment() {
        var requestPayload = CreateCardPaymentRequestBuilder.builder()
                .amount(2046)
                .reference("a-reference")
                .description("a description")
                .agreementId("abcdefghijklmnopqrstuvwxyz")
                .authorisationMode(AuthorisationMode.AGREEMENT)
                .agreementPaymentType(AgreementPaymentType.INSTALMENT)
                .build();

        CreatedPaymentWithAllLinks paymentResponse = createPaymentService.create(account, requestPayload, null);
        PaymentWithAllLinks paymentWithAllLinks = paymentResponse.getPayment();

        assertThat(paymentWithAllLinks.getPaymentId(), is("valid-charge-id"));
        assertThat(paymentWithAllLinks.getAmount(), is(2046L));
        assertThat(paymentWithAllLinks.getReference(), is("a-reference"));
        assertThat(paymentWithAllLinks.getDescription(), is("a description"));
        assertThat(paymentWithAllLinks.getAgreementId(), is("abcdefghijklmnopqrstuvwxyz"));
        assertThat(paymentWithAllLinks.getAuthorisationMode(), is(AuthorisationMode.AGREEMENT));
        assertThat(paymentWithAllLinks.getState(), is(new PaymentState("created", false)));
        assertThat(paymentWithAllLinks.getPaymentProvider(), is("sandbox"));
        assertThat(paymentWithAllLinks.getAgreementPaymentType(), is(AgreementPaymentType.INSTALMENT));
        assertThat(paymentWithAllLinks.getCreatedDate(), is(notNullValue()));
        assertThat(paymentWithAllLinks.getLinks().getSelf(), is(new Link("http://publicapi.test.localhost/v1/payments/valid-charge-id", "GET")));
        assertThat(paymentWithAllLinks.getLinks().getRefunds().getHref(), containsString("v1/payments/valid-charge-id/refunds"));
    }
}
