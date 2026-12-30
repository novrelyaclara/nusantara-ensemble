package com.nusantara.ensemble.live;

import com.nusantara.ensemble.EnsembleProperties;
import com.nusantara.ensemble.room.RoomException;
import com.nusantara.ensemble.song.Instrument;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Translates between WebSocket messages and {@link RoomService}. The path is /live/ROOMCODE. */
@Component
public class LiveHandler extends TextWebSocketHandler {
    private static final Logger log = LoggerFactory.getLogger(LiveHandler.class);
    private static final int MAX_NAME = 20;

    private final Map<String, Connection> connections = new ConcurrentHashMap<>();
    private final RoomService service;
    private final RoomChannel channel;
    private final SharedClock clock;
    private final JsonMapper mapper;
    private volatile boolean stopping;

    public LiveHandler(RoomService service, RoomChannel channel, SharedClock clock, JsonMapper mapper) {
        this.service = service;
        this.channel = channel;
        this.clock = clock;
        this.mapper = mapper;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        String path = session.getUri().getPath();
        connections.put(session.getId(), new Connection(session, path.substring(path.lastIndexOf('/') + 1)));
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage text) {
        long received = clock.now();
        Connection connection = connections.get(session.getId());
        if (connection == null) {
            return;
        }
        try {
            JsonNode message = mapper.readTree(text.getPayload());
            String type = message.path("type").asString("");
            if (type.equals("ping")) {
                ping(connection, message, received);
            } else if (type.equals("join")) {
                join(connection, message);
            } else if (connection.playerId != null) {
                switch (type) {
                    case "hit" -> {
                        if (connection.allowTap(received)) {
                            service.play(connection.room, connection.playerId, message.path("part").asString(""),
                                    message.path("round").asInt(-1), message.path("at").asInt(Integer.MIN_VALUE));
                        }
                    }
                    case "start" -> service.start(connection.room, connection.playerId);
                    case "choose" -> service.choose(connection.room, connection.playerId, message.path("songId").asString(""));
                    case "leave" -> service.leave(connection.room, connection.playerId, connection.id());
                    default -> log.debug("Ignored message of type '{}'", type);
                }
            }
        } catch (RoomException e) {
            send(connection, Map.of("type", "problem", "message", e.getMessage()));
        } catch (JacksonException e) {
            log.debug("Ignored malformed message: {}", e.getOriginalMessage());
        } catch (RuntimeException e) {
            log.error("Failed to handle a message in room {}", connection.room, e);
            send(connection, Map.of("type", "problem", "message", "Something went wrong on the server. Try again."));
        }
    }

    /** Answers with the shared time, which the player's app uses to line up its clock. */
    private void ping(Connection connection, JsonNode message, long received) {
        send(connection, Map.of("type", "pong", "sent", message.path("sent").asDouble(0), "time", received));
        if (connection.playerId != null && !service.heartbeat(connection.room, connection.playerId)) {
            send(connection, Map.of("type", "rejoin"));
        }
    }

    private void join(Connection connection, JsonNode message) {
        String name = cleanName(message.path("name").asString(""));
        // Listen first, so no change can slip by between joining and listening.
        channel.add(connection);
        RoomService.Joined joined;
        try {
            joined = service.join(connection.room, connection.id(), name, instrument(message.path("wish").asString("")),
                    message.path("playerId").asString(""), message.path("secret").asString(""));
        } catch (RuntimeException e) {
            channel.remove(connection);
            throw e;
        }
        connection.playerId = joined.player().id();
        Map<String, Object> reply = new LinkedHashMap<>();
        reply.put("type", "joined");
        reply.put("playerId", joined.player().id());
        reply.put("secret", joined.player().secret());
        reply.put("room", RoomView.of(joined.room()));
        reply.put("hits", joined.recentHits());
        send(connection, reply);
        if (!connection.session.isOpen()) {
            departed(connection); // They vanished while joining, after the close event had passed.
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Connection connection = connections.remove(session.getId());
        if (connection != null) {
            connection.close(status);
            departed(connection);
        }
    }

    private void departed(Connection connection) {
        channel.remove(connection);
        // When this server is shutting down its players reconnect elsewhere at once. Keep their parts for them.
        if (connection.playerId != null && !stopping) {
            try {
                service.leave(connection.room, connection.playerId, connection.id());
            } catch (RoomException e) {
                log.debug("Room {} was already gone", connection.room);
            }
        }
    }

    @EventListener(ContextClosedEvent.class)
    void stop() {
        stopping = true;
        List.copyOf(connections.values()).forEach(c -> c.close(CloseStatus.SERVICE_RESTARTED));
    }

    private void send(Connection connection, Object message) {
        connection.send(mapper.writeValueAsString(message));
    }

    static String cleanName(String raw) {
        String name = raw.replaceAll("[\\p{Cntrl}\\p{Cf}]", "").strip().replaceAll("\\s+", " ");
        if (name.isEmpty()) {
            throw new RoomException("Enter a name so others know who is playing.");
        }
        return name.codePointCount(0, name.length()) <= MAX_NAME ? name : name.substring(0, name.offsetByCodePoints(0, MAX_NAME)).strip();
    }

    private static Instrument instrument(String name) {
        for (Instrument instrument : Instrument.values()) {
            if (instrument.name().equalsIgnoreCase(name)) {
                return instrument;
            }
        }
        return null;
    }

    @Configuration
    @EnableWebSocket
    static class Endpoint implements WebSocketConfigurer {
        private final LiveHandler handler;
        private final EnsembleProperties properties;

        Endpoint(LiveHandler handler, EnsembleProperties properties) {
            this.handler = handler;
            this.properties = properties;
        }

        @Override
        public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
            registry.addHandler(handler, "/live/{code}").setAllowedOriginPatterns(properties.allowedOrigins().toArray(String[]::new));
        }
    }
}
