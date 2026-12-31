package ua.obs.gateway.infrastructure.config;

import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import ua.obs.gateway.application.port.UpstreamDirectory;
import ua.obs.gateway.application.service.GatewayRoutingService;
import ua.obs.gateway.domain.service.GatewayRoutingPolicy;
import ua.obs.gateway.web.filter.RequestBodyLimitFilter;
import ua.obs.gateway.web.filter.RequestRateFilter;
import ua.obs.gateway.web.limit.RequestGroup;
import ua.obs.gateway.web.limit.RequestLimiter;
import ua.obs.gateway.web.network.ClientAddressResolver;

@Configuration(proxyBeanMethods = false)
public class GatewayConfiguration {
    @Bean
    ClientAddressResolver clientAddressResolver(GatewayProperties properties) {
        return new ClientAddressResolver(properties.trustedProxyCidrs());
    }

    @Bean
    RequestRateFilter requestRateFilter(GatewayProperties properties) {
        GatewayProperties.RateLimits limits = properties.rateLimits();
        return new RequestRateFilter(new RequestLimiter(Map.of(RequestGroup.GENERAL, limits.general(),
                RequestGroup.SIGN_IN, limits.signIn(), RequestGroup.MERCHANT, limits.merchant()), limits.maxClients(), System::nanoTime));
    }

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
