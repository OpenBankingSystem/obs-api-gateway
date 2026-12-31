package ua.obs.gateway.web.network;

import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Finds the client address at this edge. X-Forwarded-For counts only when the direct socket peer is a configured
 * proxy, which must append the peer it observed. The chain is walked from the right and stops at the first
 * untrusted hop, so a prefix supplied by the client is never believed.
 */
public final class ClientAddressResolver {
    static final int MAX_HEADER_LENGTH = 8_192;
    static final int MAX_FORWARDED_HOPS = 32;
    private static final Logger LOG = LoggerFactory.getLogger(ClientAddressResolver.class);
    private final List<IpCidr> trustedProxies;
    private final AtomicBoolean warned = new AtomicBoolean();

    public ClientAddressResolver(List<String> trustedProxyCidrs) {
        trustedProxies = trustedProxyCidrs.stream().map(IpCidr::parse).toList();
    }

    /** Without trusted proxies the observed socket peer is the client, whatever the headers say. */
    public String resolve(InetSocketAddress peer, List<String> forwardedFor) {
        if (peer == null || peer.getAddress() == null) {
            throw new InvalidClientIpException("The socket peer has no numeric address");
        }
        String observed = peer.getAddress().getHostAddress();
        int zone = observed.indexOf('%');
        NumericIp current = NumericIp.parse(zone < 0 ? observed : observed.substring(0, zone));
        if (!isTrusted(current)) {
            if (!forwardedFor.isEmpty() && warned.compareAndSet(false, true)) {
                LOG.warn("X-Forwarded-For arrived from a peer outside GATEWAY_TRUSTED_PROXY_CIDRS and is ignored. "
                        + "If this is your own proxy, all its customers share one address in rate limits");
            }
            return current.canonical();
        }
        List<NumericIp> forwarded = chain(forwardedFor);
        for (int i = forwarded.size() - 1; i >= 0 && isTrusted(current); i--) {
            current = forwarded.get(i);
        }
        return current.canonical();
    }

    /** The key of per-address limits for an address returned by {@link #resolve}. */
    public static String rateSubject(String clientAddress) {
        return NumericIp.parse(clientAddress).rateSubject();
    }

    private boolean isTrusted(NumericIp address) {
        return trustedProxies.stream().anyMatch(cidr -> cidr.contains(address));
    }

    private static List<NumericIp> chain(List<String> headers) {
        List<NumericIp> parsed = new ArrayList<>();
        int totalLength = 0;
        for (String header : headers) {
            totalLength += header.length();
            if (totalLength > MAX_HEADER_LENGTH) {
                throw new InvalidClientIpException("Forwarded IP chain is too large");
            }
            for (String address : header.split(",", -1)) {
                if (parsed.size() >= MAX_FORWARDED_HOPS) {
                    throw new InvalidClientIpException("Too many forwarded IP hops");
                }
                parsed.add(NumericIp.parse(address.trim()));
            }
        }
        if (parsed.isEmpty()) {
            throw new InvalidClientIpException("Trusted proxy must provide X-Forwarded-For");
        }
        return parsed;
    }
}
