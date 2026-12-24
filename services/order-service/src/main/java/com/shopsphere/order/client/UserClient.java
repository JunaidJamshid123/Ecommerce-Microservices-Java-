package com.shopsphere.order.client;

import com.shopsphere.order.config.OrderProperties;
import com.shopsphere.order.exception.BadRequestException;
import com.shopsphere.order.exception.ServiceUnavailableException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.http.HttpHeaders;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Optional;
import java.util.UUID;

/** Reads one of the caller's saved addresses from user-service, relaying the caller's own token. */
@Component
public class UserClient {

    private final RestClient restClient;

    public UserClient(@LoadBalanced RestClient.Builder builder, OrderProperties properties) {
        this.restClient = builder.baseUrl(properties.userServiceUrl()).build();
    }

    public AddressSnapshot getAddress(UUID addressId) {
        try {
            AddressSnapshot address = restClient.get()
                    .uri("/api/addresses/{addressId}", addressId)
                    .headers(headers -> currentAuthorizationHeader()
                            .ifPresent(value -> headers.set(HttpHeaders.AUTHORIZATION, value)))
                    .retrieve()
                    .body(AddressSnapshot.class);
            if (address == null || address.id() == null) {
                throw new ServiceUnavailableException("User service returned an empty response.", null);
            }
            return address;
        } catch (HttpClientErrorException.NotFound ex) {
            throw new BadRequestException("Address not found: " + addressId);
        } catch (HttpClientErrorException.Unauthorized | HttpClientErrorException.Forbidden ex) {
            throw new AccessDeniedException("User service refused the request.");
        } catch (RestClientException | IllegalStateException ex) {
            throw new ServiceUnavailableException("User service is unavailable.", ex);
        }
    }

    private static Optional<String> currentAuthorizationHeader() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            HttpServletRequest request = attributes.getRequest();
            return Optional.ofNullable(request.getHeader(HttpHeaders.AUTHORIZATION));
        }
        return Optional.empty();
    }
}
