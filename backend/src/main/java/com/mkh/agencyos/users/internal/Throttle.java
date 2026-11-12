package com.mkh.agencyos.users.internal;

import com.mkh.agencyos.common.error.ApiException;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.Bucket;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * In-process rate limits for sensitive endpoints (P-18: no Redis in V1, one app instance).
 * Account lockout itself is stored in the database so it survives restarts.
 */
@Component
public class Throttle {

    private final Map<String, Bucket> buckets = Collections.synchronizedMap(new LinkedHashMap<>(1024, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Bucket> eldest) { return size() > 20_000; }
    });

    /** Throws 429 when {@code key} exceeded {@code perMinute} requests in the last minute. */
    public void check(String key, int perMinute) {
        Bucket bucket = buckets.computeIfAbsent(key + ":" + perMinute, k -> Bucket.builder()
                .addLimit(Bandwidth.builder().capacity(perMinute).refillGreedy(perMinute, Duration.ofMinutes(1)).build())
                .build());
        if (!bucket.tryConsume(1)) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "Too many attempts. Wait a minute and try again.");
        }
    }
}
