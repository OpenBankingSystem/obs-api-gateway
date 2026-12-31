package ua.obs.gateway.infrastructure.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import ua.obs.gateway.GatewayApplication;

/** The test client plays the proxy and names the customers. */
@ActiveProfiles("local")
@SpringBootTest(classes = GatewayApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"gateway.audience=client", "gateway.trusted-proxy-cidrs=127.0.0.1/32", "gateway.rate-limits.sign-in=3", "gateway.rate-limits.general=5"})
class RequestRateIntegrationTest {
    private static final MockUpstream UPSTREAM = new MockUpstream();
    private static final String OPENING = "/api/public/v1/account-opening/sessions";
    @LocalServerPort private int port;
    private WebTestClient client;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        UPSTREAM.configure(registry);
    }

    @BeforeEach
    void prepare() {
        UPSTREAM.reset();
        client = WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port).responseTimeout(Duration.ofSeconds(5)).build();
    }

    @AfterAll
    static void stopUpstream() {
        UPSTREAM.close();
    }

    @Test
    void aFloodStopsAtTheGatewayAndOtherCustomersAreNotAffected() {
        for (int i = 0; i < 3; i++) {
            post(OPENING, "198.51.100.1").expectStatus().isOk();
        }
        WebTestClient.ResponseSpec refused = post(OPENING, "198.51.100.1").expectStatus().isEqualTo(429);
        refused.expectHeader().valueEquals(HttpHeaders.RETRY_AFTER, "20").expectHeader().valueEquals("Access-Control-Allow-Origin", "https://ui.obs.test")
                .expectHeader().valueEquals(HttpHeaders.CACHE_CONTROL, "no-store").expectBody().jsonPath("$.code").isEqualTo("RATE_LIMITED");
        // Sign-in shares the limit with account opening; a different spelling of the path does not help.
        post("/api/auth/login", "198.51.100.1").expectStatus().isEqualTo(429);
        assertThat(UPSTREAM.requests()).hasSize(3);
        post(OPENING, "198.51.100.2").expectStatus().isOk();
        client.get().uri("/api/v1/payments").header("X-Forwarded-For", "198.51.100.1").exchange().expectStatus().isOk();
    }

    @Test
    void oneIpv6NetworkIsOneCustomerAndAForgedPrefixIsIgnored() {
        for (int i = 1; i <= 3; i++) {
            post(OPENING, "203.0.113." + i + ", 2001:db8:1:2::" + i).expectStatus().isOk();
        }
        post(OPENING, "203.0.113.9, 2001:db8:1:2:ffff::1").expectStatus().isEqualTo(429);
        post(OPENING, "2001:db8:1:3::1").expectStatus().isOk();
    }

    private WebTestClient.ResponseSpec post(String path, String forwardedFor) {
        return client.post().uri(path).header("X-Forwarded-For", forwardedFor).header("Origin", "https://ui.obs.test").exchange();
    }
}
