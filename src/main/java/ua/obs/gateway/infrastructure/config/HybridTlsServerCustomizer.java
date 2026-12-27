package ua.obs.gateway.infrastructure.config;

import io.netty.handler.ssl.JdkSslContext;
import io.netty.handler.ssl.SslContext;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLParameters;
import org.springframework.boot.reactor.netty.NettyServerCustomizer;
import org.springframework.boot.reactor.netty.SslServerCustomizer;
import org.springframework.boot.ssl.SslBundle;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.boot.web.server.Ssl;
import org.springframework.boot.web.server.autoconfigure.ServerProperties;
import org.springframework.stereotype.Component;
import reactor.netty.http.server.HttpServer;
import reactor.netty.tcp.SslProvider;

/** Restrict the public listener without changing any outbound client JVM defaults. */
@Component
final class HybridTlsServerCustomizer implements NettyServerCustomizer {
    private static final String GROUP = "X25519MLKEM768";
    private final ServerProperties properties;
    private final SslBundles bundles;

    HybridTlsServerCustomizer(ServerProperties properties, SslBundles bundles) {
        this.properties = properties;
        this.bundles = bundles;
    }

    @Override
    public HttpServer apply(HttpServer server) {
        if (!server.configuration().isSecure()) {
            return server;
        }
        Ssl ssl = properties.getSsl();
        SslContext context = server.configuration().sslProvider().getSslContext();
        // Boot resolves a fresh provider for each SNI lookup. Configure the selected provider
        // itself, including replacement bundles, before Netty starts the handshake.
        Map<String, SslProvider> providers = new ConcurrentHashMap<>();
        providers.put("", hybrid(context));
        if (ssl.getBundle() != null) {
            bundles.addBundleUpdateHandler(ssl.getBundle(), bundle -> providers.put("", provider(bundle)));
        }
        for (Ssl.ServerNameSslBundle named : ssl.getServerNameBundles()) {
            providers.put(named.serverName(), provider(bundles.getBundle(named.bundle())));
            bundles.addBundleUpdateHandler(named.bundle(), bundle -> providers.put(named.serverName(), provider(bundle)));
        }
        return server.secure(spec -> spec.sslContext(context).setSniAsyncMappings((name, promise) ->
                promise.setSuccess(providers.getOrDefault(name == null ? "" : name, providers.get("")))));
    }

    private SslProvider provider(SslBundle bundle) {
        SslServerCustomizer boot = new SslServerCustomizer(properties.getHttp2(),
                properties.getSsl().getClientAuth(), bundle, Map.of());
        return hybrid(boot.apply(HttpServer.create()).configuration().sslProvider().getSslContext());
    }

    private static SslProvider hybrid(SslContext context) {
        if (!(context instanceof JdkSslContext jdk)
                || !"SunJSSE".equals(jdk.context().getProvider().getName())
                || Arrays.stream(jdk.context().getDefaultSSLParameters().getNamedGroups())
                        .noneMatch(GROUP::equalsIgnoreCase)) {
            throw new IllegalStateException("Gateway requires SunJSSE with " + GROUP + " enabled (JDK 25.0.5+)");
        }
        return SslProvider.builder().sslContext(context).handlerConfigurator(handler -> {
            SSLEngine engine = handler.engine();
            SSLParameters parameters = engine.getSSLParameters();
            parameters.setProtocols(new String[]{"TLSv1.3"});
            parameters.setNamedGroups(new String[]{GROUP});
            engine.setSSLParameters(parameters);
        }).build();
    }
}
