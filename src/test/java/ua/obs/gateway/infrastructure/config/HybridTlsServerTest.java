package ua.obs.gateway.infrastructure.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.Arrays;
import java.util.Base64;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManagerFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import ua.obs.gateway.GatewayApplication;

class HybridTlsServerTest {
    @Test
    void defaultListenerRequiresHybridTlsOrRefusesToStart(@TempDir Path directory) throws Exception {
        Path store = directory.resolve("ephemeral.p12");
        Process keytool = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "keytool").toString(),
                "-genkeypair", "-keystore", store.toString(), "-storetype", "PKCS12", "-storepass", "fixture",
                "-alias", "server", "-keyalg", "EC", "-groupname", "secp384r1", "-dname", "CN=localhost",
                "-ext", "SAN=IP:127.0.0.1", "-validity", "1").inheritIO().start();
        assertThat(keytool.waitFor(15, TimeUnit.SECONDS)).isTrue();
        assertThat(keytool.exitValue()).isZero();
        KeyStore keys = KeyStore.getInstance(store.toFile(), "fixture".toCharArray());
        Path cert = pem(directory, "CERTIFICATE", keys.getCertificate("server").getEncoded());
        Path key = pem(directory, "PRIVATE KEY", keys.getKey("server", "fixture".toCharArray()).getEncoded());
        String[] options = {"--server.port=0", "--management.server.port=0", "--server.address=127.0.0.1",
                "--GATEWAY_TLS_CERTIFICATE=" + cert, "--GATEWAY_TLS_PRIVATE_KEY=" + key};
        SpringApplicationBuilder application = new SpringApplicationBuilder(GatewayApplication.class);
        if (Arrays.stream(SSLContext.getDefault().getDefaultSSLParameters().getNamedGroups())
                .noneMatch("X25519MLKEM768"::equalsIgnoreCase)) {
            assertThatThrownBy(() -> application.run(options))
                    .hasRootCauseMessage("Gateway requires SunJSSE with X25519MLKEM768 enabled (JDK 25.0.5+)");
            return;
        }
        TrustManagerFactory trust = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        trust.init(keys);
        SSLContext client = SSLContext.getInstance("TLS");
        client.init(null, trust.getTrustManagers(), null);
        try (ConfigurableApplicationContext context = application.run(options)) {
            int port = context.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
            assertThat(connect(client, port, "TLSv1.3", "X25519MLKEM768")).isEqualTo("TLSv1.3");
            assertThatThrownBy(() -> connect(client, port, "TLSv1.3", "x25519"))
                    .isInstanceOf(SSLException.class);
            assertThatThrownBy(() -> connect(client, port, "TLSv1.2", "secp384r1"))
                    .isInstanceOf(SSLException.class);
        }
    }

    private static String connect(SSLContext context, int port, String protocol, String group) throws Exception {
        try (SSLSocket socket = (SSLSocket) context.getSocketFactory().createSocket("127.0.0.1", port)) {
            socket.setSoTimeout(5000);
            SSLParameters parameters = socket.getSSLParameters();
            parameters.setEndpointIdentificationAlgorithm("HTTPS");
            parameters.setProtocols(new String[]{protocol});
            parameters.setNamedGroups(new String[]{group});
            socket.setSSLParameters(parameters);
            socket.startHandshake();
            return socket.getSession().getProtocol();
        }
    }

    private static Path pem(Path directory, String type, byte[] der) throws Exception {
        return Files.writeString(directory.resolve(type.replace(' ', '-') + ".pem"),
                "-----BEGIN " + type + "-----\n" + Base64.getMimeEncoder().encodeToString(der)
                        + "\n-----END " + type + "-----\n");
    }
}
