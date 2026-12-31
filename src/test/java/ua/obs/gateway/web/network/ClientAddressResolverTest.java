package ua.obs.gateway.web.network;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetSocketAddress;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ClientAddressResolverTest {
    private final ClientAddressResolver resolver = new ClientAddressResolver(List.of("10.0.0.0/8", "2001:db8:1::/48"));

    @Test
    void ignoresForwardedAddressesFromUntrustedPeers() {
        assertThat(resolver.resolve(peer("198.51.100.8"), List.of("192.0.2.1"))).isEqualTo("198.51.100.8");
        assertThat(resolver.resolve(peer("198.51.100.8"), List.of("garbage"))).isEqualTo("198.51.100.8");
        assertThat(new ClientAddressResolver(List.of()).resolve(peer("10.0.0.1"), List.of("192.0.2.1"))).isEqualTo("10.0.0.1");
    }

    @Test
    void walksTrustedHopsFromTheRightAndIgnoresAClientSuppliedPrefix() {
        assertThat(resolver.resolve(peer("10.0.0.3"), List.of("192.0.2.1, 198.51.100.8", "10.0.0.1, 10.0.0.2")))
                .isEqualTo("198.51.100.8");
        assertThat(resolver.resolve(peer("2001:db8:1::3"), List.of("::ffff:198.51.100.8"))).isEqualTo("198.51.100.8");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "192.0.2.1,", "localhost", "192.0.2.1:443", "fe80::1%eth0"})
    void refusesAnUnusableChainFromATrustedProxy(String chain) {
        assertThatThrownBy(() -> resolver.resolve(peer("10.0.0.1"), List.of(chain))).isInstanceOf(InvalidClientIpException.class);
    }

    @Test
    void refusesMissingAndOversizedChains() {
        assertThatThrownBy(() -> resolver.resolve(peer("10.0.0.1"), List.of())).isInstanceOf(InvalidClientIpException.class);
        assertThatThrownBy(() -> resolver.resolve(peer("10.0.0.1"), List.of(String.join(",", Collections.nCopies(33, "10.0.0.1")))))
                .isInstanceOf(InvalidClientIpException.class);
    }

    private static InetSocketAddress peer(String address) {
        return new InetSocketAddress(address, 40000);
    }
}
