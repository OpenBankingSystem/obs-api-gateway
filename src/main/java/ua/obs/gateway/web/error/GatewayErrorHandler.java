package ua.obs.gateway.web.error;

import io.netty.handler.timeout.ReadTimeoutException;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.TimeoutException;
import org.springframework.boot.webflux.error.ErrorWebExceptionHandler;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import tools.jackson.databind.ObjectMapper;
import ua.obs.gateway.web.filter.EdgeRequestFilter;

/** Return stable edge errors without reflecting URLs, token query strings or backend details. */
@Component
@Order(-2)
public class GatewayErrorHandler implements ErrorWebExceptionHandler {
    private final ObjectMapper json;

    public GatewayErrorHandler(ObjectMapper json) {
        this.json = json;
    }

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable error) {
        if (exchange.getResponse().isCommitted()) {
            return Mono.error(error);
        }
        HttpStatus status = status(error);
        String code = switch (status) {
            case CONTENT_TOO_LARGE -> "REQUEST_TOO_LARGE";
            case GATEWAY_TIMEOUT -> "UPSTREAM_TIMEOUT";
            case SERVICE_UNAVAILABLE -> "UPSTREAM_UNAVAILABLE";
            case NOT_FOUND -> "NOT_FOUND";
            case METHOD_NOT_ALLOWED -> "METHOD_NOT_ALLOWED";
            case BAD_REQUEST -> "BAD_REQUEST";
            case TOO_MANY_REQUESTS -> "RATE_LIMITED";
            default -> "GATEWAY_ERROR";
        };
        String requestId = (String) exchange.getAttributes().computeIfAbsent(EdgeRequestFilter.REQUEST_ID,
                ignored -> UUID.randomUUID().toString());
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        response.getHeaders().set(HttpHeaders.CACHE_CONTROL, "no-store");
        response.getHeaders().set(EdgeRequestFilter.REQUEST_ID, requestId);
        byte[] bytes = json.writeValueAsBytes(new EdgeError(code, status.getReasonPhrase(), requestId));
        return response.writeWith(Mono.just(response.bufferFactory().wrap(bytes)));
    }

    private static HttpStatus status(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof DataBufferLimitException) return HttpStatus.CONTENT_TOO_LARGE;
            if (cause instanceof ReadTimeoutException || cause instanceof TimeoutException) return HttpStatus.GATEWAY_TIMEOUT;
            if (cause instanceof ResponseStatusException responseStatus) {
                HttpStatus status = HttpStatus.resolve(responseStatus.getStatusCode().value());
                return status == null ? HttpStatus.INTERNAL_SERVER_ERROR : status;
            }
            if (cause instanceof IOException) return HttpStatus.SERVICE_UNAVAILABLE;
        }
        return HttpStatus.INTERNAL_SERVER_ERROR;
    }

    private record EdgeError(String code, String message, String requestId) { }
}
