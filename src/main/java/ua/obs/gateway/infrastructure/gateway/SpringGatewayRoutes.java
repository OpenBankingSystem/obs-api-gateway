package ua.obs.gateway.infrastructure.gateway;

import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.cloud.gateway.route.builder.RouteLocatorBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;
import ua.obs.gateway.application.model.ResolvedGatewayRoute;
import ua.obs.gateway.application.service.GatewayRoutingService;
import ua.obs.gateway.domain.model.GatewayRoute;
import ua.obs.gateway.domain.model.RouteTransport;
import ua.obs.gateway.domain.service.GatewayRoutingPolicy;
import ua.obs.gateway.infrastructure.config.GatewayProperties;
import ua.obs.gateway.web.filter.EdgeRequestFilter;

/** Translates the resolved publication policy into Spring Cloud Gateway predicates. */
@Configuration(proxyBeanMethods = false)
public class SpringGatewayRoutes {
    private static final PathPattern STORED_CARD_ITEM = PathPatternParser.defaultInstance
            .parse("/api/v1/stored-cards/{token}");

    @Bean
    RouteLocator obsRoutes(RouteLocatorBuilder builder, GatewayRoutingService routing, GatewayProperties properties) {
        RouteLocatorBuilder.Builder routes = builder.routes();
        for (ResolvedGatewayRoute resolved : routing.routesFor(properties.audience())) {
            GatewayRoute route = resolved.route();
            String[] paths = route.paths().toArray(String[]::new);
            if (route.equals(GatewayRoutingPolicy.CLIENT_JWKS)) {
                routes.route(route.id(), predicate -> predicate
                        .predicate(exchange -> route.paths().contains(exchange.getRequest().getURI().getRawPath()))
                        .and().method(HttpMethod.GET)
                        .filters(filters -> filters.removeRequestHeader(HttpHeaders.AUTHORIZATION)
                                .removeRequestHeader(HttpHeaders.COOKIE)
                                .removeRequestHeader("X-XSRF-TOKEN")
                                .removeResponseHeader(HttpHeaders.SET_COOKIE)
                                .filter((exchange, chain) -> {
                                    exchange.getAttributes().put(EdgeRequestFilter.PUBLIC_JWKS, true);
                                    return chain.filter(exchange);
                                }))
                        .uri(resolved.destination()));
            } else if (route.equals(GatewayRoutingPolicy.STORED_CARD_METADATA)) {
                // A shared gateway never accepts PAN enrollment, including in local profiles.
                routes.route(route.id(), predicate -> predicate.path(paths).and().predicate(exchange -> {
                            HttpMethod method = exchange.getRequest().getMethod();
                            return method == HttpMethod.GET || method == HttpMethod.HEAD
                                    || (method == HttpMethod.DELETE && STORED_CARD_ITEM.matches(exchange.getRequest().getPath()));
                        })
                        .uri(resolved.destination()));
            } else if (route.transport() == RouteTransport.WEBSOCKET) {
                routes.route(route.id(), predicate -> predicate.path(paths).and().method(HttpMethod.GET).and()
                        .header("Upgrade", "(?i)websocket").uri(resolved.destination()));
            } else {
                routes.route(route.id(), predicate -> predicate.path(paths).uri(resolved.destination()));
            }
        }
        return routes.build();
    }
}
