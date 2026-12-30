package com.nusantara.ensemble.song;

import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/** Songs in {@code resources/songs}. A broken file stops the server from starting, not a performance. */
@Component
public class SongLibrary {
    public static final String FIRST_SONG = "pagi-di-pasar";
    private final Map<String, Song> songs = new TreeMap<>();

    public SongLibrary(JsonMapper mapper) throws IOException {
        for (Resource file : new PathMatchingResourcePatternResolver().getResources("classpath:songs/*.json")) {
            try (var input = file.getInputStream()) {
                Song song = mapper.readValue(input, Song.class);
                songs.put(song.id(), song);
            }
        }
        get(FIRST_SONG);
    }

    public List<Song> all() {
        return List.copyOf(songs.values());
    }

    public Optional<Song> find(String id) {
        return Optional.ofNullable(songs.get(id));
    }

    public Song get(String id) {
        return find(id).orElseThrow(() -> new IllegalArgumentException("No song called " + id));
    }
}
