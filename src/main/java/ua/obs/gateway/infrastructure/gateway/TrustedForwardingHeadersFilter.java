package ua.obs.gateway.infrastructure.gateway;

import java.net.InetSocketAddress;
import org.springframework.cloud.gateway.filter.headers.HttpHeadersFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import ua.obs.gateway.web.filter.EdgeRequestFilter;

/** Add edge-owned headers after Gateway removes incoming forwarding and hop-by-hop headers. */
@Component
public class TrustedForwardingHeadersFilter implements HttpHeadersFilter, Ordered {
    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }

    @Override
    public HttpHeaders filter(HttpHeaders input, ServerWebExchange exchange) {
        HttpHeaders headers = new HttpHeaders();
        headers.addAll(input);
        ServerHttpRequest request = exchange.getRequest();
        InetSocketAddress remote = request.getRemoteAddress();
        if (remote != null && remote.getAddress() != null) {
            headers.set("X-Forwarded-For", remote.getAddress().getHostAddress());
        }
        headers.set("X-Forwarded-Proto", request.getSslInfo() == null ? "http" : "https");
        headers.set(EdgeRequestFilter.REQUEST_ID, exchange.getRequiredAttribute(EdgeRequestFilter.REQUEST_ID));
        return headers;
    }
}
