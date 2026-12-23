package uk.gov.pay.api.it.telephone.pact;

import au.com.dius.pact.consumer.dsl.PactDslJsonBody;
import au.com.dius.pact.consumer.dsl.PactDslWithProvider;
import au.com.dius.pact.consumer.junit.PactProviderRule;
import au.com.dius.pact.consumer.junit.PactVerification;
import au.com.dius.pact.core.model.RequestResponsePact;
import au.com.dius.pact.core.model.annotations.Pact;
import jakarta.ws.rs.client.Client;
import org.apache.commons.lang3.tuple.Pair;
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
import uk.gov.pay.api.model.TokenPaymentType;
import uk.gov.pay.api.model.telephone.CreateTelephonePaymentRequest;
import uk.gov.pay.api.model.telephone.PaymentOutcome;
import uk.gov.pay.api.model.telephone.Supplemental;
import uk.gov.pay.api.model.telephone.TelephonePaymentResponse;
import uk.gov.pay.api.service.ConnectorUriGenerator;
import uk.gov.pay.api.service.telephone.CreateTelephonePaymentService;

import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.Optional;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.core.Is.is;
import static org.mockito.Mockito.when;

@RunWith(MockitoJUnitRunner.class)
public class CreateTelephonePaymentServiceTest {

    private CreateTelephonePaymentService createTelephonePaymentService;
    private static CreateTelephonePaymentRequest.Builder builder = new CreateTelephonePaymentRequest.Builder();
    private final String ACCOUNT_ID = "123456";

    @Rule
    public PactProviderRule connectorRule = new PactProviderRule("connector", this);

    @Mock
    private PublicApiConfig configuration;

    @Before
    public void setup() {
        when(configuration.getConnectorUrl()).thenReturn(connectorRule.getUrl()); // We will actually send real requests here, which will be intercepted by pact        

        ConnectorUriGenerator connectorUriGenerator = new ConnectorUriGenerator(configuration);
        Client client = RestClientFactory.buildClient(new RestClientConfig(false));

        createTelephonePaymentService = new CreateTelephonePaymentService(client, connectorUriGenerator);
    }
    
    @Pact(consumer = "publicapi")
    public RequestResponsePact createPaymentWithMetadata(PactDslWithProvider builder) {
        return builder
                .given("a gateway account with external id exists",
                        Map.of("gateway_account_id", ACCOUNT_ID))
                .given("a gateway account has telephone payment notifications enabled",
                        Map.of("gateway_account_id", ACCOUNT_ID))
                .uponReceiving("a create payment notification for telephone payments")
                .path("/v1/api/accounts/" + ACCOUNT_ID + "/telephone-charges")
                .method("POST")
                .headers(Map.of("Content-Type", "application/json"))
                .body(new PactDslJsonBody()
                        .numberValue("amount", 12000)
                        .stringValue("reference", "MRPC12345")
                        .stringValue("description", "New passport application")
                        .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss'Z'",
                                Date.from(Instant.parse("2018-02-21T16:04:25Z")))
                        .datetime("authorised_date", "yyyy-MM-dd'T'HH:mm:ss'Z'",
                                Date.from(Instant.parse("2018-02-21T16:05:33Z")))
                        .stringValue("processor_id", "183f2j8923j8")
                        .stringValue("provider_id", "17498-8412u9-1273891239")
                        .stringValue("auth_code", "auth12345")
                        .object("payment_outcome", new PactDslJsonBody()
                                .stringValue("status", "failed")
                                .stringValue("code", "P0010")
                                .object("supplemental", new PactDslJsonBody()
                                        .stringValue("error_code", "ECKOH01234")
                                        .stringValue("error_message", "textual message describing error code")
                                )
                        )
                        .stringValue("card_type", "master-card")
                        .stringValue("name_on_card", "J Doe")
                        .stringValue("email_address", "j.doe@example.com")
                        .stringValue("card_expiry", "02/19")
                        .stringValue("last_four_digits", "1234")
                        .stringValue("first_six_digits", "654321")
                        .stringValue("telephone_number", "+447700900796")
                )
                .willRespondWith()
                .headers(Map.of("Content-Type", "application/json"))
                .status(201)
                .body(new PactDslJsonBody()
                        .numberType("amount", 12000)
                        .object("state", new PactDslJsonBody()
                                .booleanType("finished", true)
                                .stringType("code", "P0010")
                                .stringType("message", "Payment method rejected")
                                .stringType("status", "failed")
                        )
                        .stringType("description", "New passport application")
                        .stringType("reference", "MRPC12345")
                        .stringType("charge_id", "t081qm4gudopckmq9r4ernnu1r")
                        .stringType("email", "j.doe@example.com")
                        .stringType("telephone_number", "+447700900796")
                        .stringType("processor_id", "183f2j8923j8")
                        .stringType("provider_id", "17498-8412u9-1273891239")
                        .datetime("created_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                Date.from(Instant.parse("2018-02-21T16:04:25.000Z")))
                        .datetime("authorised_date", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                                Date.from(Instant.parse("2018-02-21T16:05:33.000Z")))
                        .object("payment_outcome", new PactDslJsonBody()
                                .stringType("status", "failed")
                                .stringType("code", "P0010")
                                .object("supplemental", new PactDslJsonBody()
                                        .stringType("error_code", "ECKOH01234")
                                        .stringType("error_message", "textual message describing error code")
                                )
                        )
                        .stringType("auth_code", "auth12345")
                        .object("card_details", new PactDslJsonBody()
                                .stringType("last_digits_card_number", "1234")
                                .stringType("first_digits_card_number", "654321")
                                .stringType("cardholder_name", "J Doe")
                                .stringType("expiry_date", "02/19")
                                .stringType("card_brand", "master-card")
                        )
                        .booleanValue("delayed_capture", false)
                        .array("links")
                        .closeArray()
                        .asBody())
                .toPact();
    }
    
    @Test
    @PactVerification(fragment = "createPaymentWithMetadata")
    public void testCreatePaymentWithMetadata() {
        Account account = new Account("123456", TokenPaymentType.CARD, "a-token-link");
        var createTelephonePaymentNotification =builder
                .withAmount(12000)
                .withReference("MRPC12345")
                .withDescription("New passport application")
                .withCreatedDate("2018-02-21T16:04:25Z")
                .withAuthorisedDate("2018-02-21T16:05:33Z")
                .withProcessorId("183f2j8923j8")
                .withProviderId("17498-8412u9-1273891239")
                .withAuthCode("auth12345")
                .withPaymentOutcome(new PaymentOutcome("failed", "P0010", new Supplemental("ECKOH01234", "textual message describing error code")))
                .withCardType("master-card")
                .withNameOnCard("J Doe")
                .withEmailAddress("j.doe@example.com")
                .withCardExpiry("02/19")
                .withLastFourDigits("1234")
                .withFirstSixDigits("654321")
                .withTelephoneNumber("+447700900796")
                .build();
        Pair<TelephonePaymentResponse, Integer> responseAndStatusCode = createTelephonePaymentService.create(account, createTelephonePaymentNotification);
        TelephonePaymentResponse telephonePaymentResponse = responseAndStatusCode.getLeft();
        int statusCode = responseAndStatusCode.getRight();
        
        assertThat(statusCode, is(201));

        assertThat(telephonePaymentResponse.getAmount(), is(12000L));
        assertThat(telephonePaymentResponse.getReference(), is("MRPC12345"));
        assertThat(telephonePaymentResponse.getDescription(), is("New passport application"));
        assertThat(telephonePaymentResponse.getCreatedDate(), is(Optional.of("2018-02-21T16:04:25.000Z")));
        assertThat(telephonePaymentResponse.getAuthorisedDate(), is(Optional.of("2018-02-21T16:05:33.000Z")));
        assertThat(telephonePaymentResponse.getProcessorId(), is("183f2j8923j8"));
        assertThat(telephonePaymentResponse.getProviderId(), is("17498-8412u9-1273891239"));
        assertThat(telephonePaymentResponse.getAuthCode(), is(Optional.of("auth12345")));
        assertThat(telephonePaymentResponse.getPaymentOutcome().getStatus(), is("failed"));
        assertThat(telephonePaymentResponse.getPaymentOutcome().getCode().get(), is("P0010"));
        assertThat(telephonePaymentResponse.getPaymentOutcome().getSupplemental().get().getErrorCode().get(), is("ECKOH01234"));
        assertThat(telephonePaymentResponse.getPaymentOutcome().getSupplemental().get().getErrorMessage().get(), is("textual message describing error code"));
        assertThat(telephonePaymentResponse.getCardType(), is("master-card"));
        assertThat(telephonePaymentResponse.getNameOnCard(), is(Optional.of("J Doe")));
        assertThat(telephonePaymentResponse.getCardExpiry(), is("02/19"));
        assertThat(telephonePaymentResponse.getLastFourDigits(), is("1234"));
        assertThat(telephonePaymentResponse.getFirstSixDigits(), is("654321"));
        assertThat(telephonePaymentResponse.getEmailAddress(), is(Optional.of("j.doe@example.com")));
        assertThat(telephonePaymentResponse.getTelephoneNumber(), is(Optional.of("+447700900796")));
    }
}
