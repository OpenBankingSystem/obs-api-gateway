package ua.obs.gateway.infrastructure.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.netty.DisposableServer;
import reactor.netty.http.server.HttpServer;
import ua.obs.gateway.GatewayApplication;

@ActiveProfiles("local")
@SpringBootTest(classes = GatewayApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "gateway.audience=client")
class UnavailableUpstreamIntegrationTest {
    private static final String UNAVAILABLE_URI = unavailableUri();
    @LocalServerPort private int port;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        MockUpstream.configure(registry, UNAVAILABLE_URI);
    }

    private static String unavailableUri() {
        DisposableServer server = HttpServer.create().host("127.0.0.1").port(0).bindNow();
        String uri = "http://127.0.0.1:" + server.port();
        server.disposeNow();
        return uri;
    }

    @Test
    void convertsConnectionRefusalToSafeUnavailableError() {
        WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port)
                .responseTimeout(Duration.ofSeconds(5)).build().get().uri("/api/v1/payments")
                .header("X-Request-Id", "unavailable-test").exchange().expectStatus().isEqualTo(503)
                .expectHeader().valueEquals("X-Request-Id", "unavailable-test")
                .expectBody().jsonPath("$.code").isEqualTo("UPSTREAM_UNAVAILABLE")
                .jsonPath("$.requestId").isEqualTo("unavailable-test")
                .jsonPath("$.message").value(message -> assertThat(message.toString())
                        .doesNotContain("127.0.0.1", "Exception", "Connection refused", "reactor.netty"));
    }
}
