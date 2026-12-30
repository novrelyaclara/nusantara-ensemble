package com.nusantara.ensemble.performance;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

/** Finished performances, kept so they can be replayed and shared. */
@Repository
public class PerformanceRepository {
    private final JdbcClient jdbc;
    private final JdbcTemplate batch;

    public PerformanceRepository(JdbcClient jdbc, JdbcTemplate batch) {
        this.jdbc = jdbc;
        this.batch = batch;
    }

    public record Saved(UUID id, String songId, int bpm, int rounds, Instant startedAt, int score, List<String> players, List<Note> hits) {
        /** A hit without the internal id of who played it. */
        public record Note(int round, String part, int at) {
        }
    }

    /** Safe to call more than once: several servers may notice the end of a song together. */
    @Transactional
    public void save(Saved performance) {
        int inserted = jdbc.sql("""
                        insert into performance (id, song_id, bpm, rounds, started_at, score)
                        values (:id, :song, :bpm, :rounds, :started, :score) on conflict (id) do nothing""")
                .param("id", performance.id()).param("song", performance.songId()).param("bpm", performance.bpm())
                .param("rounds", performance.rounds()).param("started", performance.startedAt().atOffset(ZoneOffset.UTC))
                .param("score", performance.score()).update();
        if (inserted == 0) {
            return;
        }
        List<String> players = performance.players();
        batch.batchUpdate("insert into performance_player (performance_id, position, name) values (?, ?, ?)",
                IntStream.range(0, players.size()).mapToObj(i -> new Object[]{performance.id(), i, players.get(i)}).toList());
        List<Saved.Note> hits = performance.hits();
        batch.batchUpdate("insert into performance_hit (performance_id, sequence, round, part, at_ms) values (?, ?, ?, ?, ?)",
                IntStream.range(0, hits.size()).mapToObj(i -> new Object[]{performance.id(), i, hits.get(i).round(), hits.get(i).part(), hits.get(i).at()}).toList());
    }

    @Transactional(readOnly = true)
    public Optional<Saved> find(UUID id) {
        List<String> players = jdbc.sql("select name from performance_player where performance_id = ? order by position")
                .param(id).query(String.class).list();
        List<Saved.Note> hits = jdbc.sql("select round, part, at_ms from performance_hit where performance_id = ? order by sequence")
                .param(id).query((row, n) -> new Saved.Note(row.getInt(1), row.getString(2), row.getInt(3))).list();
        return jdbc.sql("select song_id, bpm, rounds, started_at, score from performance where id = ?").param(id)
                .query((row, n) -> new Saved(id, row.getString(1), row.getInt(2), row.getInt(3),
                        row.getTimestamp(4).toInstant(), row.getInt(5), players, hits)).optional();
    }
}
