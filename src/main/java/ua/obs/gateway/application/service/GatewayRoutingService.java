package ua.obs.gateway.application.service;

import java.util.List;
import java.util.Objects;
import ua.obs.gateway.application.model.ResolvedGatewayRoute;
import ua.obs.gateway.application.port.UpstreamDirectory;
import ua.obs.gateway.domain.model.GatewayAudience;
import ua.obs.gateway.domain.model.GatewayRoute;
import ua.obs.gateway.domain.model.UpstreamOrigin;
import ua.obs.gateway.domain.service.GatewayRoutingPolicy;

/** Resolves only the services published for the selected audience. */
public final class GatewayRoutingService {
    private final GatewayRoutingPolicy policy;
    private final UpstreamDirectory upstreams;

    public GatewayRoutingService(GatewayRoutingPolicy policy, UpstreamDirectory upstreams) {
        this.policy = Objects.requireNonNull(policy, "Routing policy is required");
        this.upstreams = Objects.requireNonNull(upstreams, "Upstream directory is required");
    }

    public List<ResolvedGatewayRoute> routesFor(GatewayAudience audience) {
        return policy.routesFor(audience).stream().map(this::resolve).toList();
    }

    private ResolvedGatewayRoute resolve(GatewayRoute route) {
        UpstreamOrigin origin = upstreams.originFor(route.service());
        return new ResolvedGatewayRoute(route, origin.destinationFor(route.transport()));
    }
}
