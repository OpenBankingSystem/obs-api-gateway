package ua.obs.gateway.web.filter;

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
import ua.obs.gateway.web.network.ClientAddressResolver;
import ua.obs.gateway.web.network.InvalidClientIpException;

/** The client address comes from the socket peer, or from a configured proxy in front of this edge. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class EdgeRequestFilter implements WebFilter {
    public static final String PUBLIC_JWKS = EdgeRequestFilter.class.getName() + ".publicJwks";
    public static final String REQUEST_ID = "X-Request-Id";
    public static final String CLIENT_ADDRESS = EdgeRequestFilter.class.getName() + ".clientAddress";
    private static final String FORWARDED_FOR = "X-Forwarded-For";
    private static final Set<String> UNTRUSTED_HEADERS = Set.of("forwarded", "x-real-ip",
            "x-user-id", "x-profile-id", "x-entity-id", "x-client-id", "x-roles", "x-permissions",
            "x-authenticated-user", "x-forwarded-client-cert", "x-ssl-client-cert", "x-client-cert");
    private final ClientAddressResolver addresses;

    public EdgeRequestFilter(ClientAddressResolver addresses) {
        this.addresses = addresses;
    }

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
        String clientAddress;
        try {
            clientAddress = addresses.resolve(request.getRemoteAddress(), request.getHeaders().getOrEmpty(FORWARDED_FOR));
        } catch (InvalidClientIpException invalid) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST));
        }
        exchange.getAttributes().put(CLIENT_ADDRESS, clientAddress);
        ServerHttpRequest sanitized = request.mutate().headers(headers -> {
            for (String name : new ArrayList<>(headers.headerNames())) {
                String lower = name.toLowerCase(Locale.ROOT);
                if (lower.startsWith("x-forwarded-") || UNTRUSTED_HEADERS.contains(lower)) {
                    headers.remove(name);
                }
            }
            headers.set(REQUEST_ID, requestId);
            headers.set(FORWARDED_FOR, clientAddress);
            headers.set("X-Forwarded-Proto", request.getSslInfo() == null ? "http" : "https");
        }).build();
        return chain.filter(exchange.mutate().request(sanitized).build());
    }
}
