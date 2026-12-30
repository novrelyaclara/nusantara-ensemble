package com.nusantara.ensemble.performance;

import com.nusantara.ensemble.song.Song;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

/** Scores the group, never a single person: how much of the song did the ensemble play together? */
public final class Scoring {
    static final int TOLERANCE_MS = 200;

    private Scoring() {
    }

    /** Percentage of each round's notes that somebody played in time. */
    public static List<Integer> rounds(Song song, List<Hit> hits) {
        return IntStream.range(0, song.rounds()).mapToObj(round -> {
            int expected = 0;
            int played = 0;
            for (var track : song.tracks().entrySet()) {
                List<Integer> times = new ArrayList<>(hits.stream()
                        .filter(h -> h.round() == round && h.part().equals(track.getKey())).map(Hit::at).sorted().toList());
                for (double[] note : track.getValue().stream().sorted((a, b) -> Double.compare(a[0], b[0])).toList()) {
                    expected++;
                    double due = note[0] * song.msPerBeat();
                    // Both lists are in order, so the earliest hit in reach is the right one to use up.
                    var match = times.stream().filter(t -> Math.abs(t - due) <= TOLERANCE_MS).findFirst();
                    if (match.isPresent()) {
                        played++;
                        times.remove(match.get());
                    }
                }
            }
            return Math.round(100f * played / expected);
        }).toList();
    }

    public static int overall(List<Integer> rounds) {
        return (int) Math.round(rounds.stream().mapToInt(Integer::intValue).average().orElse(0));
    }
}
