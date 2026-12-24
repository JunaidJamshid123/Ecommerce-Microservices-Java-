package com.shopsphere.payment.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.shopsphere.payment.config.PaymentProperties;
import com.shopsphere.payment.exception.ConflictException;
import com.shopsphere.payment.exception.ResourceNotFoundException;
import com.shopsphere.payment.exception.ServiceUnavailableException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.UUID;

/** Reads orders and reports payments and refunds through order-service's /internal API, with a service token. */
@Slf4j
@Component
public class OrderClient {

    private static final String ORDERS = "/internal/orders/{orderId}";

    private final RestClient restClient;
    private final ServiceTokenProvider tokenProvider;

    public OrderClient(@LoadBalanced RestClient.Builder builder, PaymentProperties properties,
                       ServiceTokenProvider tokenProvider) {
        this.restClient = builder.baseUrl(properties.orderServiceUrl()).build();
        this.tokenProvider = tokenProvider;
    }

    public OrderSnapshot getOrder(UUID orderId) {
        try {
            OrderSnapshot order = restClient.get()
                    .uri(ORDERS, orderId)
                    .header(HttpHeaders.AUTHORIZATION, bearer())
                    .retrieve()
                    .body(OrderSnapshot.class);
            if (order == null || order.id() == null) {
                throw new ServiceUnavailableException("Order service returned an empty response.", null);
            }
            return order;
        } catch (HttpClientErrorException.NotFound ex) {
            throw ResourceNotFoundException.of("Order", orderId);
        } catch (RestClientException | IllegalStateException ex) {
            throw unavailable(ex);
        }
    }

    /** PENDING → CONFIRMED in order-service; 409 (ConflictException) if the order expired or was cancelled. */
    public void paymentSucceeded(UUID orderId, UUID paymentId) {
        post(ORDERS + "/payment-succeeded", orderId, new PaymentNotice(paymentId, null));
    }

    /** CONFIRMED → REFUNDED in order-service (stock goes back); 409 once the order has shipped. */
    public void refund(UUID orderId, UUID paymentId, String reason) {
        post(ORDERS + "/refund", orderId, new PaymentNotice(paymentId, reason));
    }

    private void post(String uri, UUID orderId, PaymentNotice body) {
        try {
            restClient.post()
                    .uri(uri, orderId)
                    .header(HttpHeaders.AUTHORIZATION, bearer())
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
        } catch (HttpClientErrorException.Conflict | HttpClientErrorException.NotFound ex) {
            throw new ConflictException(detailOf(ex, "Order service refused the request."));
        } catch (RestClientException | IllegalStateException ex) {
            throw unavailable(ex);
        }
    }

    private String bearer() {
        return "Bearer " + tokenProvider.token();
    }

    private static ServiceUnavailableException unavailable(Exception ex) {
        if (ex instanceof HttpClientErrorException.Unauthorized || ex instanceof HttpClientErrorException.Forbidden) {
            log.error("order-service rejected the service token: check SERVICE_JWT_SECRET on both services");
        }
        return new ServiceUnavailableException("Order service is unavailable.", ex);
    }

    private static String detailOf(HttpClientErrorException ex, String fallback) {
        try {
            Problem problem = ex.getResponseBodyAs(Problem.class);
            return problem == null || problem.detail() == null || problem.detail().isBlank() ? fallback : problem.detail();
        } catch (RuntimeException parseFailure) {
            return fallback;
        }
    }

    record PaymentNotice(UUID paymentId, String reason) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Problem(String detail) {
    }
}
