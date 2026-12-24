package com.shopsphere.gateway.ratelimit;

import com.shopsphere.gateway.security.JwtAuthenticationFilter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.cloud.gateway.support.ipresolver.RemoteAddressResolver;
import org.springframework.cloud.gateway.support.ipresolver.XForwardedRemoteAddressResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;

/**
 * Rate-limit keys: logged-in callers per user id (X-User-Id is set only by JwtAuthenticationFilter), others per IP.
 * X-Forwarded-For is trusted only when rate-limit.trusted-proxies > 0, so clients can't fake their IP.
 */
@Configuration
public class RateLimitConfig {

    private static final String USER_PREFIX = "user:";
    private static final String IP_PREFIX = "ip:";

    private final RemoteAddressResolver addressResolver;

    public RateLimitConfig(@Value("${rate-limit.trusted-proxies:0}") int trustedProxies) {
        this.addressResolver = trustedProxies > 0
                ? XForwardedRemoteAddressResolver.maxTrustedIndex(trustedProxies)
                : new RemoteAddressResolver() { };
    }

    @Bean
    @Primary
    public KeyResolver userOrIpKeyResolver() {
        return exchange -> {
            String userId = exchange.getRequest().getHeaders().getFirst(JwtAuthenticationFilter.USER_ID_HEADER);
            return Mono.just(userId == null || userId.isBlank() ? ipKey(exchange) : USER_PREFIX + userId);
        };
    }

    @Bean
    public KeyResolver ipKeyResolver() {
        return exchange -> Mono.just(ipKey(exchange));
    }

    private String ipKey(ServerWebExchange exchange) {
        InetSocketAddress address = addressResolver.resolve(exchange);
        if (address == null) {
            return IP_PREFIX + "unknown";
        }
        return IP_PREFIX + (address.getAddress() != null ? address.getAddress().getHostAddress() : address.getHostString());
    }
}
