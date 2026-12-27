package ua.obs.gateway.infrastructure.config;

import java.net.URI;
import java.util.EnumMap;
import java.util.Map;
import ua.obs.gateway.application.port.UpstreamDirectory;
import ua.obs.gateway.domain.model.BackendService;
import ua.obs.gateway.domain.model.UpstreamOrigin;

/** Configuration adapter implementing the application port. */
public final class ConfiguredUpstreamDirectory implements UpstreamDirectory {
    private final Map<BackendService, UpstreamOrigin> origins;

    public ConfiguredUpstreamDirectory(GatewayProperties properties) {
        Map<BackendService, UpstreamOrigin> configured = new EnumMap<>(BackendService.class);
        for (BackendService service : BackendService.values()) {
            URI uri = properties.upstreams().get(service.key());
            if (uri != null) {
                configured.put(service, new UpstreamOrigin(uri));
            }
        }
        origins = Map.copyOf(configured);
    }

    @Override
    public UpstreamOrigin originFor(BackendService service) {
        UpstreamOrigin origin = origins.get(service);
        if (origin == null) {
            throw new IllegalArgumentException("Missing gateway.upstreams." + service.key());
        }
        return origin;
    }
}
