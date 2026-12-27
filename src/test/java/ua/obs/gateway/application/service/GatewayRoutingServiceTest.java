package ua.obs.gateway.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import ua.obs.gateway.application.model.ResolvedGatewayRoute;
import ua.obs.gateway.application.port.UpstreamDirectory;
import ua.obs.gateway.domain.model.BackendService;
import ua.obs.gateway.domain.model.GatewayAudience;
import ua.obs.gateway.domain.model.RouteTransport;
import ua.obs.gateway.domain.model.UpstreamOrigin;
import ua.obs.gateway.domain.service.GatewayRoutingPolicy;

class GatewayRoutingServiceTest {
    @Test
    void backofficeResolvesOnlyItsServicesIncludingTheSharedAuthenticationPath() {
        List<BackendService> requestedServices = new ArrayList<>();
        UpstreamDirectory upstreams = service -> {
            requestedServices.add(service);
            assertThat(service).isIn(BackendService.BACKOFFICE_AUTH, BackendService.BACKOFFICE);
            return new UpstreamOrigin(URI.create("https://" + service.key() + ".obs.test"));
        };
        GatewayRoutingService routing = new GatewayRoutingService(new GatewayRoutingPolicy(), upstreams);

        List<ResolvedGatewayRoute> routes = routing.routesFor(GatewayAudience.BACKOFFICE);
        ResolvedGatewayRoute authentication = routes.stream()
                .filter(route -> route.route().paths().contains("/api/auth")).findFirst().orElseThrow();

        assertThat(requestedServices).containsOnly(BackendService.BACKOFFICE_AUTH, BackendService.BACKOFFICE)
                .doesNotContain(BackendService.AUTH);
        assertThat(authentication.destination()).isEqualTo(URI.create("https://backoffice-auth.obs.test"));
    }

    @Test
    void clientResolvesSecureRealtimeForBothTransportsAndPublishesAnImmutableResult() {
        List<BackendService> requestedServices = new ArrayList<>();
        UpstreamDirectory upstreams = service -> {
            requestedServices.add(service);
            assertThat(service).isNotIn(BackendService.BACKOFFICE_AUTH, BackendService.BACKOFFICE);
            return new UpstreamOrigin(URI.create("https://" + service.key() + ".obs.test:8443"));
        };
        GatewayRoutingService routing = new GatewayRoutingService(new GatewayRoutingPolicy(), upstreams);

        List<ResolvedGatewayRoute> routes = routing.routesFor(GatewayAudience.CLIENT);
        List<ResolvedGatewayRoute> realtimeRoutes = routes.stream()
                .filter(route -> route.route().service() == BackendService.REALTIME).toList();

        assertThat(requestedServices).doesNotContain(BackendService.BACKOFFICE_AUTH, BackendService.BACKOFFICE);
        assertThat(realtimeRoutes).hasSize(2).allSatisfy(route -> {
            String expectedScheme = route.route().transport() == RouteTransport.WEBSOCKET ? "wss" : "https";
            assertThat(route.destination()).isEqualTo(URI.create(expectedScheme + "://realtime.obs.test:8443"));
        });
        assertThatThrownBy(routes::clear).isInstanceOf(UnsupportedOperationException.class);
    }
}
