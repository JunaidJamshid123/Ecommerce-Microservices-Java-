package com.shopsphere.order.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.shopsphere.order.config.OrderProperties;
import com.shopsphere.order.dto.response.StockShortage;
import com.shopsphere.order.exception.BadRequestException;
import com.shopsphere.order.exception.ConflictException;
import com.shopsphere.order.exception.InsufficientStockException;
import com.shopsphere.order.exception.ServiceUnavailableException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.List;
import java.util.UUID;

/** Reserves, confirms, releases and returns stock through inventory-service's /internal API, authenticated with a service token. */
@Slf4j
@Component
public class InventoryClient {

    private static final String RESERVATIONS = "/internal/inventory/reservations";

    private final RestClient restClient;
    private final ServiceTokenProvider tokenProvider;

    public InventoryClient(@LoadBalanced RestClient.Builder builder, OrderProperties properties,
                           ServiceTokenProvider tokenProvider) {
        this.restClient = builder.baseUrl(properties.inventoryServiceUrl()).build();
        this.tokenProvider = tokenProvider;
    }

    /** All-or-nothing reservation; throws InsufficientStockException (409 with shortages) when stock is short. */
    public void reserve(UUID orderId, List<ReservationLine> items) {
        try {
            restClient.post()
                    .uri(RESERVATIONS)
                    .header(HttpHeaders.AUTHORIZATION, bearer())
                    .body(new ReserveRequest(orderId.toString(), items))
                    .retrieve()
                    .toBodilessEntity();
        } catch (HttpClientErrorException.Conflict ex) {
            Problem problem = problemOf(ex);
            if (problem.unavailable() != null && !problem.unavailable().isEmpty()) {
                throw new InsufficientStockException(problem.unavailable());
            }
            throw new ConflictException(problem.detailOr("Stock could not be reserved."));
        } catch (HttpClientErrorException.BadRequest | HttpClientErrorException.NotFound ex) {
            throw new BadRequestException(problemOf(ex).detailOr("Stock could not be reserved."));
        } catch (RestClientException | IllegalStateException ex) {
            throw unavailable(ex);
        }
    }

    /** Payment done: reserved units leave stock. Idempotent on inventory's side. */
    public void confirm(UUID orderId) {
        call(orderId, "confirm", false);
    }

    /** Order cancelled or expired: reserved units become available again. A missing reservation counts as released. */
    public void release(UUID orderId) {
        call(orderId, "release", true);
    }

    /** Order refunded: the sold units go back on hand. */
    public void returnStock(UUID orderId) {
        call(orderId, "return", false);
    }

    /** Best-effort release used as compensation after a failed checkout; never throws. */
    public void releaseQuietly(UUID orderId) {
        try {
            release(orderId);
        } catch (RuntimeException ex) {
            log.warn("Could not release reservation for order {} (inventory expiry will free it): {}",
                    orderId, ex.getMessage());
        }
    }

    private void call(UUID orderId, String action, boolean missingIsOk) {
        try {
            restClient.post()
                    .uri(RESERVATIONS + "/{orderId}/" + action, orderId)
                    .header(HttpHeaders.AUTHORIZATION, bearer())
                    .retrieve()
                    .toBodilessEntity();
        } catch (HttpClientErrorException.NotFound ex) {
            if (!missingIsOk) {
                throw new ConflictException("No stock reservation exists for order " + orderId + ".");
            }
        } catch (HttpClientErrorException.Conflict ex) {
            throw new ConflictException(problemOf(ex).detailOr("Inventory refused to " + action + " the reservation."));
        } catch (RestClientException | IllegalStateException ex) {
            throw unavailable(ex);
        }
    }

    private String bearer() {
        return "Bearer " + tokenProvider.token();
    }

    private static ServiceUnavailableException unavailable(Exception ex) {
        if (ex instanceof HttpClientErrorException.Unauthorized || ex instanceof HttpClientErrorException.Forbidden) {
            log.error("inventory-service rejected the service token: check SERVICE_JWT_SECRET on both services");
        }
        return new ServiceUnavailableException("Inventory service is unavailable.", ex);
    }

    private static Problem problemOf(HttpClientErrorException ex) {
        try {
            Problem problem = ex.getResponseBodyAs(Problem.class);
            return problem == null ? Problem.EMPTY : problem;
        } catch (RuntimeException parseFailure) {
            return Problem.EMPTY;
        }
    }

    record ReserveRequest(String orderId, List<ReservationLine> items) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Problem(String detail, List<StockShortage> unavailable) {

        static final Problem EMPTY = new Problem(null, null);

        String detailOr(String fallback) {
            return detail == null || detail.isBlank() ? fallback : detail;
        }
    }
}
