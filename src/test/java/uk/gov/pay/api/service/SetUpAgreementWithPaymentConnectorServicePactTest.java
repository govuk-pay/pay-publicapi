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
import uk.gov.pay.api.model.CreateCardPaymentRequestBuilder;
import uk.gov.pay.api.model.CreatedPaymentWithAllLinks;
import uk.gov.pay.api.model.TokenPaymentType;
import uk.gov.pay.api.model.links.PaymentWithAllLinks;
import uk.gov.service.payments.commons.model.AgreementPaymentType;

import java.time.Instant;
import java.util.Date;
import java.util.Map;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.core.Is.is;
import static org.mockito.Mockito.when;

@RunWith(MockitoJUnitRunner.class)
public class SetUpAgreementWithPaymentConnectorServicePactTest {

    private final String ACCOUNT_ID = "123456";
    private final Account ACCOUNT = new Account(ACCOUNT_ID, TokenPaymentType.CARD, "a-token-link");
    
    @Rule
    public PactProviderRule connectorRule = new PactProviderRule("connector", this);

    private ConnectorService connectorService;

    private CreatePaymentService createPaymentService;
    
    @Mock
    private PublicApiConfig mockConfiguration;

    @Before
    public void setUp() {
        when(mockConfiguration.getConnectorUrl()).thenReturn(connectorRule.getUrl());
        when(mockConfiguration.getBaseUrl()).thenReturn("http://publicapi.test.localhost/");
        PublicApiUriGenerator publicApiUriGenerator = new PublicApiUriGenerator(mockConfiguration);
        ConnectorUriGenerator connectorUriGenerator = new ConnectorUriGenerator(mockConfiguration);
        Client client = RestClientFactory.buildClient(new RestClientConfig(false));
        connectorService = new ConnectorService(client, connectorUriGenerator);
        createPaymentService = new CreatePaymentService(client, publicApiUriGenerator, connectorUriGenerator);
    }

    @Pact(consumer = "publicapi")
    public RequestResponsePact setUpAnAgreementWithPayment(PactDslWithProvider builder) {
        return builder
                .given("a gateway account and a new agreement exists",
                        Map.of("gateway_account_id", ACCOUNT_ID,
                                "agreement_external_id", "i6sjhoa36s1lhtjl07vuuhbm72"))
                .uponReceiving("a create payment to setup agreement request")
                .method("POST")
                .path("/v1/api/accounts/" + ACCOUNT_ID + "/charges")
                .headers(Map.of("Content-Type", "application/json"))
                .body(new PactDslJsonBody()
                        .numberType("amount", 1968)
                        .stringType("reference", "a-valid-reference")
                        .stringType("description", "a-valid-description")
                        .stringType("return_url", "https://www.google.com")
                        .stringType("agreement_id", "i6sjhoa36s1lhtjl07vuuhbm72")
                        .booleanValue("save_payment_instrument_to_agreement", true)
                        .stringType("agreement_payment_type", "instalment"))
                .willRespondWith()
                .status(201)
                .matchHeader("Content-Type", "application/json")
                .matchHeader("Location", "https?://[^/]+/v1/api/accounts/" + ACCOUNT_ID + "/charges/[a-z0-9]+")
                .body(new PactDslJsonBody()
                        .numberType("amount", 1968)
                        .object("state", new PactDslJsonBody()
                                .booleanType("finished", false)
                                .stringType("status", "created"))
                        .stringType("description", "a-valid-description")
                        .stringType("reference", "a-valid-reference")
                        .stringType("language", "en")
                        .booleanValue("delayed_capture", false)
                        .booleanValue("moto", false)
                        .stringType("agreement_id", "i6sjhoa36s1lhtjl07vuuhbm72")
                        .stringType("agreement_payment_type", "instalment")
                        .stringType("authorisation_mode", "web")
                        .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                Date.from(Instant.parse("2023-06-28T13:15:47.097Z")))
                        .stringType("charge_id", "iinvkbkkrt8kcl0atps9q7p7cm")
                        .stringType("return_url", "http://service.local/success-page/")
                        .stringType("payment_provider", "sandbox")
                        .object("refund_summary", new PactDslJsonBody()
                                .stringValue("status", "pending")
                                .nullValue("user_external_id")
                                .numberType("amount_available", 1968)
                                .numberValue("amount_submitted", 0))
                        .object("settlement_summary", new PactDslJsonBody()
                                .nullValue("capture_submit_time")
                                .nullValue("captured_date"))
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
    @PactVerification(fragment = "setUpAnAgreementWithPayment")
    public void testSetUpAnAgreementWithPayment() {
        var buildRequestPayload = CreateCardPaymentRequestBuilder.builder()
                .amount(1968)
                .returnUrl("https://www.google.com")
                .reference("a-valid-reference")
                .description("a-valid-description");
        
        buildRequestPayload.agreementPaymentType(AgreementPaymentType.INSTALMENT);
        buildRequestPayload.setUpAgreement("i6sjhoa36s1lhtjl07vuuhbm72");
        
        var requestPayload = buildRequestPayload.build();
        
        CreatedPaymentWithAllLinks createdPaymentWithAllLinks = createPaymentService.create(ACCOUNT, requestPayload, null);
        PaymentWithAllLinks paymentResponse = createdPaymentWithAllLinks.getPayment();
        
        assertThat(paymentResponse.getPaymentId(), is("iinvkbkkrt8kcl0atps9q7p7cm"));
        assertThat(paymentResponse.getAmount(), is(1968L));
        assertThat(paymentResponse.getReference(), is("a-valid-reference"));
        assertThat(paymentResponse.getDescription(), is("a-valid-description"));
        assertThat(paymentResponse.getAgreementId(), is("i6sjhoa36s1lhtjl07vuuhbm72"));
        assertThat(paymentResponse.getLinks().getNextUrl().getHref().matches("https?://.*/secure/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"), is(true));
        assertThat(paymentResponse.getAgreementPaymentType(), is(AgreementPaymentType.INSTALMENT));
    }
}
