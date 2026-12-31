package ua.obs.gateway.web.limit;

import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * Token buckets per client address, in the memory of this instance: several gateways allow the sum of their limits.
 * A bucket holds one minute of requests, so a short burst passes and a steady flood is cut to the configured rate.
 */
public final class RequestLimiter {
    private static final long MINUTE = TimeUnit.MINUTES.toNanos(1);
    private static final long CLEANUP_INTERVAL = TimeUnit.SECONDS.toNanos(1);
    private static final String OVERFLOW = "overflow";
    private final Map<RequestGroup, Integer> perMinute;
    private final int maxClients;
    private final LongSupplier nanos;
    private final Map<Key, Bucket> buckets = new ConcurrentHashMap<>();
    private final AtomicLong lastCleanup;

    public RequestLimiter(Map<RequestGroup, Integer> perMinute, int maxClients, LongSupplier nanos) {
        this.perMinute = new EnumMap<>(perMinute);
        for (RequestGroup group : RequestGroup.values()) {
            Integer limit = this.perMinute.get(group);
            if (limit == null || limit < 1) {
                throw new IllegalArgumentException("A positive request limit is required for " + group);
            }
        }
        if (maxClients < 1) {
            throw new IllegalArgumentException("At least one client must be tracked");
        }
        this.maxClients = maxClients;
        this.nanos = nanos;
        lastCleanup = new AtomicLong(nanos.getAsLong() - CLEANUP_INTERVAL);
    }

    /** Zero when the request may pass, otherwise the seconds until the next one may. */
    public long retryAfterSeconds(RequestGroup group, String client) {
        long now = nanos.getAsLong();
        int limit = perMinute.get(group);
        Key key = new Key(group, client);
        if (!buckets.containsKey(key) && buckets.size() >= maxClients) {
            forgetIdle(now);
            // Memory stays bounded when an attacker keeps changing addresses: newcomers then share one bucket.
            if (buckets.size() >= maxClients) {
                key = new Key(group, OVERFLOW);
            }
        }
        double interval = (double) MINUTE / limit;
        Bucket[] before = new Bucket[1];
        buckets.compute(key, (ignored, bucket) -> {
            double tokens = bucket == null ? limit : Math.min(limit, bucket.tokens() + (now - bucket.at()) / interval);
            before[0] = new Bucket(tokens, now);
            return new Bucket(tokens >= 1 ? tokens - 1 : tokens, now);
        });
        double available = before[0].tokens();
        return available >= 1 ? 0 : Math.max(1, (long) Math.ceil((1 - available) * interval / TimeUnit.SECONDS.toNanos(1)));
    }

    int trackedClients() {
        return buckets.size();
    }

    /** After a quiet minute a bucket is full again and holds nothing worth keeping. */
    private void forgetIdle(long now) {
        long last = lastCleanup.get();
        if (now - last >= CLEANUP_INTERVAL && lastCleanup.compareAndSet(last, now)) {
            buckets.values().removeIf(bucket -> now - bucket.at() >= MINUTE);
        }
    }

    private record Key(RequestGroup group, String client) { }

    private record Bucket(double tokens, long at) { }
}
