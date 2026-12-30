package com.nusantara.ensemble.store.redis;

import com.nusantara.ensemble.live.Presence;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Set;

/** When each player was last heard from. Shared, so a crashed server's players can be noticed by the others. */
@Component
@Profile("!standalone")
class RedisPresence implements Presence {
    private static final RedisScript<Long> REFRESH = RedisScript.of("""
            if not redis.call('ZSCORE', KEYS[1], ARGV[1]) then return 0 end
            redis.call('ZADD', KEYS[1], ARGV[2], ARGV[1])
            return 1
            """, Long.class);

    private final StringRedisTemplate redis;

    public RedisPresence(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public void arrive(String room, String player, long now) {
        redis.opsForZSet().add(key(room), player, now);
        redis.expire(key(room), Duration.ofHours(3));
    }

    @Override
    public boolean refresh(String room, String player, long now) {
        return redis.execute(REFRESH, List.of(key(room)), player, Long.toString(now)) == 1;
    }

    @Override
    public void depart(String room, String player) {
        redis.opsForZSet().remove(key(room), player);
    }

    @Override
    public Set<String> silentSince(String room, long time) {
        return redis.opsForZSet().rangeByScore(key(room), 0, time);
    }

    private static String key(String room) {
        return "presence:" + room;
    }
}
