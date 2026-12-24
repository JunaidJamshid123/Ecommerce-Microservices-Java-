package com.shopsphere.order.client;

import com.shopsphere.order.config.OrderProperties;
import com.shopsphere.order.exception.BadRequestException;
import com.shopsphere.order.exception.ServiceUnavailableException;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Reads current product data (price, currency, status) from product-service's public catalog through Eureka. */
@Component
public class ProductClient {

    private static final String ACTIVE = "ACTIVE";

    private final RestClient restClient;

    public ProductClient(@LoadBalanced RestClient.Builder builder, OrderProperties properties) {
        this.restClient = builder.baseUrl(properties.productServiceUrl()).build();
    }

    /** Returns the product if it is on sale; otherwise 400 for the caller, 503 if product-service is down. */
    public ProductSnapshot getActiveProduct(String productId) {
        ProductSnapshot product;
        try {
            product = restClient.get()
                    .uri("/api/products/{productId}", productId)
                    .retrieve()
                    .body(ProductSnapshot.class);
        } catch (HttpClientErrorException.NotFound ex) {
            throw notAvailable(productId);
        } catch (RestClientException | IllegalStateException ex) {
            throw new ServiceUnavailableException("Product service is unavailable.", ex);
        }
        if (product == null || product.id() == null || product.price() == null || product.currency() == null) {
            throw new ServiceUnavailableException("Product service returned an incomplete product.", null);
        }
        if (!ACTIVE.equals(product.status())) {
            throw notAvailable(productId);
        }
        return product;
    }

    private static BadRequestException notAvailable(String productId) {
        return new BadRequestException("Product " + productId + " is not available.");
    }
}
