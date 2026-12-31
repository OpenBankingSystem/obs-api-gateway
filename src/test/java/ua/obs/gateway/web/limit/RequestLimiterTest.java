package ua.obs.gateway.web.limit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.http.server.PathContainer;

class RequestLimiterTest {
    private final AtomicLong now = new AtomicLong(Long.MAX_VALUE - 1_000);
    private final RequestLimiter limiter = limiter(3);

    @Test
    void allowsABurstThenOnlyTheConfiguredRate() {
        for (int i = 0; i < 60; i++) {
            assertThat(limiter.retryAfterSeconds(RequestGroup.GENERAL, "192.0.2.1")).isZero();
        }
        assertThat(limiter.retryAfterSeconds(RequestGroup.GENERAL, "192.0.2.1")).isEqualTo(1);
        // Being refused does not postpone the next allowed request, also when the clock value overflows.
        now.addAndGet(Duration.ofMillis(1_100).toNanos());
        assertThat(limiter.retryAfterSeconds(RequestGroup.GENERAL, "192.0.2.1")).isZero();
        assertThat(limiter.retryAfterSeconds(RequestGroup.GENERAL, "192.0.2.1")).isEqualTo(1);
    }

    @Test
    void keepsClientsAndGroupsApart() {
        assertThat(limiter.retryAfterSeconds(RequestGroup.SIGN_IN, "192.0.2.1")).isZero();
        assertThat(limiter.retryAfterSeconds(RequestGroup.SIGN_IN, "192.0.2.1")).isZero();
        assertThat(limiter.retryAfterSeconds(RequestGroup.SIGN_IN, "192.0.2.1")).isEqualTo(30);
        assertThat(limiter.retryAfterSeconds(RequestGroup.SIGN_IN, "192.0.2.2")).isZero();
        assertThat(limiter.retryAfterSeconds(RequestGroup.GENERAL, "192.0.2.1")).isZero();
    }

    @Test
    void changingAddressesNeitherExhaustsMemoryNorEscapesTheLimit() {
        int allowed = 0;
        for (int i = 0; i < 1_000; i++) {
            allowed += limiter.retryAfterSeconds(RequestGroup.SIGN_IN, "address-" + i) == 0 ? 1 : 0;
        }
        assertThat(allowed).isEqualTo(3 + 2);
        assertThat(limiter.trackedClients()).isEqualTo(4);
        now.addAndGet(Duration.ofMinutes(2).toNanos());
        assertThat(limiter.retryAfterSeconds(RequestGroup.SIGN_IN, "later")).isZero();
        assertThat(limiter.trackedClients()).isEqualTo(1);
    }

    @Test
    void parallelRequestsNeverExceedTheLimit() {
        AtomicInteger allowed = new AtomicInteger();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 500; i++) {
                executor.submit(() -> {
                    if (limiter.retryAfterSeconds(RequestGroup.GENERAL, "192.0.2.9") == 0) {
                        allowed.incrementAndGet();
                    }
                });
            }
        }
        assertThat(allowed).hasValue(60);
    }

    @Test
    void anEncodedPathStaysInItsGroup() {
        assertThat(RequestGroup.of(PathContainer.parsePath("/api/%61uth/login"))).isEqualTo(RequestGroup.SIGN_IN);
        assertThat(RequestGroup.of(PathContainer.parsePath("/login"))).isEqualTo(RequestGroup.SIGN_IN);
        assertThat(RequestGroup.of(PathContainer.parsePath("/api/public/v1/account-opening/sessions"))).isEqualTo(RequestGroup.SIGN_IN);
        assertThat(RequestGroup.of(PathContainer.parsePath("/api/merchant/v1/payments"))).isEqualTo(RequestGroup.MERCHANT);
        assertThat(RequestGroup.of(PathContainer.parsePath("/api/v1/payments"))).isEqualTo(RequestGroup.GENERAL);
    }

    @Test
    void refusesAMissingLimit() {
        assertThatThrownBy(() -> new RequestLimiter(Map.of(RequestGroup.GENERAL, 1), 10, now::get)).isInstanceOf(IllegalArgumentException.class);
    }

    private RequestLimiter limiter(int maxClients) {
        return new RequestLimiter(Map.of(RequestGroup.GENERAL, 60, RequestGroup.SIGN_IN, 2, RequestGroup.MERCHANT, 100), maxClients, now::get);
    }
}
