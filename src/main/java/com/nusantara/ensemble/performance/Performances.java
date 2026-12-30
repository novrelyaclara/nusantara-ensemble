package com.nusantara.ensemble.performance;

import com.nusantara.ensemble.song.Song;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Finished performances, kept so they can be replayed and shared. */
public interface Performances {
    /** @param song a copy, so the recording still plays when the song is changed or gone */
    record Saved(UUID id, Song song, Instant startedAt, int score, List<String> players, List<Note> hits) {
        /** A hit without the internal id of who played it. */
        public record Note(int round, String part, int at) {
        }
    }

    /** Safe to call more than once: several servers may notice the end of a song together. */
    void save(Saved performance);

    Optional<Saved> find(UUID id);
}
