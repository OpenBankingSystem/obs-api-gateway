package ua.obs.gateway.web.filter;

import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequestDecorator;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import ua.obs.gateway.domain.service.GatewayRoutingPolicy;

/** Buffer only matched routes. An unpublished enrollment request never enters the body buffer. */
@Order(Ordered.HIGHEST_PRECEDENCE + 30)
public class RequestBodyLimitFilter implements GlobalFilter {
    private final int maxBytes;

    public RequestBodyLimitFilter(int maxBytes) {
        if (maxBytes <= 0) {
            throw new IllegalArgumentException("Request body limit must be positive");
        }
        this.maxBytes = maxBytes;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        Route route = exchange.getRequiredAttribute(ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR);
        int limit = route.getId().equals(GatewayRoutingPolicy.STORED_CARD_METADATA.id()) ? 0 : maxBytes;
        if (exchange.getRequest().getHeaders().getContentLength() > limit) {
            return Mono.error(new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE));
        }
        return DataBufferUtils.join(exchange.getRequest().getBody(), limit)
                .map(buffer -> {
                    try {
                        byte[] bytes = new byte[buffer.readableByteCount()];
                        buffer.read(bytes);
                        return bytes;
                    } finally {
                        DataBufferUtils.release(buffer);
                    }
                }).defaultIfEmpty(new byte[0]).flatMap(bytes -> {
                    ServerHttpRequestDecorator request = new ServerHttpRequestDecorator(exchange.getRequest()) {
                        @Override
                        public HttpHeaders getHeaders() {
                            HttpHeaders headers = new HttpHeaders();
                            headers.addAll(super.getHeaders());
                            headers.remove(HttpHeaders.TRANSFER_ENCODING);
                            headers.setContentLength(bytes.length);
                            return HttpHeaders.readOnlyHttpHeaders(headers);
                        }

                        @Override
                        public Flux<DataBuffer> getBody() {
                            return bytes.length == 0 ? Flux.empty() : Flux.defer(() ->
                                    Flux.just(exchange.getResponse().bufferFactory().wrap(bytes)));
                        }
                    };
                    return chain.filter(exchange.mutate().request(request).build());
                });
    }
}
