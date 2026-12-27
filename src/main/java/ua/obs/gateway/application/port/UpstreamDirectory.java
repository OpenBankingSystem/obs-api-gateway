package ua.obs.gateway.application.port;

import ua.obs.gateway.domain.model.BackendService;
import ua.obs.gateway.domain.model.UpstreamOrigin;

/** Outbound port for configured backend addresses; a deployment adapter supplies the values. */
public interface UpstreamDirectory {
    UpstreamOrigin originFor(BackendService service);
}
