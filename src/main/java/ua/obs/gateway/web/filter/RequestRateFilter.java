package ua.obs.gateway.web.filter;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;
import ua.obs.gateway.web.limit.RequestGroup;
import ua.obs.gateway.web.limit.RequestLimiter;
import ua.obs.gateway.web.network.ClientAddressResolver;

/** After CORS, so that a browser can read the refusal; before routing and the body buffer, so a refused request costs little. */
@Order(Ordered.HIGHEST_PRECEDENCE + 25)
public class RequestRateFilter implements WebFilter {
    private final RequestLimiter limiter;

    public RequestRateFilter(RequestLimiter limiter) {
        this.limiter = limiter;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String client = ClientAddressResolver.rateSubject(exchange.getRequiredAttribute(EdgeRequestFilter.CLIENT_ADDRESS));
        RequestGroup group = RequestGroup.of(exchange.getRequest().getPath().pathWithinApplication());
        long retryAfter = limiter.retryAfterSeconds(group, client);
        if (retryAfter == 0) {
            return chain.filter(exchange);
        }
        exchange.getResponse().getHeaders().set(HttpHeaders.RETRY_AFTER, Long.toString(retryAfter));
        return Mono.error(new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS));
    }
}
