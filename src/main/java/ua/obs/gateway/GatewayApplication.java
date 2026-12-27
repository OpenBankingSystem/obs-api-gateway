package ua.obs.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import ua.obs.gateway.infrastructure.config.GatewayProperties;
import ua.obs.tls.HybridTls;

@SpringBootApplication
@EnableConfigurationProperties(GatewayProperties.class)
public class GatewayApplication {
    public static void main(String[] args) {
        HybridTls.require();
        SpringApplication.run(GatewayApplication.class, args);
    }
}
