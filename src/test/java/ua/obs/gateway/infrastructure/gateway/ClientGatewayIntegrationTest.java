package ua.obs.gateway.infrastructure.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import io.netty.buffer.Unpooled;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;
import reactor.netty.http.client.WebsocketClientSpec;
import ua.obs.gateway.GatewayApplication;

@ActiveProfiles("local")
@SpringBootTest(classes = GatewayApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "gateway.audience=client")
class ClientGatewayIntegrationTest {
    private static final MockUpstream UPSTREAM = new MockUpstream();
    private static final MockUpstream ONBOARDING_UPSTREAM = new MockUpstream();
    @LocalServerPort private int port;
    @LocalManagementPort private int managementPort;
    private WebTestClient client;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        UPSTREAM.configure(registry);
        registry.add("gateway.upstreams.onboarding", ONBOARDING_UPSTREAM::uri);
    }

    @BeforeEach
    void prepare() {
        UPSTREAM.reset();
        ONBOARDING_UPSTREAM.reset();
        client = WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + port)
                .responseTimeout(Duration.ofSeconds(5)).build();
    }

    @AfterAll
    static void stopUpstream() {
        UPSTREAM.close();
        ONBOARDING_UPSTREAM.close();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/auth/csrf", "/api/auth/jwks", "/api/auth/profiles",
            "/api/web/v1/users/me", "/api/mobile/v1/users/me/contacts",
            "/api/web/v1/corporate/current/summary", "/api/mobile/v1/corporate/current/registration",
            "/api/v1/loans/offers", "/api/v1/loans/applications/123/submit", "/api/v1/loans/calendar",
            "/api/v1/accounts", "/api/v1/accounts/123", "/api/v1/account-policy",
            "/api/v1/cards", "/api/v1/cards/123", "/api/v1/cards/issue", "/api/v1/cards/123/commands",
            "/api/v1/cards/123/commands/456", "/api/v1/stored-cards", "/api/v1/stored-cards/token-123",
            "/api/v1/payroll/projects", "/api/v1/payroll/projects/123", "/api/v1/payroll/projects/123/employees",
            "/api/v1/payroll/projects/123/time-entries", "/api/v1/payroll/projects/123/reports",
            "/api/v1/payroll/projects/123/employees/456/compensation",
            "/api/v1/payroll/projects/123/runs/456/payments", "/api/v1/payroll/projects/123/documents/456/content",
            "/api/v1/payments", "/api/v1/payments/123/history", "/api/v1/esign/capabilities",
            "/api/v1/statements/accounts/123/statement?from=2026-12-01&to=2026-12-25",
            "/api/v1/currency-exchange/quote?debitCurrency=UAH&creditCurrency=USD&amountSide=DEBIT&amountMinor=100",
            "/api/v1/templates", "/api/v1/templates/123/use",
            "/api/v1/currency-exchange/rates", "/api/v1/currency-exchange/orders", "/api/v1/currency-exchange/orders/123/submit",
            "/api/v1/statements/companies/summary?from=2026-12-01&to=2026-12-25", "/api/v1/accounts/companies", "/api/v1/esign/pending", "/api/v1/payments/companies",
            "/api/v1/acquiring/merchants", "/api/merchant/v1/payments", "/api/merchant/v1/payments/123", "/api/merchant/v1/customers/c-1/cards", "/api/merchant/v1/customers/c-1/cards/1",
            "/api/v1/budgets/report?month=2026-12", "/api/v1/budgets/plans/2026-12",
            "/api/v1/deposits", "/api/v1/deposits/products/TERM/forecast?amountMinor=100&termDays=31", "/api/v1/deposits/instructions/123/submit",
            "/api/v1/statements/accounts/123/statement/operations?from=2026-12-01&to=2026-12-25&size=50",
            "/api/v1/statements/accounts/123/statement.csv?from=2026-12-01&to=2026-12-25",
            "/api/web/v1/signature-matrices/current", "/api/mobile/v1/signature-matrices/current",
            "/api/client/v1/tickets/123/thread", "/api/v1/ticket-topics", "/api/v1/ticket-types",
            "/api/client/v1/realtime/events"})
    void routesExistingClientApisWithoutRewritingPaths(String path) {
        client.get().uri(path).header(HttpHeaders.AUTHORIZATION, "Bearer test-token").exchange()
                .expectStatus().isOk().expectBody(Void.class);
        assertThat(UPSTREAM.lastRequest().uri()).isEqualTo(path);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/.well-known/jwks.json", "/api/auth/jwks"})
    void servesPublicAuthKeysWithoutForwardingSessionCredentials(String path) {
        client.get().uri(path)
                .header(HttpHeaders.AUTHORIZATION, "Bearer private-token")
                .header(HttpHeaders.COOKIE, "session=secret")
                .header("X-XSRF-TOKEN", "proof").exchange()
                .expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.CACHE_CONTROL, "public, max-age=60, must-revalidate")
                .expectHeader().doesNotExist(HttpHeaders.SET_COOKIE)
                .expectBody().jsonPath("$.keys[0].kid").isEqualTo("client-v2");
        MockUpstream.Request request = UPSTREAM.lastRequest();
        assertThat(request.uri()).isEqualTo(path);
        assertThat(request.values(HttpHeaders.AUTHORIZATION)).isEmpty();
        assertThat(request.values(HttpHeaders.COOKIE)).isEmpty();
        assertThat(request.values("X-XSRF-TOKEN")).isEmpty();
    }

    @Test
    void onlyPublishesTheExactDiscoveryGetAndNeverCachesErrorsOrOtherResponses() {
        client.post().uri("/.well-known/jwks.json").exchange().expectStatus().isNotFound();
        client.get().uri("/.well-known/jwks.json/extra").exchange().expectStatus().isNotFound();
        assertThat(UPSTREAM.requests()).isEmpty();
        client.get().uri("/.well-known/jwks.json?upstream-error").exchange().expectStatus().isEqualTo(422)
                .expectHeader().valueEquals(HttpHeaders.CACHE_CONTROL, "no-store");
        client.get().uri("/api/auth/csrf").exchange().expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.CACHE_CONTROL, "no-store");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/public/v1/account-opening", "/api/public/v1/account-opening/capabilities",
            "/api/public/v1/account-opening/applications", "/api/public/v1/account-opening/applications/123/documents"})
    void routesPublicAccountOpeningToOnboardingOnly(String path) {
        client.get().uri(path).exchange().expectStatus().isOk().expectBody(Void.class);
        assertThat(ONBOARDING_UPSTREAM.lastRequest().uri()).isEqualTo(path);
        assertThat(UPSTREAM.requests()).isEmpty();
    }

    @Test
    void preservesAccountOpeningPathBodyBearerAndIdempotencyKey() {
        String uri = "/api/public/v1/account-opening/applications/123/questionnaire?revision=2";
        String body = "{\"companyName\":\"Тест\"}";
        client.put().uri(uri).contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.AUTHORIZATION, "Bearer application-session-token")
                .header("Idempotency-Key", "opening.2026-10-13")
                .bodyValue(body).exchange().expectStatus().isOk().expectBody()
                .consumeWith(result -> assertThat(result.getResponseBody()).isEqualTo(body.getBytes(StandardCharsets.UTF_8)));
        MockUpstream.Request request = ONBOARDING_UPSTREAM.lastRequest();
        assertThat(request.method()).isEqualTo("PUT");
        assertThat(request.uri()).isEqualTo(uri);
        assertThat(request.body()).isEqualTo(body.getBytes(StandardCharsets.UTF_8));
        assertThat(request.header(HttpHeaders.AUTHORIZATION)).isEqualTo("Bearer application-session-token");
        assertThat(request.header("Idempotency-Key")).isEqualTo("opening.2026-10-13");
        assertThat(UPSTREAM.requests()).isEmpty();
    }

    @Test
    void preservesRequestPathQueryBodyBearerCookiesAndIdempotencyKey() {
        String uri = "/api/v1/payments/transport?filter=a%2Fb&sort=created&sort=id";
        String body = "{\"amount\":\"12.50\",\"purpose\":\"Тест\"}";
        client.post().uri(URI.create("http://127.0.0.1:" + port + uri)).contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.AUTHORIZATION, "Bearer opaque-or-jwt-token")
                .header(HttpHeaders.COOKIE, "__Secure-obs-refresh=secret; __Host-obs-xsrf=proof")
                .header("Idempotency-Key", "payment.2026-10-10")
                .header("X-XSRF-TOKEN", "csrf-proof")
                .header("X-Request-Id", "test.request-42")
                .bodyValue(body).exchange().expectStatus().isOk()
                .expectHeader().valueEquals("X-Request-Id", "test.request-42")
                .expectBody().consumeWith(result -> assertThat(result.getResponseBody())
                        .isEqualTo(body.getBytes(StandardCharsets.UTF_8)));
        MockUpstream.Request request = UPSTREAM.lastRequest();
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.uri()).isEqualTo(uri);
        assertThat(request.body()).isEqualTo(body.getBytes(StandardCharsets.UTF_8));
        assertThat(request.header(HttpHeaders.AUTHORIZATION)).isEqualTo("Bearer opaque-or-jwt-token");
        assertThat(request.header(HttpHeaders.COOKIE)).contains("__Secure-obs-refresh=secret", "__Host-obs-xsrf=proof");
        assertThat(request.header("Idempotency-Key")).isEqualTo("payment.2026-10-10");
        assertThat(request.header("X-XSRF-TOKEN")).isEqualTo("csrf-proof");
        assertThat(request.header("X-Request-Id")).isEqualTo("test.request-42");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/bank/v1/corporate/clients/123", "/api/bank/v1/tickets/queue",
            "/api/bank/v1/realtime/events", "/api/backoffice/v1/me", "/api/admin/employees",
            "/internal/v1/loan-offers/123", "/internal/v1/loan-agreements/123", "/internal/v1/documents/123",
            "/api/v1/clients/123/account-policy", "/internal/auth", "/obs.auth.v1.AccessContextService/ResolveAccessContext",
            "/internal/v1/clients/123/cards", "/bank/v1/clients/123/commands/456/result",
            "/vault/v1/clients/123/tokens/456/resolve", "/api/v1/stored-cards/token/resolve",
            "/api/v1/stored-cards/token/confirm", "/api/v1/stored-cards/token/rotate",
            "/internal/v1/clients/123/payroll/projects", "/crm/v1/clients/123/payroll/projects",
            "/bank/v1/payroll/projects/123", "/api/v1/payroll/unknown",
            "/api/merchant/v1/other", "/api/merchant/v1/payments/123/refund", "/api/merchant/v1/customers/c-1", "/api/v1/budgets-other", "/api/v1/deposits-other", "/api/v1/templates-other", "/api/v1/currency-exchange", "/api/v1/currency-exchange/unknown",
            "/api/v1/statements", "/api/v1/statements/accounts/123", "/api/v1/statements/accounts/123/statement/unknown",
            "/api/v1/reports/accounts/123/statement",
            "/api/bank/v1/account-opening/applications/123/approve", "/api/internal/v1/account-opening/providers/callback",
            "/internal/v1/account-opening/applications/123", "/api/bank/v1/onboarding", "/api/bank/v1/onboardings/123",
            "/api/public/v1/account-opening-other", "/api/public/v1/account-opening-other/applications",
            "/actuator/health", "/actuator/gateway/routes", "/api/unknown", "/api/authentication", "/ws"})
    void rejectsInternalBankAndUnknownPathsWithoutCallingUpstream(String path) {
        client.get().uri(path).exchange().expectStatus().isNotFound().expectBody(Void.class);
        assertThat(UPSTREAM.requests()).isEmpty();
        assertThat(ONBOARDING_UPSTREAM.requests()).isEmpty();
    }

    @Test
    void neverRoutesPanEnrollmentEvenWhenTheBodyExceedsTheBufferLimit() {
        for (String path : List.of("/api/v1/stored-cards", "/api/v1/stored-cards/", "/api/v1/stored-cards/token")) {
            client.post().uri(path).contentType(MediaType.APPLICATION_JSON).bodyValue(new byte[1025])
                    .exchange().expectStatus().isNotFound().expectHeader().valueEquals(HttpHeaders.CACHE_CONTROL, "no-store");
        }
        client.options().uri("/api/v1/stored-cards").header(HttpHeaders.ORIGIN, "https://ui.obs.test")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST").exchange().expectStatus().isForbidden();
        assertThat(UPSTREAM.requests()).isEmpty();
    }

    @Test
    void storedCardMetadataAndRevocationAreBodylessAndCollectionDeletionIsUnpublished() {
        client.delete().uri("/api/v1/stored-cards").exchange().expectStatus().isNotFound();
        client.method(org.springframework.http.HttpMethod.DELETE).uri("/api/v1/stored-cards/token")
                .bodyValue("ignored").exchange().expectStatus().isEqualTo(413);
        Integer chunkedStatus = HttpClient.create()
                .request(io.netty.handler.codec.http.HttpMethod.DELETE)
                .uri("http://127.0.0.1:" + port + "/api/v1/stored-cards/token")
                .send(Flux.just(Unpooled.wrappedBuffer(new byte[3]), Unpooled.wrappedBuffer(new byte[3])))
                .responseSingle((response, bytes) -> bytes.thenReturn(response.status().code()))
                .block(Duration.ofSeconds(5));
        assertThat(chunkedStatus).isEqualTo(413);
        assertThat(UPSTREAM.requests()).isEmpty();
        client.delete().uri("/api/v1/stored-cards/token").exchange().expectStatus().isOk();
        assertThat(UPSTREAM.lastRequest().method()).isEqualTo("DELETE");
        client.head().uri("/api/v1/stored-cards").exchange().expectStatus().isOk();
        assertThat(UPSTREAM.lastRequest().method()).isEqualTo("HEAD");
    }

    @Test
    void replacesSpoofedIdentityAndForwardingHeadersWithObservedPeer() {
        WebTestClient.RequestHeadersSpec<?> request = client.get().uri("/api/v1/payments")
                .header("Forwarded", "for=198.51.100.1;proto=https")
                .header("X-Forwarded-For", "198.51.100.2", "198.51.100.3")
                .header("X-Forwarded-Proto", "https").header("X-Forwarded-Host", "spoofed.example")
                .header("X-Forwarded-Port", "443").header("X-Forwarded-Prefix", "/spoofed")
                .header("X-Real-IP", "198.51.100.4");
        List<String> identities = List.of("X-User-Id", "X-Profile-Id", "X-Entity-Id", "X-Roles", "X-Permissions",
                "X-Authenticated-User", "X-Client-Id");
        identities.forEach(name -> request.header(name, "spoofed"));
        request.exchange().expectStatus().isOk().expectBody(Void.class);
        MockUpstream.Request received = UPSTREAM.lastRequest();
        assertThat(received.values("Forwarded")).isEmpty();
        assertThat(received.values("X-Real-IP")).isEmpty();
        assertThat(received.values("X-Forwarded-For")).containsExactly("127.0.0.1");
        assertThat(received.values("X-Forwarded-Proto")).containsExactly("http");
        assertThat(received.values("X-Forwarded-Host")).doesNotContain("spoofed.example");
        assertThat(received.values("X-Forwarded-Port")).doesNotContain("443");
        assertThat(received.values("X-Forwarded-Prefix")).isEmpty();
        identities.forEach(name -> assertThat(received.values(name)).as(name).isEmpty());
    }

    @Test
    void regeneratesUnsafeCorrelationIdsAndUsesSameIdForUpstreamAndResponse() {
        EntityExchangeResult<byte[]> response = client.get().uri("/api/v1/payments")
                .header("X-Request-Id", "unsafe request id")
                .exchange().expectStatus().isOk().expectBody().returnResult();
        String requestId = response.getResponseHeaders().getFirst("X-Request-Id");
        assertThat(requestId).matches("[A-Za-z0-9._-]{1,64}").isNotEqualTo("unsafe request id");
        assertThat(UPSTREAM.lastRequest().header("X-Request-Id")).isEqualTo(requestId);
    }

    @Test
    void rejectsContentLengthAboveLimitBeforeContactingUpstream() {
        client.post().uri("/api/v1/payments").contentType(MediaType.APPLICATION_OCTET_STREAM)
                .bodyValue(new byte[1025]).exchange().expectStatus().isEqualTo(413)
                .expectHeader().exists("X-Request-Id").expectBody()
                .jsonPath("$.code").isEqualTo("REQUEST_TOO_LARGE")
                .jsonPath("$.requestId").isNotEmpty();
        assertThat(UPSTREAM.requests()).isEmpty();
    }

    @Test
    void enforcesBodyLimitForChunkedRequestsBeforeContactingUpstream() {
        HttpResult result = HttpClient.create()
                .headers(headers -> headers.add("Content-Type", "application/octet-stream"))
                .post().uri("http://127.0.0.1:" + port + "/api/v1/payments")
                .send(Flux.just(Unpooled.wrappedBuffer(new byte[700]), Unpooled.wrappedBuffer(new byte[700])))
                .responseSingle((response, bytes) -> bytes.asString()
                        .map(body -> new HttpResult(response.status().code(), body))).block(Duration.ofSeconds(5));
        assertThat(result).isNotNull();
        assertThat(result.status()).isEqualTo(413);
        assertThat(result.body()).contains("REQUEST_TOO_LARGE", "requestId");
        assertThat(UPSTREAM.requests()).isEmpty();
    }

    @Test
    void permitsExactLimitAndForwardsBodyOnce() {
        byte[] body = new byte[1024];
        client.post().uri("/api/v1/payments").contentType(MediaType.APPLICATION_OCTET_STREAM)
                .bodyValue(body).exchange().expectStatus().isOk().expectBody()
                .consumeWith(result -> assertThat(result.getResponseBody()).isEqualTo(body));
        assertThat(UPSTREAM.requests()).hasSize(1);
        assertThat(UPSTREAM.lastRequest().body()).isEqualTo(body);
    }

    @Test
    void allowsCredentialedCorsPreflightForConfiguredOrigin() {
        client.options().uri("/api/auth/login").header(HttpHeaders.ORIGIN, "https://ui.obs.test")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "content-type,x-xsrf-token")
                .exchange().expectStatus().isOk()
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "https://ui.obs.test")
                .expectHeader().valueEquals(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true")
                .expectBody(Void.class);
        assertThat(UPSTREAM.requests()).isEmpty();
    }

    @Test
    void rejectsUnconfiguredCorsOriginBeforeCallingUpstream() {
        client.options().uri("/api/auth/login").header(HttpHeaders.ORIGIN, "https://evil.obs.test")
                .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                .exchange().expectStatus().isForbidden()
                .expectHeader().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN)
                .expectBody(Void.class);
        assertThat(UPSTREAM.requests()).isEmpty();
    }

    @Test
    void retainsUpstreamErrorBodyStatusAndAllCookies() {
        EntityExchangeResult<byte[]> response = client.post().uri("/api/auth/upstream-error")
                .bodyValue("{}").exchange()
                .expectStatus().isEqualTo(422).expectBody()
                .jsonPath("$.code").isEqualTo("UPSTREAM_VALIDATION")
                .jsonPath("$.detail").isEqualTo("original").returnResult();
        assertThat(response.getResponseHeaders().get(HttpHeaders.SET_COOKIE)).containsExactly(
                "session=kept; Path=/api/auth; HttpOnly; Secure; SameSite=Strict", "csrf=kept; Path=/; Secure");
    }

    @Test
    void returnsSafeTimeoutErrorWithRequestId() {
        client.get().uri("/api/v1/payments/slow-response").header("X-Request-Id", "timeout-test")
                .exchange().expectStatus().isEqualTo(504)
                .expectHeader().valueEquals("X-Request-Id", "timeout-test")
                .expectBody().jsonPath("$.code").isEqualTo("UPSTREAM_TIMEOUT")
                .jsonPath("$.requestId").isEqualTo("timeout-test")
                .jsonPath("$.message").value(message -> assertThat(message.toString())
                        .doesNotContain("127.0.0.1", "Exception", "reactor.netty"));
    }

    @Test
    void keepsHealthOnSeparateManagementListener() {
        assertThat(managementPort).isNotEqualTo(port);
        WebTestClient.bindToServer().baseUrl("http://127.0.0.1:" + managementPort).build()
                .get().uri("/actuator/health/liveness").exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.status").isEqualTo("UP");
        assertThat(UPSTREAM.requests()).isEmpty();
    }

    @Test
    void proxiesWebSocketMessagesOriginAndTicketSubprotocols() {
        AtomicReference<String> selectedProtocol = new AtomicReference<>();
        String ticket = "ticket." + "a".repeat(43);
        String echoed = HttpClient.create().headers(headers -> headers.add(HttpHeaders.ORIGIN, "https://ui.obs.test"))
                .websocket(WebsocketClientSpec.builder().protocols("obs.realtime.v1," + ticket).build())
                .uri("ws://127.0.0.1:" + port + "/ws")
                .handle((inbound, outbound) -> {
                    selectedProtocol.set(inbound.selectedSubprotocol());
                    return outbound.sendString(Mono.just("gateway-ping")).then()
                            .thenMany(inbound.receive().asString().take(1));
                }).next().block(Duration.ofSeconds(5));
        assertThat(echoed).isEqualTo("gateway-ping");
        assertThat(selectedProtocol).hasValue("obs.realtime.v1");
        assertThat(UPSTREAM.lastRequest().header(HttpHeaders.ORIGIN)).isEqualTo("https://ui.obs.test");
        assertThat(UPSTREAM.lastRequest().header("Sec-WebSocket-Protocol")).contains("obs.realtime.v1", ticket);
        assertThat(UPSTREAM.lastRequest().values(HttpHeaders.AUTHORIZATION)).isEmpty();
    }

    private record HttpResult(int status, String body) { }
}
