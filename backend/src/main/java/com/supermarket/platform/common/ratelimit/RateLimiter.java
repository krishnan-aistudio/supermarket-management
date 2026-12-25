package com.supermarket.platform.common.ratelimit;

import com.supermarket.platform.common.error.ApiException;
import java.time.Duration;
import java.util.List;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/** Fixed-window counters in Redis, shared by every instance of the API. */
@Component
public class RateLimiter {

    /** Returns the milliseconds to wait, or 0 when the attempt is within the limit. */
    private static final RedisScript<Long> COUNT = new DefaultRedisScript<>("""
            local count = redis.call('INCR', KEYS[1])
            if count == 1 then redis.call('PEXPIRE', KEYS[1], ARGV[2]) end
            if count > tonumber(ARGV[1]) then return redis.call('PTTL', KEYS[1]) end
            return 0
            """, Long.class);

    private final StringRedisTemplate redis;

    RateLimiter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** Counts one attempt, and rejects the request with 429 when it goes over {@code limit}. */
    public void check(String key, int limit, Duration window) {
        Long waitMillis = redis.execute(COUNT, List.of("rate:" + key),
                String.valueOf(limit), String.valueOf(window.toMillis()));
        if (waitMillis != null && waitMillis > 0) {
            throw ApiException.tooManyRequests(Duration.ofMillis(waitMillis));
        }
    }
}
