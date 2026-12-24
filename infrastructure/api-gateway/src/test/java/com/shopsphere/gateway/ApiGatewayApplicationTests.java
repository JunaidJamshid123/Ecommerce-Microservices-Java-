package com.shopsphere.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/** Checks that the application context starts. */
@SpringBootTest(properties = {
        "security.jwt.secret=dGVzdC1vbmx5LXNlY3JldC1rZXktZm9yLXNob3BzcGhlcmUtdW5pdC10ZXN0cy0xMjM0NTY3ODkw",
        "spring.cloud.config.enabled=false",
        "eureka.client.enabled=false"
})
class ApiGatewayApplicationTests {

    @Test
    void contextLoads() {
    }
}
