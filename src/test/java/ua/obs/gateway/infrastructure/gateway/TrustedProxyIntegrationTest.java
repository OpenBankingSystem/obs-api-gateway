package ua.obs.gateway.infrastructure.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import ua.obs.gateway.GatewayApplication;

/** The test client plays the reverse proxy in front of the gateway. */
@ActiveProfiles("local")
@SpringBootTest(classes = GatewayApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"gateway.audience=client", "gateway.trusted-proxy-cidrs=127.0.0.1/32"})
class TrustedProxyIntegrationTest {
    private static final MockUpstream UPSTREAM = new MockUpstream();
    @LocalServerPort private int port;
    private WebTestClient client;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        UPSTREAM.configure(registry);
    }

    @BeforeEach
    void prepare() {
        UPSTREAM.reset();
        client = WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port)
                .responseTimeout(Duration.ofSeconds(5)).build();
    }

    @AfterAll
    static void stopUpstream() {
        UPSTREAM.close();
    }

    @Test
    void forwardsOnlyTheAddressTheProxyObserved() {
        client.get().uri("/api/auth/csrf").header("X-Forwarded-For", "192.0.2.1, 198.51.100.8")
                .header("X-Real-IP", "192.0.2.1").exchange().expectStatus().isOk().expectBody(Void.class);
        assertThat(UPSTREAM.lastRequest().values("X-Forwarded-For")).containsExactly("198.51.100.8");
        assertThat(UPSTREAM.lastRequest().values("X-Real-IP")).isEmpty();
    }

    @Test
    void refusesAProxyRequestWithoutAUsableAddress() {
        client.get().uri("/api/auth/csrf").exchange().expectStatus().isBadRequest();
        client.get().uri("/api/auth/csrf").header("X-Forwarded-For", "unknown").exchange().expectStatus().isBadRequest();
        assertThat(UPSTREAM.requests()).isEmpty();
    }
}
