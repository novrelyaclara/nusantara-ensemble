package com.nusantara.ensemble.performance;

import com.nusantara.ensemble.song.Instrument;
import com.nusantara.ensemble.song.Song;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ScoringTest {
    /** Four notes, half a second apart, for two rounds. */
    private final Song song = new Song("t", "T", "", 4, 1, 120, 2, List.of(new Song.Part("gong", Instrument.GONG, null)),
            Map.of("gong", List.of(new double[]{0, 1}, new double[]{1, 1}, new double[]{2, 1}, new double[]{3, 1})));

    private static Hit hit(int round, int at) {
        return new Hit("p", "gong", round, at);
    }

    @Test
    void countsNotesPlayedInTimeByAnyone() {
        assertThat(Scoring.rounds(song, List.of(hit(0, -80), hit(0, 640), hit(0, 1000), hit(1, 0)))).containsExactly(75, 25);
    }

    @Test
    void oneTapCannotCountTwiceAndExtraTapsAddNothing() {
        assertThat(Scoring.rounds(song, List.of(hit(0, 250)))).containsExactly(0, 0);
        assertThat(Scoring.rounds(song, List.of(hit(0, 0), hit(0, 10), hit(0, 20)))).containsExactly(25, 0);
    }

    @Test
    void silenceScoresZero() {
        assertThat(Scoring.overall(Scoring.rounds(song, List.of()))).isZero();
    }
}
