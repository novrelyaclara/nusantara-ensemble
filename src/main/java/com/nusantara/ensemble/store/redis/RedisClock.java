package com.nusantara.ensemble.store.redis;

import com.nusantara.ensemble.live.SharedClock;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * One clock for every server. Players in the same room may be connected to different servers whose
 * own clocks disagree, so all of them follow the Redis clock.
 */
@Component
@Profile("!standalone")
class RedisClock implements SharedClock {
    private final StringRedisTemplate redis;
    private volatile long offsetMicros;

    public RedisClock(StringRedisTemplate redis) {
        this.redis = redis;
        synchronize();
    }

    @Override
    public long now() {
        return (localMicros() + offsetMicros) / 1000;
    }

    @Scheduled(fixedDelay = 10_000, initialDelay = 10_000)
    void synchronize() {
        long best = Long.MAX_VALUE;
        long offset = 0;
        for (int i = 0; i < 5; i++) {
            long sent = localMicros();
            Long remote = redis.execute((RedisCallback<Long>) RedisClock::readTime);
            long received = localMicros();
            // The quickest round trip has the least room for error.
            if (received - sent < best) {
                best = received - sent;
                offset = remote - (sent + received) / 2;
            }
        }
        offsetMicros = offset;
    }

    private static Long readTime(RedisConnection connection) {
        return connection.serverCommands().time(TimeUnit.MICROSECONDS);
    }

    private static long localMicros() {
        var now = java.time.Instant.now();
        return now.getEpochSecond() * 1_000_000 + now.getNano() / 1000;
    }
}
