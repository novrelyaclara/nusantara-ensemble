package com.nusantara.ensemble.room;

import com.nusantara.ensemble.song.Instrument;
import com.nusantara.ensemble.song.Song;
import com.nusantara.ensemble.song.SongLibrary;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

class PartAssignerTest {
    private final SongLibrary songs = library();
    private final Song song = songs.get(SongLibrary.FIRST_SONG);
    private final PartAssigner assigner = new PartAssigner(song, Map.of());

    private static SongLibrary library() {
        try {
            return new SongLibrary(JsonMapper.builder().build());
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private Map<String, List<String>> room(int players) {
        Map<String, List<String>> parts = Map.of();
        for (int i = 0; i < players; i++) {
            parts = assigner.join(parts, "p" + i);
        }
        return parts;
    }

    @Test
    void onePlayerGetsEverything() {
        assertThat(PartAssigner.partsOf(room(1), "p0")).hasSize(song.parts().size());
    }

    @Test
    void withAsManyPlayersAsPartsEveryoneHasExactlyOne() {
        assertThat(room(song.parts().size()).values()).allSatisfy(players -> assertThat(players).hasSize(1));
    }

    @Test
    void leavingOnlyMovesTheLeaversParts() {
        var before = room(4);
        var after = assigner.leave(before, "p2");
        before.forEach((part, players) -> {
            if (!players.contains("p2")) {
                assertThat(after.get(part)).isEqualTo(players);
            }
        });
    }

    @Test
    void someoneWhoOnlyDoublesTakesOverAnAbandonedPart() {
        int parts = song.parts().size();
        var before = room(parts + 1);
        String alone = before.values().stream().filter(p -> p.size() == 1).findFirst().orElseThrow().getFirst();
        assertThat(assigner.leave(before, alone).values()).allSatisfy(players -> assertThat(players).hasSize(1));
    }

    @Test
    void beforeTheMusicStartsPartsAreArrangedForPlayability() {
        for (Song each : songs.all()) {
            for (int players = 1; players <= Room.MAX_PLAYERS; players++) {
                List<String> present = java.util.stream.IntStream.range(0, players).mapToObj(i -> "p" + i).toList();
                var subject = new PartAssigner(each, Map.of("p0", Instrument.GONG));
                var parts = subject.arrange(Map.of(), present);
                check(each, parts, present, true);
                assertThat(PartAssigner.partsOf(parts, "p0")).contains("gong");
                assertThat(subject.arrange(parts, present)).as("asking again changes nothing").isEqualTo(parts);
            }
        }
    }

    @Test
    void wishesAreGrantedWhenPossible() {
        var wishing = new PartAssigner(song, Map.of("drummer", Instrument.TIFA, "gonger", Instrument.GONG));
        var parts = wishing.join(wishing.join(wishing.join(Map.of(), "any"), "drummer"), "gonger");
        assertThat(PartAssigner.partsOf(parts, "drummer")).containsAnyOf("dung", "tak");
        assertThat(PartAssigner.partsOf(parts, "gonger")).contains("gong");
    }

    /** Thousands of random arrivals and departures. The song must stay whole after every single one. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void neverLeavesAHole(boolean withWishes) {
        Random random = new Random(42);
        for (int run = 0; run < 200; run++) {
            Song any = songs.all().get(run % songs.all().size());
            Map<String, Instrument> wishes = new HashMap<>();
            PartAssigner subject = new PartAssigner(any, wishes);
            List<String> present = new ArrayList<>();
            Map<String, List<String>> parts = Map.of();
            for (int step = 0; step < 80; step++) {
                if (present.isEmpty() || (present.size() < Room.MAX_PLAYERS && random.nextInt(100) < 55)) {
                    String player = "p" + run + "-" + step;
                    if (withWishes && random.nextBoolean()) {
                        wishes.put(player, Instrument.values()[random.nextInt(3)]);
                    }
                    present.add(player);
                    parts = subject.join(parts, player);
                } else {
                    parts = subject.leave(parts, present.remove(random.nextInt(present.size())));
                }
                check(any, parts, present, withWishes);
            }
        }
    }

    private static void check(Song song, Map<String, List<String>> parts, List<String> present, boolean withWishes) {
        assertThat(parts.keySet()).containsExactlyElementsOf(song.parts().stream().map(Song.Part::id).toList());
        if (present.isEmpty()) {
            return;
        }
        assertThat(parts.values()).allSatisfy(players -> assertThat(players).isNotEmpty().doesNotHaveDuplicates().isSubsetOf(present));
        var loads = present.stream().mapToInt(p -> PartAssigner.partsOf(parts, p).size()).summaryStatistics();
        assertThat(loads.getMin()).as("everyone has something to play").isPositive();
        if (!withWishes) {
            assertThat(loads.getMax() - loads.getMin()).as("work is shared evenly").isLessThanOrEqualTo(1);
        }
    }
}
