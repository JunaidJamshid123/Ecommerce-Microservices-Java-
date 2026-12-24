package com.shopsphere.payment.client;

import com.shopsphere.payment.config.JwtProperties;
import com.shopsphere.payment.config.PaymentProperties;
import com.shopsphere.payment.exception.ConflictException;
import com.shopsphere.payment.exception.ResourceNotFoundException;
import com.shopsphere.payment.exception.ServiceUnavailableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** OrderClient against a mocked order-service: service token, body and error mapping. */
class OrderClientTests {

    private static final String BASE = "http://order-service/internal/orders/";

    private final UUID orderId = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private final UUID paymentId = UUID.fromString("99999999-8888-7777-6666-555555555555");
    private ServiceTokenProvider tokenProvider;
    private MockRestServiceServer server;
    private OrderClient client;

    @BeforeEach
    void setUp() {
        tokenProvider = new ServiceTokenProvider(new JwtProperties(null,
                "c2VydmljZS10ZXN0LW9ubHktc2VjcmV0LWZvci1zaG9wc3BoZXJlLXRlc3RzLTEyMzQ1Njc4OTA=", "shopsphere",
                Duration.ofMinutes(5)), "payment-service");
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new OrderClient(builder, new PaymentProperties("http://order-service", Duration.ofMinutes(10)), tokenProvider);
    }

    @Test
    void readsOrderWithServiceToken() {
        server.expect(requestTo(BASE + orderId))
                .andExpect(header("Authorization", "Bearer " + tokenProvider.token()))
                .andRespond(withSuccess("{\"id\":\"" + orderId + "\",\"orderNumber\":\"SS-1\",\"userId\":\"u1\","
                        + "\"status\":\"PENDING\",\"currency\":\"USD\",\"totalAmount\":49.99,\"items\":[]}", MediaType.APPLICATION_JSON));

        OrderSnapshot order = client.getOrder(orderId);
        assertEquals("u1", order.userId());
        assertEquals("49.99", order.totalAmount().toPlainString());
    }

    @Test
    void missingOrderIsNotFoundAndServerErrorIsUnavailable() {
        server.expect(requestTo(BASE + orderId)).andRespond(withStatus(HttpStatus.NOT_FOUND));
        server.expect(requestTo(BASE + orderId)).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        assertThrows(ResourceNotFoundException.class, () -> client.getOrder(orderId));
        assertThrows(ServiceUnavailableException.class, () -> client.getOrder(orderId));
    }

    @Test
    void paymentNoticeConflictCarriesOrderServiceMessage() {
        server.expect(requestTo(BASE + orderId + "/payment-succeeded"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().json("{\"paymentId\":\"" + paymentId + "\"}"))
                .andRespond(withStatus(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                        .body("{\"detail\":\"This order has expired and can no longer be paid.\"}"));
        server.expect(requestTo(BASE + orderId + "/refund"))
                .andExpect(content().json("{\"paymentId\":\"" + paymentId + "\",\"reason\":\"Damaged\"}"))
                .andRespond(withSuccess());

        ConflictException ex = assertThrows(ConflictException.class, () -> client.paymentSucceeded(orderId, paymentId));
        assertEquals("This order has expired and can no longer be paid.", ex.getMessage());
        client.refund(orderId, paymentId, "Damaged");
        server.verify();
    }
}
