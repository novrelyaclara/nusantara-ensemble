package com.nusantara.ensemble.store.redis;

import com.nusantara.ensemble.song.Song;
import com.nusantara.ensemble.song.SongShelf;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.Optional;

@Component
@Profile("!standalone")
class RedisSongShelf implements SongShelf {
    private static final Duration LIFETIME = Duration.ofDays(1);
    private final StringRedisTemplate redis;
    private final JsonMapper mapper;

    RedisSongShelf(StringRedisTemplate redis, JsonMapper mapper) {
        this.redis = redis;
        this.mapper = mapper;
    }

    @Override
    public void put(Song song) {
        redis.opsForValue().set("song:" + song.id(), mapper.writeValueAsString(song), LIFETIME);
    }

    @Override
    public Optional<Song> find(String id) {
        return Optional.ofNullable(redis.opsForValue().getAndExpire("song:" + id, LIFETIME)).map(json -> mapper.readValue(json, Song.class));
    }
}
