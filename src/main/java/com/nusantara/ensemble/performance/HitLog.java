package com.nusantara.ensemble.performance;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/** Notes of a performance in progress. */
@Component
public class HitLog {
    private final StringRedisTemplate redis;
    private final JsonMapper mapper;

    public HitLog(StringRedisTemplate redis, JsonMapper mapper) {
        this.redis = redis;
        this.mapper = mapper;
    }

    public void add(UUID performance, Hit hit) {
        redis.opsForList().rightPush(key(performance), mapper.writeValueAsString(hit));
        redis.expire(key(performance), Duration.ofHours(3));
    }

    public List<Hit> all(UUID performance) {
        return redis.opsForList().range(key(performance), 0, -1).stream().map(json -> mapper.readValue(json, Hit.class)).toList();
    }

    private static String key(UUID performance) {
        return "hits:" + performance;
    }
}
