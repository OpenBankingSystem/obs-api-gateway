package ua.obs.gateway.domain.model;

import java.util.List;
import java.util.Objects;

/** Immutable publication rule; the transport adapter decides how to match these paths. */
public record GatewayRoute(String id, BackendService service, List<String> paths, RouteTransport transport) {
    public GatewayRoute {
        Objects.requireNonNull(id, "Route id is required");
        Objects.requireNonNull(service, "Backend service is required");
        Objects.requireNonNull(transport, "Route transport is required");
        paths = List.copyOf(paths);
        if (!id.matches("[a-z][a-z0-9-]*") || paths.isEmpty()) {
            throw new IllegalArgumentException("A route requires a valid id and at least one path");
        }
        for (String path : paths) {
            if (!path.startsWith("/") || path.contains("?") || path.contains("#")) {
                throw new IllegalArgumentException("Route paths must be absolute path patterns without query or fragment");
            }
        }
    }
}
