package com.nusantara.ensemble.store;

import com.nusantara.ensemble.performance.Performances;
import com.nusantara.ensemble.song.Song;
import com.nusantara.ensemble.song.SongLibrary;
import org.springframework.context.annotation.Profile;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

/** Finished performances, kept so they can be replayed and shared. */
@Repository
@Profile("!standalone")
class JdbcPerformances implements Performances {
    private final JdbcClient jdbc;
    private final JdbcTemplate batch;
    private final JsonMapper mapper;
    private final SongLibrary library;

    public JdbcPerformances(JdbcClient jdbc, JdbcTemplate batch, JsonMapper mapper, SongLibrary library) {
        this.jdbc = jdbc;
        this.batch = batch;
        this.mapper = mapper;
        this.library = library;
    }

    @Override
    @Transactional
    public void save(Saved performance) {
        int inserted = jdbc.sql("""
                        insert into performance (id, song_id, bpm, rounds, started_at, score, song)
                        values (:id, :songId, :bpm, :rounds, :started, :score, cast(:song as jsonb)) on conflict (id) do nothing""")
                .param("id", performance.id()).param("songId", performance.song().id()).param("bpm", performance.song().bpm())
                .param("rounds", performance.song().rounds()).param("started", performance.startedAt().atOffset(ZoneOffset.UTC))
                .param("score", performance.score()).param("song", mapper.writeValueAsString(performance.song())).update();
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

    @Override
    @Transactional(readOnly = true)
    public Optional<Saved> find(UUID id) {
        List<String> players = jdbc.sql("select name from performance_player where performance_id = ? order by position")
                .param(id).query(String.class).list();
        List<Saved.Note> hits = jdbc.sql("select round, part, at_ms from performance_hit where performance_id = ? order by sequence")
                .param(id).query((row, n) -> new Saved.Note(row.getInt(1), row.getString(2), row.getInt(3))).list();
        return jdbc.sql("select song_id, song, started_at, score from performance where id = ?").param(id)
                .query((row, n) -> new Saved(id, song(row.getString(1), row.getString(2)),
                        row.getTimestamp(3).toInstant(), row.getInt(4), players, hits)).optional();
    }

    private Song song(String id, String json) {
        return json == null ? library.get(id) : mapper.readValue(json, Song.class);
    }
}
