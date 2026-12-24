package com.shopsphere.inventory.client;

import com.shopsphere.inventory.config.InventoryProperties;
import com.shopsphere.inventory.exception.BadRequestException;
import com.shopsphere.inventory.exception.ServiceUnavailableException;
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

/**
 * Calls product-service through Eureka to check a product exists and read its SKU.
 * Relays the caller's token and maps failures to 400, 403 or 503.
 */
@Component
public class ProductClient {

    private final RestClient restClient;

    public ProductClient(@LoadBalanced RestClient.Builder builder, InventoryProperties properties) {
        this.restClient = builder.baseUrl(properties.productServiceUrl()).build();
    }

    public ProductInfo getProduct(String productId) {
        try {
            ProductInfo product = restClient.get()
                    .uri("/api/admin/products/{productId}", productId)
                    .headers(headers -> currentAuthorizationHeader()
                            .ifPresent(value -> headers.set(HttpHeaders.AUTHORIZATION, value)))
                    .retrieve()
                    .body(ProductInfo.class);
            if (product == null || product.id() == null) {
                throw new ServiceUnavailableException("Product service returned an empty response.", null);
            }
            return product;
        } catch (HttpClientErrorException.NotFound ex) {
            throw new BadRequestException("Product not found: " + productId);
        } catch (HttpClientErrorException.Unauthorized | HttpClientErrorException.Forbidden ex) {
            throw new AccessDeniedException("Product service refused the request.");
        } catch (RestClientException | IllegalStateException ex) {
            throw new ServiceUnavailableException("Product service is unavailable.", ex);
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
