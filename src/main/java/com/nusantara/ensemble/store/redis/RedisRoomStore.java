package com.nusantara.ensemble.store.redis;

import com.nusantara.ensemble.room.RoomStore;
import org.springframework.context.annotation.Profile;
import com.nusantara.ensemble.room.Room;
import com.nusantara.ensemble.room.RoomException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.UnaryOperator;

/**
 * Rooms live in Redis so that any server can handle any player.
 *
 * <p>Two servers may change the same room at once. Each save says which version it was based on,
 * and Redis refuses it if the room has moved on. The loser reads again and retries, so no change
 * is lost and no locks are held.
 */
@Component
@Profile("!standalone")
class RedisRoomStore implements RoomStore {
    private static final Duration LIFETIME = Duration.ofHours(3);
    private static final int MAX_ATTEMPTS = 200;
    private static final RedisScript<Long> SAVE_IF_UNCHANGED = RedisScript.of("""
            if (redis.call('HGET', KEYS[1], 'version') or 'none') ~= ARGV[1] then return 0 end
            redis.call('HSET', KEYS[1], 'version', ARGV[2], 'room', ARGV[3])
            redis.call('PEXPIRE', KEYS[1], ARGV[4])
            return 1
            """, Long.class);

    private final StringRedisTemplate redis;
    private final JsonMapper mapper;

    public RedisRoomStore(StringRedisTemplate redis, JsonMapper mapper) {
        this.redis = redis;
        this.mapper = mapper;
    }

    @Override
    public boolean create(Room room) {
        return save("none", room);
    }

    @Override
    public Optional<Room> find(String code) {
        Object json = redis.opsForHash().get(key(code), "room");
        return Optional.ofNullable(json).map(value -> mapper.readValue((String) value, Room.class));
    }

    @Override
    public Update update(String code, UnaryOperator<Room> change) {
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            Room before = find(code).orElseThrow(() -> new RoomException("This room doesn't exist or has expired."));
            Room after = change.apply(before);
            if (after == before) {
                return new Update(before, false);
            }
            Room next = after.atVersion(before.version() + 1);
            if (save(Long.toString(before.version()), next)) {
                return new Update(next, true);
            }
            pause(attempt);
        }
        throw new IllegalStateException("Room " + code + " is too busy to update");
    }

    private boolean save(String expectedVersion, Room room) {
        Long saved = redis.execute(SAVE_IF_UNCHANGED, List.of(key(room.code())), expectedVersion,
                Long.toString(room.version()), mapper.writeValueAsString(room), Long.toString(LIFETIME.toMillis()));
        return saved == 1;
    }

    /** Random, growing waits stop competing servers from colliding again and again. */
    private static void pause(int attempt) {
        try {
            Thread.sleep(ThreadLocalRandom.current().nextLong(1, Math.min(4L + 2L * attempt, 40)));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while updating a room", e);
        }
    }

    private static String key(String code) {
        return "room:" + code;
    }
}
