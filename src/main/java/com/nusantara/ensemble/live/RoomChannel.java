package com.nusantara.ensemble.live;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Delivers messages to everyone in a room, whichever server they are on. Every server hears every
 * message and passes it to its own connections.
 */
@Component
public class RoomChannel {
    private final Map<String, Map<String, Connection>> rooms = new ConcurrentHashMap<>();
    private final EventBus bus;
    private final JsonMapper mapper;

    public RoomChannel(EventBus bus, JsonMapper mapper, MeterRegistry metrics) {
        this.bus = bus;
        this.mapper = mapper;
        bus.subscribe((room, message) -> rooms.getOrDefault(room, Map.of()).values().forEach(connection -> connection.send(message)));
        metrics.gauge("ensemble.connections", rooms, all -> all.values().stream().mapToInt(Map::size).sum());
        metrics.gauge("ensemble.rooms.local", rooms, Map::size);
    }

    public void publish(String room, Object message) {
        bus.publish(room, mapper.writeValueAsString(message));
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
}
