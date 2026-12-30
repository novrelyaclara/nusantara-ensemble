package com.nusantara.ensemble.store.redis;

import com.nusantara.ensemble.live.EventBus;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.PatternTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;

@Component
@Profile("!standalone")
class RedisEventBus implements EventBus {
    private static final String PREFIX = "room-events:";
    private final StringRedisTemplate redis;
    private final List<BiConsumer<String, String>> listeners = new CopyOnWriteArrayList<>();

    RedisEventBus(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public void publish(String room, String message) {
        redis.convertAndSend(PREFIX + room, message);
    }

    @Override
    public void subscribe(BiConsumer<String, String> listener) {
        listeners.add(listener);
    }

    @Configuration
    @Profile("!standalone")
    static class Subscription {
        @Bean
        RedisMessageListenerContainer roomEvents(RedisConnectionFactory connections, RedisEventBus bus) {
            var container = new RedisMessageListenerContainer();
            container.setConnectionFactory(connections);
            // One thread keeps messages in order. It only fills queues, so it never waits on a player.
            container.setTaskExecutor(Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("room-events").factory()));
            container.addMessageListener((message, pattern) -> {
                String room = new String(message.getChannel(), StandardCharsets.UTF_8).substring(PREFIX.length());
                String body = new String(message.getBody(), StandardCharsets.UTF_8);
                bus.listeners.forEach(listener -> listener.accept(room, body));
            }, new PatternTopic(PREFIX + "*"));
            return container;
        }
    }
}
