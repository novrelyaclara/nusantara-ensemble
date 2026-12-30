package com.nusantara.ensemble.live;

import java.util.function.BiConsumer;

/** Carries messages for a room to every server that has players in it. */
public interface EventBus {
    void publish(String room, String message);

    /** @param listener receives room and message. It must return quickly. */
    void subscribe(BiConsumer<String, String> listener);
}
