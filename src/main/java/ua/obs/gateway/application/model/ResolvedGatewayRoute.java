package ua.obs.gateway.application.model;

import java.net.URI;
import java.util.Objects;
import ua.obs.gateway.domain.model.GatewayRoute;

public record ResolvedGatewayRoute(GatewayRoute route, URI destination) {
    public ResolvedGatewayRoute {
        Objects.requireNonNull(route, "Route is required");
        Objects.requireNonNull(destination, "Route destination is required");
    }
}
