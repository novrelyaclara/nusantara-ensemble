package com.nusantara.ensemble.room;

import com.nusantara.ensemble.song.Song;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Everything the servers know about a room. Immutable: each change returns a new room, which
 * {@link RoomStore} saves only if nobody else changed it first.
 *
 * @param players  people present, in the order they joined
 * @param away     people who dropped out and may come back
 * @param parts    who plays each part
 * @param performance the current or last performance, or null before the first one
 */
public record Room(String code, long version, String songId, Phase phase, String hostId, List<Player> players,
                   List<Player> away, Map<String, List<String>> parts, Performance performance) {
    public static final int MAX_PLAYERS = 40;
    private static final int COUNTDOWN_MS = 5_000;

    public enum Phase {LOBBY, PLAYING, FINISHED}

    /** @param startAt when beat one of round one sounds, in shared server time */
    public record Performance(UUID id, long startAt, int score, List<Integer> roundScores) {
    }

    public static Room open(String code, Song song) {
        return new Room(code, 0, song.id(), Phase.LOBBY, null, List.of(), List.of(), Map.of(), null);
    }

    public Room join(Player player, Song song) {
        if (find(player.id()) != null) {
            return with(players.stream().map(p -> p.id().equals(player.id()) ? p.on(player.connection()) : p).toList(), away, parts);
        }
        if (players.size() >= MAX_PLAYERS) {
            throw new RoomException("This room is full (" + MAX_PLAYERS + " players).");
        }
        List<Player> present = new ArrayList<>(players);
        present.add(player);
        return with(present, away.stream().filter(p -> !p.id().equals(player.id())).toList(),
                phase == Phase.LOBBY ? arranged(present, song) : PartAssigner.forPlayers(song, present).join(parts, player.id()));
    }

    /** @param connection leave only if this connection still speaks for the player; null to always leave */
    public Room leave(String playerId, String connection, Song song) {
        Player player = find(playerId);
        if (player == null || (connection != null && !connection.equals(player.connection()))) {
            return this;
        }
        List<Player> present = players.stream().filter(p -> p != player).toList();
        List<Player> gone = new ArrayList<>(away);
        gone.add(player);
        // Keep the list bounded. The oldest ones are least likely to return.
        List<Player> remembered = gone.subList(Math.max(0, gone.size() - 2 * MAX_PLAYERS), gone.size());
        return with(present, List.copyOf(remembered),
                phase == Phase.LOBBY ? arranged(present, song) : PartAssigner.forPlayers(song, present).leave(parts, playerId));
    }

    public Room choose(String playerId, Song song) {
        requireHost(playerId);
        if (phase == Phase.PLAYING) {
            throw new RoomException("Wait for this song to finish.");
        }
        return new Room(code, version, song.id(), Phase.LOBBY, hostId, players, away, arranged(players, song), performance);
    }

    public Room start(String playerId, long now) {
        requireHost(playerId);
        if (phase == Phase.PLAYING) {
            return this; // A double tap on Start.
        }
        return new Room(code, version, songId, Phase.PLAYING, hostId, players, away, parts,
                new Performance(UUID.randomUUID(), now + COUNTDOWN_MS, 0, List.of()));
    }

    public Room finish(UUID performanceId, int score, List<Integer> roundScores) {
        if (phase != Phase.PLAYING || !performance.id().equals(performanceId)) {
            return this;
        }
        return new Room(code, version, songId, Phase.FINISHED, hostId, players, away, parts,
                new Performance(performanceId, performance.startAt(), score, roundScores));
    }

    public Player find(String playerId) {
        return players.stream().filter(p -> p.id().equals(playerId)).findFirst().orElse(null);
    }

    /** The song's rounds, then one more in which everyone just listens to the last one. */
    public long endsAt(Song song) {
        return performance.startAt() + (song.rounds() + 1) * song.roundMs();
    }

    public Room atVersion(long newVersion) {
        return new Room(code, newVersion, songId, phase, hostId, players, away, parts, performance);
    }

    private Map<String, List<String>> arranged(List<Player> present, Song song) {
        return PartAssigner.forPlayers(song, present).arrange(parts, present.stream().map(Player::id).toList());
    }

    private Room with(List<Player> present, List<Player> gone, Map<String, List<String>> assigned) {
        boolean hostPresent = present.stream().anyMatch(p -> p.id().equals(hostId));
        String host = hostPresent ? hostId : present.isEmpty() ? null : present.getFirst().id();
        return new Room(code, version, songId, phase, host, present, gone, assigned, performance);
    }

    private void requireHost(String playerId) {
        if (!playerId.equals(hostId)) {
            throw new RoomException("Only the host can do that.");
        }
    }
}
