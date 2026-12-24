package com.shopsphere.inventory;

import com.shopsphere.inventory.support.ApiTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Checks that the context starts and that only the qualified RestClient builder is load-balanced. */
class InventoryServiceApplicationTests extends ApiTestSupport {

    @Autowired
    private ApplicationContext context;

    @Test
    void contextLoads() {
    }

    @Test
    void onlyTheQualifiedBuilderIsLoadBalanced() {
        RestClient.Builder primary = context.getBean(RestClient.Builder.class);
        RestClient.Builder loadBalanced = context.getBean("loadBalancedRestClientBuilder", RestClient.Builder.class);

        assertFalse(hasLoadBalancerInterceptor(primary), "primary builder must not be load-balanced");
        assertTrue(hasLoadBalancerInterceptor(loadBalanced), "@LoadBalanced builder must be load-balanced");
    }

    private static boolean hasLoadBalancerInterceptor(RestClient.Builder builder) {
        List<ClientHttpRequestInterceptor> interceptors = new ArrayList<>();
        builder.requestInterceptors(interceptors::addAll);
        return interceptors.stream().anyMatch(i -> i.getClass().getName().contains("LoadBalancer"));
    }
}
