package com.nusantara.ensemble.live;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.PatternTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;

/**
 * Delivers messages to everyone in a room, whichever server they are on. A message goes to Redis,
 * every server receives it, and each passes it to its own connections.
 */
@Component
public class RoomChannel {
    private static final String PREFIX = "room-events:";
    private final Map<String, Map<String, Connection>> rooms = new ConcurrentHashMap<>();
    private final StringRedisTemplate redis;
    private final JsonMapper mapper;

    public RoomChannel(StringRedisTemplate redis, JsonMapper mapper, MeterRegistry metrics) {
        this.redis = redis;
        this.mapper = mapper;
        metrics.gauge("ensemble.connections", rooms, all -> all.values().stream().mapToInt(Map::size).sum());
        metrics.gauge("ensemble.rooms.local", rooms, Map::size);
    }

    public void publish(String room, Object message) {
        redis.convertAndSend(PREFIX + room, mapper.writeValueAsString(message));
    }

    void add(Connection connection) {
        rooms.compute(connection.room, (code, members) -> {
            Map<String, Connection> all = members == null ? new ConcurrentHashMap<>() : members;
            all.put(connection.id(), connection);
            return all;
        });
    }

    void remove(Connection connection) {
        rooms.computeIfPresent(connection.room, (code, members) -> {
            members.remove(connection.id());
            return members.isEmpty() ? null : members;
        });
    }

    Set<String> localRooms() {
        return Set.copyOf(rooms.keySet());
    }

    Collection<Connection> connections(String room) {
        return rooms.getOrDefault(room, Map.of()).values();
    }

    private void deliver(String channel, String message) {
        connections(channel.substring(PREFIX.length())).forEach(connection -> connection.send(message));
    }

    @Configuration
    static class Subscription {
        @Bean
        RedisMessageListenerContainer roomEvents(RedisConnectionFactory connections, RoomChannel channel) {
            var container = new RedisMessageListenerContainer();
            container.setConnectionFactory(connections);
            // One thread keeps messages in order. It only fills queues, so it never waits on a player.
            container.setTaskExecutor(Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("room-events").factory()));
            container.addMessageListener((message, pattern) -> channel.deliver(
                    new String(message.getChannel(), StandardCharsets.UTF_8),
                    new String(message.getBody(), StandardCharsets.UTF_8)), new PatternTopic(PREFIX + "*"));
            return container;
        }
    }
}
