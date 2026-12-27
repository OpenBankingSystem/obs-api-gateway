package ua.obs.gateway.infrastructure.gateway;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.test.context.DynamicPropertyRegistry;
import reactor.core.publisher.Mono;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;
import reactor.netty.http.server.HttpServerRequest;
import reactor.netty.http.server.HttpServerResponse;
import reactor.netty.http.server.WebsocketServerSpec;

/** Real socket upstream, so tests exercise Gateway routing and HTTP filters together. */
final class MockUpstream implements AutoCloseable {
    private static final List<String> SERVICES = List.of("auth", "profile", "corporate", "onboarding", "account", "loan", "cards", "payroll", "payment", "statement", "currency-exchange", "deposit", "budget", "acquiring", "template",
            "esign", "signature-matrix", "ticket", "realtime", "backoffice-auth", "backoffice");
    private final List<Request> requests = new CopyOnWriteArrayList<>();
    private final DisposableServer server = HttpServer.create().host("127.0.0.1").port(0)
            .handle(this::handle).bindNow(Duration.ofSeconds(10));

    String uri() {
        return "http://127.0.0.1:" + server.port();
    }

    void configure(DynamicPropertyRegistry registry) {
        configure(registry, uri());
    }

    static void configure(DynamicPropertyRegistry registry, String uri) {
        SERVICES.forEach(service -> registry.add("gateway.upstreams." + service, () -> uri));
        registry.add("gateway.max-request-size", () -> "1KB");
        registry.add("gateway.cors.allowed-origins", () -> "https://ui.obs.test");
        registry.add("management.server.port", () -> 0);
        registry.add("spring.cloud.gateway.server.webflux.httpclient.response-timeout", () -> "200ms");
    }

    void reset() {
        requests.clear();
    }

    List<Request> requests() {
        return List.copyOf(requests);
    }

    Request lastRequest() {
        return requests.getLast();
    }

    private Mono<Void> handle(HttpServerRequest request, HttpServerResponse response) {
        if (request.uri().equals("/ws")) {
            requests.add(capture(request, new byte[0]));
            return response.sendWebsocket((inbound, outbound) ->
                            outbound.sendString(inbound.receive().asString()),
                    WebsocketServerSpec.builder().protocols("obs.realtime.v1").build());
        }
        return request.receive().aggregate().asByteArray().defaultIfEmpty(new byte[0]).flatMap(body -> {
            requests.add(capture(request, body));
            if (request.uri().equals("/.well-known/jwks.json") || request.uri().equals("/api/auth/jwks")) {
                return response.status(200).header("Content-Type", "application/json")
                        .header("Cache-Control", "public, max-age=60, must-revalidate")
                        .addHeader("Set-Cookie", "session=discard; Secure")
                        .sendString(Mono.just("{\"keys\":[{\"kid\":\"client-v2\"}]}")).then();
            }
            if (request.uri().contains("upstream-error")) {
                return response.status(422).header("Content-Type", "application/json")
                        .addHeader("Set-Cookie", "session=kept; Path=/api/auth; HttpOnly; Secure; SameSite=Strict")
                        .addHeader("Set-Cookie", "csrf=kept; Path=/; Secure")
                        .sendString(Mono.just("{\"code\":\"UPSTREAM_VALIDATION\",\"detail\":\"original\"}")).then();
            }
            if (request.uri().contains("slow-response")) {
                return Mono.delay(Duration.ofSeconds(2)).then(response.sendString(Mono.just("late")).then());
            }
            return response.status(200).header("Content-Type", "application/octet-stream")
                    .sendByteArray(Mono.just(body.length == 0 ? "upstream".getBytes(StandardCharsets.UTF_8) : body)).then();
        });
    }

    private static Request capture(HttpServerRequest request, byte[] body) {
        Map<String, List<String>> headers = new LinkedHashMap<>();
        request.requestHeaders().forEach(entry -> headers.computeIfAbsent(entry.getKey(), ignored -> new ArrayList<>())
                .add(entry.getValue()));
        headers.replaceAll((name, values) -> List.copyOf(values));
        return new Request(request.method().name(), request.uri(), Map.copyOf(headers), body.clone());
    }

    @Override
    public void close() {
        server.disposeNow(Duration.ofSeconds(5));
    }

    record Request(String method, String uri, Map<String, List<String>> headers, byte[] body) {
        List<String> values(String name) {
            return headers.entrySet().stream().filter(entry -> entry.getKey().equalsIgnoreCase(name))
                    .flatMap(entry -> entry.getValue().stream()).toList();
        }

        String header(String name) {
            return values(name).stream().findFirst().orElse(null);
        }
    }
}
