package ua.obs.gateway.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.net.URI;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class UpstreamOriginTest {
    @ParameterizedTest
    @CsvSource({
            "http://realtime.obs.test:8090, ws://realtime.obs.test:8090",
            "https://realtime.obs.test:8443/, wss://realtime.obs.test:8443",
            "https://[::1]:8443, wss://[::1]:8443"
    })
    void preservesHttpOriginAndConvertsWebSocketSchemeWithoutLosingAuthority(String origin, String websocket) {
        UpstreamOrigin upstream = new UpstreamOrigin(URI.create(origin));

        assertThat(upstream.destinationFor(RouteTransport.HTTP)).isEqualTo(URI.create(origin));
        assertThat(upstream.destinationFor(RouteTransport.WEBSOCKET)).isEqualTo(URI.create(websocket));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://user:password@payment.obs.test",
            "https://payment.obs.test/base",
            "https://payment.obs.test?tenant=bank",
            "https://payment.obs.test/#fragment",
            "ws://payment.obs.test",
            "ftp://payment.obs.test",
            "/payment",
            "https:///payment"
    })
    void rejectsAddressesThatAreNotHttpOrigins(String address) {
        assertThatIllegalArgumentException().isThrownBy(() -> new UpstreamOrigin(URI.create(address)));
    }
}
