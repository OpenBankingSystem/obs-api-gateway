package ua.obs.gateway.infrastructure.config;

import java.net.URI;
import java.util.List;
import java.util.Map;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.annotation.Validated;
import ua.obs.gateway.domain.model.GatewayAudience;
import ua.obs.gateway.domain.model.UpstreamOrigin;

@Validated
@ConfigurationProperties("gateway")
public record GatewayProperties(@NotNull GatewayAudience audience, @NotNull DataSize maxRequestSize,
                                @NotNull Cors cors, @NotNull Map<String, URI> upstreams) {
    public GatewayProperties {
        if (maxRequestSize != null && (maxRequestSize.toBytes() <= 0 || maxRequestSize.toBytes() > Integer.MAX_VALUE)) {
            throw new IllegalArgumentException("gateway.max-request-size must be between 1B and 2GB");
        }
        if (upstreams != null) {
            upstreams.forEach((name, uri) -> validateOrigin(name, uri));
            upstreams = Map.copyOf(upstreams);
        }
    }

    private static void validateOrigin(String name, URI uri) {
        try {
            new UpstreamOrigin(uri);
        } catch (IllegalArgumentException | NullPointerException invalidOrigin) {
            throw new IllegalArgumentException("gateway.upstreams." + name + " must be an HTTP(S) origin without credentials",
                    invalidOrigin);
        }
    }

    public record Cors(List<String> allowedOrigins) {
        public Cors {
            allowedOrigins = allowedOrigins == null ? List.of() : allowedOrigins.stream().filter(origin -> !origin.isBlank()).toList();
            for (String origin : allowedOrigins) {
                URI uri = URI.create(origin);
                if (!("http".equals(uri.getScheme()) || "https".equals(uri.getScheme())) || uri.getHost() == null
                        || uri.getUserInfo() != null || !uri.getPath().isEmpty() || uri.getQuery() != null || uri.getFragment() != null) {
                    throw new IllegalArgumentException("gateway.cors.allowed-origins must contain exact HTTP(S) origins");
                }
            }
        }
    }
}
