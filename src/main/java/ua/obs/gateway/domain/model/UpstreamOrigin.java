package ua.obs.gateway.domain.model;

import java.net.URI;
import java.util.Objects;

/** A backend origin cannot contain credentials or change the published request path. */
public record UpstreamOrigin(URI uri) {
    public UpstreamOrigin {
        Objects.requireNonNull(uri, "Upstream origin is required");
        if (!("http".equals(uri.getScheme()) || "https".equals(uri.getScheme())) || uri.getHost() == null
                || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null
                || !(uri.getPath().isEmpty() || "/".equals(uri.getPath()))) {
            throw new IllegalArgumentException("Upstream must be an HTTP(S) origin without credentials, query or fragment");
        }
    }

    public URI destinationFor(RouteTransport transport) {
        Objects.requireNonNull(transport, "Route transport is required");
        return switch (transport) {
            case HTTP -> uri;
            case WEBSOCKET -> URI.create(("https".equals(uri.getScheme()) ? "wss" : "ws")
                    + "://" + uri.getRawAuthority());
        };
    }
}
