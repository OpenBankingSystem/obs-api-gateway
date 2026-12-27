package ua.obs.gateway.domain.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import ua.obs.gateway.domain.model.BackendService;
import ua.obs.gateway.domain.model.GatewayAudience;
import ua.obs.gateway.domain.model.GatewayRoute;

class GatewayRoutingPolicyTest {
    private final GatewayRoutingPolicy policy = new GatewayRoutingPolicy();

    @Test
    void separatesAudienceServicesEvenWhenAuthenticationPathsAreShared() {
        List<GatewayRoute> clientRoutes = policy.routesFor(GatewayAudience.CLIENT);
        List<GatewayRoute> backofficeRoutes = policy.routesFor(GatewayAudience.BACKOFFICE);

        assertThat(clientRoutes).extracting(GatewayRoute::service)
                .doesNotContain(BackendService.BACKOFFICE_AUTH, BackendService.BACKOFFICE);
        assertThat(backofficeRoutes).extracting(GatewayRoute::service)
                .containsOnly(BackendService.BACKOFFICE_AUTH, BackendService.BACKOFFICE);
        assertThat(authenticationRoute(clientRoutes).service()).isEqualTo(BackendService.AUTH);
        assertThat(authenticationRoute(backofficeRoutes).service()).isEqualTo(BackendService.BACKOFFICE_AUTH);
    }

    @Test
    void publishedRoutesCannotBeRemovedByAConsumer() {
        List<GatewayRoute> publishedRoutes = policy.routesFor(GatewayAudience.CLIENT);

        assertThatThrownBy(publishedRoutes::clear).isInstanceOf(UnsupportedOperationException.class);
        assertThat(policy.routesFor(GatewayAudience.CLIENT)).isNotEmpty();
    }

    @Test
    void publishesOnlyPublicOpeningPathsForOnboarding() {
        List<GatewayRoute> onboardingRoutes = policy.routesFor(GatewayAudience.CLIENT).stream()
                .filter(route -> route.service() == BackendService.ONBOARDING).toList();

        assertThat(onboardingRoutes).hasSize(1);
        assertThat(onboardingRoutes.getFirst().paths())
                .containsExactly("/api/public/v1/account-opening", "/api/public/v1/account-opening/**");
        assertThat(policy.routesFor(GatewayAudience.BACKOFFICE)).extracting(GatewayRoute::service)
                .doesNotContain(BackendService.ONBOARDING);
    }

    private static GatewayRoute authenticationRoute(List<GatewayRoute> routes) {
        return routes.stream().filter(route -> route.paths().contains("/api/auth")).findFirst().orElseThrow();
    }
}
