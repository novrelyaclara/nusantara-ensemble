package com.nusantara.ensemble.live;

import com.nusantara.ensemble.EnsembleProperties;
import com.nusantara.ensemble.performance.Hit;
import com.nusantara.ensemble.performance.HitLog;
import com.nusantara.ensemble.performance.Performances;
import com.nusantara.ensemble.performance.Performances.Saved;
import com.nusantara.ensemble.performance.Scoring;
import com.nusantara.ensemble.room.Player;
import com.nusantara.ensemble.room.Room;
import com.nusantara.ensemble.room.RoomException;
import com.nusantara.ensemble.room.RoomStore;
import com.nusantara.ensemble.song.Instrument;
import com.nusantara.ensemble.song.Song;
import com.nusantara.ensemble.song.SongLibrary;
import com.nusantara.ensemble.song.Songs;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.function.UnaryOperator;

/** Everything that can happen in a room, on whichever server it happens. */
@Service
public class RoomService {
    private static final Logger log = LoggerFactory.getLogger(RoomService.class);
    /** Letters and digits that can't be mistaken for each other when read aloud. */
    private static final String CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private static final int EARLY_OR_LATE_MS = 300;

    private final RoomStore rooms;
    private final Songs songs;
    private final RoomChannel channel;
    private final Presence presence;
    private final HitLog hits;
    private final Performances performances;
    private final SharedClock clock;
    private final long silenceMs;
    private final SecureRandom random = new SecureRandom();
    private final Timer handover;
    private final Counter notes;
    private final DistributionSummary noteAge;

    public RoomService(RoomStore rooms, Songs songs, RoomChannel channel, Presence presence, HitLog hits,
                       Performances performances, SharedClock clock, EnsembleProperties properties, MeterRegistry metrics) {
        this.rooms = rooms;
        this.songs = songs;
        this.channel = channel;
        this.presence = presence;
        this.hits = hits;
        this.performances = performances;
        this.clock = clock;
        this.silenceMs = properties.silenceMs();
        this.handover = Timer.builder("ensemble.handover").description("Time to hand a leaving player's parts to others")
                .publishPercentileHistogram().register(metrics);
        this.notes = Counter.builder("ensemble.notes").description("Notes played").register(metrics);
        this.noteAge = DistributionSummary.builder("ensemble.note.age").baseUnit("milliseconds")
                .description("Delay between playing a note and the server receiving it").publishPercentileHistogram()
                .minimumExpectedValue(1.0).maximumExpectedValue(5_000.0).register(metrics);
    }

    public record Joined(Player player, Room room, List<Hit> recentHits) {
    }

    public Room create() {
        return create(SongLibrary.FIRST_SONG);
    }

    public Room create(String songId) {
        Song song = songs.find(songId).orElseThrow(() -> new RoomException("That song isn't available any more. Upload it again."));
        while (true) {
            Room room = Room.open(randomCode(), song);
            if (rooms.create(room)) {
                return room;
            }
        }
    }

    /** Join, or come back after a dropped connection when id and secret match. */
    public Joined join(String code, String connection, String name, Instrument wish, String id, String secret) {
        Player fresh = new Player(randomHex(8), name, randomHex(16), connection, wish);
        Player[] joined = new Player[1];
        Room room = change(code, current -> {
            joined[0] = returning(current, id, secret, connection, fresh);
            return current.join(joined[0], songOf(current));
        });
        presence.arrive(code, joined[0].id(), clock.now());
        return new Joined(joined[0], room, recentHits(room));
    }

    private static Player returning(Room room, String id, String secret, String connection, Player fresh) {
        return java.util.stream.Stream.concat(room.players().stream(), room.away().stream())
                .filter(p -> p.id().equals(id) && p.secret().equals(secret)).findFirst()
                .map(p -> new Player(p.id(), fresh.name(), p.secret(), connection, fresh.wish())).orElse(fresh);
    }

    /** @param connection null when the player went silent rather than disconnecting */
    public void leave(String code, String playerId, String connection) {
        handover.record(() -> {
            Room room = change(code, current -> current.leave(playerId, connection, songOf(current)));
            if (room.find(playerId) == null) {
                presence.depart(code, playerId);
            }
        });
    }

    public void choose(String code, String playerId, String songId) {
        Song song = songs.find(songId).orElseThrow(() -> new RoomException("That song isn't available."));
        change(code, room -> room.choose(playerId, song));
    }

    public void start(String code, String playerId) {
        change(code, room -> room.start(playerId, clock.now()));
    }

    /** False if the player has been given up on and must join again. */
    public boolean heartbeat(String code, String playerId) {
        return presence.refresh(code, playerId, clock.now());
    }

    public void play(String code, String playerId, String part, int round, int at) {
        Room room = rooms.find(code).orElse(null);
        if (room == null || room.phase() != Room.Phase.PLAYING) {
            return; // The last taps often arrive just after the end.
        }
        Song song = songOf(room);
        if (!room.parts().getOrDefault(part, List.of()).contains(playerId)
                || round < 0 || round >= song.rounds() || at < -EARLY_OR_LATE_MS || at > song.roundMs() + EARLY_OR_LATE_MS) {
            return; // For example a tap on a part that was handed over a moment ago.
        }
        long age = clock.now() - (room.performance().startAt() + round * song.roundMs() + at);
        if (age < -EARLY_OR_LATE_MS || age > song.roundMs()) {
            return; // Not possible for an honest clock, or too late for anyone to hear it.
        }
        Hit hit = new Hit(playerId, part, round, at);
        hits.add(room.performance().id(), hit);
        channel.publish(code, new HitMessage("hit", hit));
        notes.increment();
        noteAge.record(Math.max(0, age));
    }

    public record HitMessage(String type, Hit hit) {
    }

    /** Looks after rooms that have someone connected here. Every server does this, so none is essential. */
    @Scheduled(fixedDelay = 500)
    void tend() {
        for (String code : channel.localRooms()) {
            try {
                for (String silent : presence.silentSince(code, clock.now() - silenceMs)) {
                    log.info("Room {}: player {} went silent, handing over their parts", code, silent);
                    leave(code, silent, null);
                }
                rooms.find(code).filter(room -> room.phase() == Room.Phase.PLAYING
                        && clock.now() >= room.endsAt(songOf(room))).ifPresent(this::finish);
            } catch (RoomException e) {
                log.debug("Room {} is gone: {}", code, e.getMessage());
            } catch (RuntimeException e) {
                log.error("Could not tend room {}", code, e); // The next room still gets its turn.
            }
        }
    }

    private void finish(Room room) {
        Song song = songOf(room);
        var performance = room.performance();
        List<Hit> played = hits.all(performance.id());
        List<Integer> roundScores = Scoring.rounds(song, played);
        int score = Scoring.overall(roundScores);
        // Save first: if this server dies in between, another one repeats both steps harmlessly.
        performances.save(new Saved(performance.id(), song, Instant.ofEpochMilli(performance.startAt()),
                score, room.players().stream().map(Player::name).toList(),
                played.stream().map(h -> new Saved.Note(h.round(), h.part(), h.at())).toList()));
        change(room.code(), current -> current.finish(performance.id(), score, roundScores));
    }

    private Room change(String code, UnaryOperator<Room> change) {
        RoomStore.Update update = rooms.update(code, change);
        if (update.changed()) {
            channel.publish(code, RoomView.of(update.room()));
        }
        return update.room();
    }

    /** The round now sounding is the one played before, so a latecomer needs both. */
    private List<Hit> recentHits(Room room) {
        if (room.phase() != Room.Phase.PLAYING) {
            return List.of();
        }
        long round = Math.floorDiv(clock.now() - room.performance().startAt(), songOf(room).roundMs());
        return hits.all(room.performance().id()).stream().filter(hit -> hit.round() >= round - 1).toList();
    }

    private Song songOf(Room room) {
        return songs.find(room.songId()).orElseThrow(() -> new RoomException("The song of this room has expired. Choose another one."));
    }

    private String randomCode() {
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < 5; i++) {
            code.append(CODE_ALPHABET.charAt(random.nextInt(CODE_ALPHABET.length())));
        }
        return code.toString();
    }

    private String randomHex(int bytes) {
        byte[] data = new byte[bytes];
        random.nextBytes(data);
        return HexFormat.of().formatHex(data);
    }
}
