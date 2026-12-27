package ua.obs.gateway.infrastructure.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import ua.obs.gateway.application.port.UpstreamDirectory;
import ua.obs.gateway.application.service.GatewayRoutingService;
import ua.obs.gateway.domain.service.GatewayRoutingPolicy;
import ua.obs.gateway.web.filter.RequestBodyLimitFilter;

@Configuration(proxyBeanMethods = false)
public class GatewayConfiguration {
    @Bean
    RequestBodyLimitFilter requestBodyLimitFilter(GatewayProperties properties) {
        return new RequestBodyLimitFilter(Math.toIntExact(properties.maxRequestSize().toBytes()));
    }

    @Bean
    GatewayRoutingPolicy gatewayRoutingPolicy() {
        return new GatewayRoutingPolicy();
    }

    @Bean
    UpstreamDirectory upstreamDirectory(GatewayProperties properties) {
        return new ConfiguredUpstreamDirectory(properties);
    }

    @Bean
    GatewayRoutingService gatewayRoutingService(GatewayRoutingPolicy policy, UpstreamDirectory upstreams) {
        return new GatewayRoutingService(policy, upstreams);
    }
}
