package com.nusantara.ensemble.store.memory;

import com.nusantara.ensemble.live.EventBus;
import com.nusantara.ensemble.live.Presence;
import com.nusantara.ensemble.live.RateLimit;
import com.nusantara.ensemble.live.SharedClock;
import com.nusantara.ensemble.performance.Hit;
import com.nusantara.ensemble.performance.HitLog;
import com.nusantara.ensemble.performance.Performances;
import com.nusantara.ensemble.room.Room;
import com.nusantara.ensemble.room.RoomException;
import com.nusantara.ensemble.room.RoomStore;
import com.nusantara.ensemble.song.Song;
import com.nusantara.ensemble.song.SongShelf;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/**
 * Everything in this server's own memory, for running a single server without Redis or a database.
 * That's enough for free hosting. A restart ends the rooms, and recordings last a day.
 */
@Configuration
@Profile("standalone")
class StandaloneStorage {
    private static final Duration ROOM = Duration.ofHours(3);
    private static final Duration DAY = Duration.ofDays(1);

    @Bean
    SharedClock clock() {
        // Immune to the machine's clock being corrected in the middle of a song.
        long offset = System.currentTimeMillis() - System.nanoTime() / 1_000_000;
        return () -> System.nanoTime() / 1_000_000 + offset;
    }

    @Bean
    EventBus events() {
        List<BiConsumer<String, String>> listeners = new CopyOnWriteArrayList<>();
        return new EventBus() {
            @Override
            public void publish(String room, String message) {
                listeners.forEach(listener -> listener.accept(room, message));
            }

            @Override
            public void subscribe(BiConsumer<String, String> listener) {
                listeners.add(listener);
            }
        };
    }

    @Bean
    RoomStore rooms() {
        Expiring<String, Room> rooms = new Expiring<>(ROOM, 5_000);
        return new RoomStore() {
            @Override
            public boolean create(Room room) {
                return rooms.compute(room.code(), taken -> taken == null ? room : taken) == room;
            }

            @Override
            public Optional<Room> find(String code) {
                return Optional.ofNullable(rooms.get(code));
            }

            @Override
            public Update update(String code, UnaryOperator<Room> change) {
                boolean[] changed = new boolean[1];
                Room room = rooms.compute(code, before -> {
                    if (before == null) {
                        throw new RoomException("This room doesn't exist or has expired.");
                    }
                    Room after = change.apply(before);
                    changed[0] = after != before;
                    return changed[0] ? after.atVersion(before.version() + 1) : before;
                });
                return new Update(room, changed[0]);
            }
        };
    }

    @Bean
    Presence presence() {
        Expiring<String, Map<String, Long>> rooms = new Expiring<>(ROOM, 5_000);
        return new Presence() {
            @Override
            public void arrive(String room, String player, long now) {
                rooms.compute(room, seen -> {
                    Map<String, Long> all = seen == null ? new ConcurrentHashMap<>() : seen;
                    all.put(player, now);
                    return all;
                });
            }

            @Override
            public boolean refresh(String room, String player, long now) {
                Map<String, Long> seen = rooms.get(room);
                return seen != null && seen.computeIfPresent(player, (p, before) -> now) != null;
            }

            @Override
            public void depart(String room, String player) {
                Map<String, Long> seen = rooms.get(room);
                if (seen != null) {
                    seen.remove(player);
                }
            }

            @Override
            public Set<String> silentSince(String room, long time) {
                Map<String, Long> seen = rooms.get(room);
                return seen == null ? Set.of() : seen.entrySet().stream().filter(e -> e.getValue() <= time).map(Map.Entry::getKey).collect(Collectors.toSet());
            }
        };
    }

    @Bean
    HitLog hits() {
        Expiring<UUID, List<Hit>> performances = new Expiring<>(ROOM, 5_000);
        return new HitLog() {
            @Override
            public void add(UUID performance, Hit hit) {
                performances.compute(performance, hits -> hits == null ? new CopyOnWriteArrayList<>() : hits).add(hit);
            }

            @Override
            public List<Hit> all(UUID performance) {
                List<Hit> hits = performances.get(performance);
                return hits == null ? List.of() : List.copyOf(hits);
            }
        };
    }

    @Bean
    Performances performances() {
        Expiring<UUID, Performances.Saved> saved = new Expiring<>(DAY, 2_000);
        return new Performances() {
            @Override
            public void save(Saved performance) {
                saved.put(performance.id(), performance);
            }

            @Override
            public Optional<Saved> find(UUID id) {
                return Optional.ofNullable(saved.get(id));
            }
        };
    }

    @Bean
    SongShelf songShelf() {
        Expiring<String, Song> songs = new Expiring<>(DAY, 2_000);
        return new SongShelf() {
            @Override
            public void put(Song song) {
                songs.put(song.id(), song);
            }

            @Override
            public Optional<Song> find(String id) {
                return Optional.ofNullable(songs.get(id));
            }
        };
    }

    @Bean
    RateLimit limits(SharedClock clock) {
        Expiring<String, Integer> counts = new Expiring<>(Duration.ofMinutes(2), 100_000);
        return (key, perMinute) -> counts.compute(key + ":" + clock.now() / 60_000, count -> count == null ? 1 : count + 1) <= perMinute;
    }
}
