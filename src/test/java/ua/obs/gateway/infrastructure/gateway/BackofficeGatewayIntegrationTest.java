package ua.obs.gateway.infrastructure.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import ua.obs.gateway.GatewayApplication;

@ActiveProfiles("local")
@SpringBootTest(classes = GatewayApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "gateway.audience=backoffice")
class BackofficeGatewayIntegrationTest {
    private static final MockUpstream CLIENT_UPSTREAM = new MockUpstream();
    private static final MockUpstream BACKOFFICE_UPSTREAM = new MockUpstream();
    @LocalServerPort private int port;
    private WebTestClient client;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        CLIENT_UPSTREAM.configure(registry);
        registry.add("gateway.upstreams.backoffice-auth", BACKOFFICE_UPSTREAM::uri);
        registry.add("gateway.upstreams.backoffice", BACKOFFICE_UPSTREAM::uri);
    }

    @BeforeEach
    void prepare() {
        CLIENT_UPSTREAM.reset();
        BACKOFFICE_UPSTREAM.reset();
        client = WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port)
                .responseTimeout(Duration.ofSeconds(5)).build();
    }

    @AfterAll
    static void stopUpstreams() {
        CLIENT_UPSTREAM.close();
        BACKOFFICE_UPSTREAM.close();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/auth/csrf", "/api/auth/me", "/api/admin/employees",
            "/api/admin/employees/123/disable", "/api/backoffice/v1/me", "/api/backoffice/v1/payments/123",
            "/oauth2/authorization/entra", "/login/oauth2/code/entra?code=sample&state=sample"})
    void routesOnlyToBackofficeUpstream(String path) {
        client.get().uri(path).exchange().expectStatus().isOk().expectBody(Void.class);
        assertThat(BACKOFFICE_UPSTREAM.lastRequest().uri()).isEqualTo(path);
        assertThat(CLIENT_UPSTREAM.requests()).isEmpty();
    }

    @Test
    void forwardsOpaqueBearerWithoutJwtAssumptions() {
        String token = "a".repeat(43);
        client.get().uri("/api/backoffice/v1/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange().expectStatus().isOk().expectBody(Void.class);
        assertThat(BACKOFFICE_UPSTREAM.lastRequest().header(HttpHeaders.AUTHORIZATION)).isEqualTo("Bearer " + token);
        assertThat(BACKOFFICE_UPSTREAM.lastRequest().values("X-Forwarded-For")).containsExactly("127.0.0.1");
    }

    @Test
    void preservesBackofficeSessionAndCsrfProof() {
        client.post().uri("/api/auth/token").header(HttpHeaders.COOKIE, "BOSESSION=existing-session")
                .header("X-CSRF-TOKEN", "existing-proof").bodyValue("{\"audience\":\"obs-backoffice-api\"}")
                .exchange().expectStatus().isOk().expectBody(Void.class);
        assertThat(BACKOFFICE_UPSTREAM.lastRequest().header(HttpHeaders.COOKIE)).isEqualTo("BOSESSION=existing-session");
        assertThat(BACKOFFICE_UPSTREAM.lastRequest().header("X-CSRF-TOKEN")).isEqualTo("existing-proof");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/loans/offers", "/api/v1/loans/applications/123/submit", "/api/v1/payments", "/api/v1/accounts", "/api/v1/esign/keys",
            "/api/web/v1/users/me", "/api/web/v1/corporate/current/summary", "/api/client/v1/tickets/123",
            "/api/client/v1/realtime/events", "/api/bank/v1/realtime/events", "/api/bank/v1/tickets/queue",
            "/api/public/v1/account-opening", "/api/public/v1/account-opening/applications/123",
            "/api/bank/v1/account-opening/applications/123/approve", "/api/internal/v1/account-opening/providers/callback",
            "/internal/v1/account-opening/applications/123", "/api/bank/v1/onboarding", "/api/bank/v1/onboardings/123",
            "/.well-known/jwks.json", "/actuator/health", "/ws", "/login/unsafe", "/oauth2/unsafe"})
    void excludesClientAndInternalApis(String path) {
        client.get().uri(path).exchange().expectStatus().isNotFound().expectBody(Void.class);
        assertThat(CLIENT_UPSTREAM.requests()).isEmpty();
        assertThat(BACKOFFICE_UPSTREAM.requests()).isEmpty();
    }
}
