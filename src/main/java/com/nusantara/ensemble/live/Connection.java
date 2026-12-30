package com.nusantara.ensemble.live;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

/**
 * One player's live connection to this server. Messages wait in a queue and a virtual thread sends
 * them, so one slow phone never delays anyone else. If the queue fills up, the connection is closed
 * and the player's app reconnects.
 */
final class Connection {
    private static final Logger log = LoggerFactory.getLogger(Connection.class);
    private static final int MAX_TAPS_PER_SECOND = 30;

    final WebSocketSession session;
    final String room;
    volatile String playerId;
    private final BlockingQueue<String> outbox = new ArrayBlockingQueue<>(1_000);
    private final Thread sender;
    private long tapWindow;
    private int taps;

    Connection(WebSocketSession session, String room) {
        this.session = session;
        this.room = room;
        this.sender = Thread.ofVirtual().name("sender-" + session.getId()).start(this::drain);
    }

    String id() {
        return session.getId();
    }

    void send(String message) {
        if (!outbox.offer(message)) {
            close(new CloseStatus(4000, "Too slow"));
        }
    }

    /** Called only from this connection's own message thread. */
    boolean allowTap(long now) {
        long window = now / 1000;
        if (window != tapWindow) {
            tapWindow = window;
            taps = 0;
        }
        return ++taps <= MAX_TAPS_PER_SECOND;
    }

    void close(CloseStatus status) {
        sender.interrupt();
        try {
            session.close(status);
        } catch (IOException e) {
            log.debug("Connection {} was already gone: {}", id(), e.toString());
        }
    }

    private void drain() {
        try {
            while (session.isOpen()) {
                session.sendMessage(new TextMessage(outbox.take()));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException | IllegalStateException e) {
            log.debug("Connection {} stopped receiving: {}", id(), e.toString());
            close(CloseStatus.SESSION_NOT_RELIABLE);
        }
    }
}
