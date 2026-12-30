package com.nusantara.ensemble.live;

import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/** A player for tests, connected over a real WebSocket. */
class TestPlayer extends TextWebSocketHandler {
    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    final List<JsonNode> received = new CopyOnWriteArrayList<>();
    volatile JsonNode room;
    volatile boolean closed;
    private WebSocketSession session;
    String id;
    String secret;

    static TestPlayer connect(int port, String code) throws Exception {
        TestPlayer player = new TestPlayer();
        player.session = new StandardWebSocketClient().execute(player, "ws://localhost:" + port + "/live/" + code).get(10, TimeUnit.SECONDS);
        return player;
    }

    static TestPlayer join(int port, String code, String name) throws Exception {
        TestPlayer player = connect(port, code);
        player.send(Map.of("type", "join", "name", name));
        player.awaitJoined();
        return player;
    }

    void awaitJoined() throws InterruptedException {
        JsonNode joined = await(m -> m.path("type").asString("").equals("joined"));
        id = joined.path("playerId").asString("");
        secret = joined.path("secret").asString("");
    }

    synchronized void send(Map<String, ?> message) throws Exception {
        session.sendMessage(new TextMessage(MAPPER.writeValueAsString(message)));
    }

    void sendRaw(String text) throws Exception {
        session.sendMessage(new TextMessage(text));
    }

    void close() throws Exception {
        session.close();
    }

    JsonNode await(Predicate<JsonNode> wanted) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (System.nanoTime() < deadline) {
            for (JsonNode message : received) {
                if (wanted.test(message)) {
                    return message;
                }
            }
            Thread.sleep(10);
        }
        throw new AssertionError("Never arrived. Received: " + received);
    }

    void awaitRoom(Predicate<JsonNode> wanted) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (room == null || !wanted.test(room)) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("The room never got there: " + room);
            }
            Thread.sleep(5);
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage text) {
        JsonNode message = MAPPER.readTree(text.getPayload());
        JsonNode update = message.path("type").asString("").equals("joined") ? message.path("room") : message;
        if (update.path("type").asString("").equals("room") && (room == null || update.path("version").asLong() > room.path("version").asLong())) {
            room = update;
        }
        received.add(message);
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        closed = true;
    }
}
