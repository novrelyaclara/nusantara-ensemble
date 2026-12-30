package com.nusantara.ensemble.store.memory;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;

/** A map that forgets entries nobody has touched for a while, and never holds more than its limit. */
final class Expiring<K, V> {
    private record Entry<V>(V value, long expires) {
    }

    private final Map<K, Entry<V>> entries = new ConcurrentHashMap<>();
    private final long lifetime;
    private final int limit;

    Expiring(Duration lifetime, int limit) {
        this.lifetime = lifetime.toNanos();
        this.limit = limit;
    }

    V get(K key) {
        Entry<V> entry = entries.computeIfPresent(key, (k, e) -> alive(e) ? fresh(e.value) : null);
        return entry == null ? null : entry.value;
    }

    /** Runs for one caller at a time per key. Null removes the entry. */
    V compute(K key, UnaryOperator<V> change) {
        if (entries.size() >= limit && !entries.containsKey(key)) {
            entries.values().removeIf(e -> !alive(e));
            if (entries.size() >= limit) {
                throw new IllegalStateException("Too much is going on at once. Try again later.");
            }
        }
        Entry<V> entry = entries.compute(key, (k, e) -> {
            V value = change.apply(e != null && alive(e) ? e.value : null);
            return value == null ? null : fresh(value);
        });
        return entry == null ? null : entry.value;
    }

    void put(K key, V value) {
        compute(key, old -> value);
    }

    private Entry<V> fresh(V value) {
        return new Entry<>(value, System.nanoTime() + lifetime);
    }

    private static boolean alive(Entry<?> entry) {
        return entry.expires - System.nanoTime() > 0;
    }
}
