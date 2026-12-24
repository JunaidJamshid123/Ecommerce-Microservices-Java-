package com.shopsphere.gateway.security;

import com.shopsphere.gateway.observability.TraceIdResponseFilter;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.server.PathContainer;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

/**
 * Authenticates every routed request: strips client X-User-* headers, rejects . / .. path segments,
 * lets public paths through, requires a valid access token (ADMIN/MANAGER for /api/admin/**)
 * and forwards the caller's id, email and roles as X-User-* headers.
 */
@Component
public class JwtAuthenticationFilter implements GlobalFilter, Ordered {

    public static final String USER_ID_HEADER = "X-User-Id";
    public static final String USER_EMAIL_HEADER = "X-User-Email";
    public static final String USER_ROLES_HEADER = "X-User-Roles";

    private static final Logger log = LoggerFactory.getLogger(JwtAuthenticationFilter.class);

    private static final String BEARER_PREFIX = "Bearer ";
    private static final Set<String> PUBLIC_PATHS = Set.of(
            "/api/auth/register",
            "/api/auth/login",
            "/api/auth/refresh");
    private static final List<String> PUBLIC_READ_PREFIXES = List.of(
            "/api/products",
            "/api/categories",
            "/api/inventory",
            "/docs");
    private static final String ADMIN_PATH = "/api/admin";
    private static final Set<String> ADMIN_PATH_ROLES = Set.of("ROLE_ADMIN", "ROLE_MANAGER");

    private final JwtValidator jwtValidator;

    public JwtAuthenticationFilter(JwtValidator jwtValidator) {
        this.jwtValidator = jwtValidator;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest().mutate()
                .headers(headers -> {
                    headers.remove(USER_ID_HEADER);
                    headers.remove(USER_EMAIL_HEADER);
                    headers.remove(USER_ROLES_HEADER);
                })
                .build();
        if (hasDotSegments(request)) {
            return reject(exchange, HttpStatus.BAD_REQUEST, "Invalid request path.");
        }
        String path = normalize(request.getPath().pathWithinApplication().value());

        if (PUBLIC_PATHS.contains(path) || isPublicRead(request.getMethod(), path)) {
            return chain.filter(exchange.mutate().request(request).build());
        }

        String authorization = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (authorization == null || !authorization.startsWith(BEARER_PREFIX)) {
            return reject(exchange, HttpStatus.UNAUTHORIZED, "Authentication is required to access this resource.");
        }

        Claims claims;
        try {
            claims = jwtValidator.validateAccessToken(authorization.substring(BEARER_PREFIX.length()).trim());
        } catch (JwtException | IllegalArgumentException ex) {
            log.debug("Rejected token for {}: {}", path, ex.getMessage());
            return reject(exchange, HttpStatus.UNAUTHORIZED, "Invalid or expired access token.");
        }

        List<String> roles = jwtValidator.extractRoles(claims);
        if (isAdminPath(path) && roles.stream().noneMatch(ADMIN_PATH_ROLES::contains)) {
            return reject(exchange, HttpStatus.FORBIDDEN, "You do not have permission to access this resource.");
        }

        ServerHttpRequest authenticated = request.mutate()
                .header(USER_ID_HEADER, claims.getSubject())
                .header(USER_EMAIL_HEADER, jwtValidator.extractEmail(claims))
                .header(USER_ROLES_HEADER, String.join(",", roles))
                .build();
        return chain.filter(exchange.mutate().request(authenticated).build());
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 100;
    }

    private static String normalize(String path) {
        return path.length() > 1 && path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
    }

    private static boolean isPublicRead(HttpMethod method, String path) {
        if (!HttpMethod.GET.equals(method) && !HttpMethod.HEAD.equals(method)) {
            return false;
        }
        return PUBLIC_READ_PREFIXES.stream()
                .anyMatch(prefix -> path.equals(prefix) || path.startsWith(prefix + "/"));
    }

    private static boolean hasDotSegments(ServerHttpRequest request) {
        return request.getPath().pathWithinApplication().elements().stream()
                .filter(PathContainer.PathSegment.class::isInstance)
                .map(element -> ((PathContainer.PathSegment) element).valueToMatch())
                .anyMatch(segment -> segment.equals(".") || segment.equals(".."));
    }

    private static boolean isAdminPath(String path) {
        String lower = path.toLowerCase();
        return lower.equals(ADMIN_PATH) || lower.startsWith(ADMIN_PATH + "/");
    }

    private static Mono<Void> reject(ServerWebExchange exchange, HttpStatus status, String detail) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_PROBLEM_JSON);
        if (status == HttpStatus.UNAUTHORIZED) {
            response.getHeaders().set(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        }
        String body = "{\"type\":\"about:blank\",\"title\":\"" + status.getReasonPhrase()
                + "\",\"status\":" + status.value()
                + ",\"detail\":\"" + detail
                + "\",\"instance\":\"" + jsonEscape(exchange.getRequest().getPath().value()) + "\""
                + traceIdField(response) + "}";
        DataBuffer buffer = response.bufferFactory().wrap(body.getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buffer));
    }

    private static String traceIdField(ServerHttpResponse response) {
        String traceId = response.getHeaders().getFirst(TraceIdResponseFilter.TRACE_ID_HEADER);
        return traceId == null ? "" : ",\"traceId\":\"" + jsonEscape(traceId) + "\"";
    }

    private static String jsonEscape(String value) {
        StringBuilder sb = new StringBuilder(value.length());
        for (char c : value.toCharArray()) {
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.toString();
    }
}
