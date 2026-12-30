package com.nusantara.ensemble.store.redis;

import com.nusantara.ensemble.live.RateLimit;
import com.nusantara.ensemble.live.SharedClock;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
@Profile("!standalone")
class RedisRateLimit implements RateLimit {
    private final StringRedisTemplate redis;
    private final SharedClock clock;

    RedisRateLimit(StringRedisTemplate redis, SharedClock clock) {
        this.redis = redis;
        this.clock = clock;
    }

    @Override
    public boolean allow(String key, int perMinute) {
        String window = "limit:" + key + ":" + clock.now() / 60_000;
        long count = redis.opsForValue().increment(window);
        redis.expire(window, Duration.ofMinutes(2));
        return count <= perMinute;
    }
}
