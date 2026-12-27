package ua.obs.gateway.web.filter;

import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/** The socket peer is the only trusted source of client address at this edge. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class EdgeRequestFilter implements WebFilter {
    public static final String PUBLIC_JWKS = EdgeRequestFilter.class.getName() + ".publicJwks";
    public static final String REQUEST_ID = "X-Request-Id";
    private static final Set<String> UNTRUSTED_HEADERS = Set.of("forwarded", "x-real-ip",
            "x-user-id", "x-profile-id", "x-entity-id", "x-client-id", "x-roles", "x-permissions",
            "x-authenticated-user", "x-forwarded-client-cert", "x-ssl-client-cert", "x-client-cert");

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        String suppliedId = request.getHeaders().getFirst(REQUEST_ID);
        String requestId = suppliedId != null && suppliedId.matches("[A-Za-z0-9._-]{1,64}")
                ? suppliedId : UUID.randomUUID().toString();
        exchange.getAttributes().put(REQUEST_ID, requestId);
        exchange.getResponse().beforeCommit(() -> {
            HttpHeaders headers = exchange.getResponse().getHeaders();
            headers.set(REQUEST_ID, requestId);
            headers.set("X-Content-Type-Options", "nosniff");
            headers.set("X-Frame-Options", "DENY");
            boolean cacheableKeys = Boolean.TRUE.equals(exchange.getAttribute(PUBLIC_JWKS))
                    && HttpStatus.OK.equals(exchange.getResponse().getStatusCode())
                    && headers.containsHeader(HttpHeaders.CACHE_CONTROL)
                    && !headers.containsHeader(HttpHeaders.SET_COOKIE);
            if (!cacheableKeys) {
                headers.set(HttpHeaders.CACHE_CONTROL, "no-store");
            }
            if (request.getSslInfo() != null) {
                headers.set("Strict-Transport-Security", "max-age=31536000");
            }
            return Mono.empty();
        });
        if (request.getMethod() == HttpMethod.TRACE || "CONNECT".equals(request.getMethod().name())) {
            return Mono.error(new ResponseStatusException(HttpStatus.METHOD_NOT_ALLOWED));
        }
        ServerHttpRequest sanitized = request.mutate().headers(headers -> {
            for (String name : new ArrayList<>(headers.headerNames())) {
                String lower = name.toLowerCase(Locale.ROOT);
                if (lower.startsWith("x-forwarded-") || UNTRUSTED_HEADERS.contains(lower)) {
                    headers.remove(name);
                }
            }
            headers.set(REQUEST_ID, requestId);
            InetSocketAddress remote = request.getRemoteAddress();
            if (remote != null && remote.getAddress() != null) {
                headers.set("X-Forwarded-For", remote.getAddress().getHostAddress());
            }
            headers.set("X-Forwarded-Proto", request.getSslInfo() == null ? "http" : "https");
        }).build();
        return chain.filter(exchange.mutate().request(sanitized).build());
    }
}
