package ua.obs.gateway.infrastructure.config;

import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.cors.reactive.CorsWebFilter;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;
import ua.obs.gateway.web.filter.EdgeRequestFilter;

@Configuration(proxyBeanMethods = false)
public class CorsConfiguration {
    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE + 20)
    CorsWebFilter gatewayCors(GatewayProperties properties) {
        org.springframework.web.cors.CorsConfiguration cors = new org.springframework.web.cors.CorsConfiguration();
        cors.setAllowedOrigins(properties.cors().allowedOrigins());
        cors.setAllowCredentials(true);
        cors.setAllowedMethods(List.of("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept", "X-XSRF-TOKEN",
                "X-CSRF-TOKEN", "Idempotency-Key", EdgeRequestFilter.REQUEST_ID));
        cors.setExposedHeaders(List.of(EdgeRequestFilter.REQUEST_ID, "Location", "Content-Disposition", "Retry-After"));
        cors.setMaxAge(600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        org.springframework.web.cors.CorsConfiguration metadata = new org.springframework.web.cors.CorsConfiguration(cors);
        metadata.setAllowedMethods(List.of("GET", "HEAD", "DELETE"));
        source.registerCorsConfiguration("/api/v1/stored-cards/**", metadata);
        source.registerCorsConfiguration("/**", cors);
        return new CorsWebFilter(source);
    }
}
