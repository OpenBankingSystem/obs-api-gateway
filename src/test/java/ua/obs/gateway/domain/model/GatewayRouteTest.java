package ua.obs.gateway.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class GatewayRouteTest {
    @Test
    void copiesPublishedPathsAndPreventsLaterMutation() {
        List<String> paths = new ArrayList<>(List.of("/api/v1/payments"));
        GatewayRoute route = new GatewayRoute("payment", BackendService.PAYMENT, paths, RouteTransport.HTTP);

        paths.add("/internal/**");

        assertThat(route.paths()).containsExactly("/api/v1/payments");
        assertThatThrownBy(() -> route.paths().add("/internal/**"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"api/v1/payments", "/api/v1/payments?tenant=bank", "/api/v1/payments#fragment"})
    void rejectsPathsThatWouldMixPublicationWithQueryOrFragment(String path) {
        assertThatIllegalArgumentException().isThrownBy(() ->
                new GatewayRoute("payment", BackendService.PAYMENT, List.of(path), RouteTransport.HTTP));
    }

    @Test
    void requiresAnIdentifiableRouteWithAtLeastOnePath() {
        assertThatIllegalArgumentException().isThrownBy(() ->
                new GatewayRoute("", BackendService.PAYMENT, List.of("/api/v1/payments"), RouteTransport.HTTP));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new GatewayRoute("payment", BackendService.PAYMENT, List.of(), RouteTransport.HTTP));
    }
}
