package com.nusantara.ensemble.arrange;

import com.nusantara.ensemble.arrange.Playability.Event;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ArrangerTest {
    private final Arranger arranger = new Arranger(new PartitionSolver(20_000, 2_000_000));

    private static List<Note> randomTune(Random random, int pitches, int notes) {
        List<Note> tune = new ArrayList<>();
        double time = 0;
        for (int i = 0; i < notes; i++) {
            double length = (1 + random.nextInt(4)) / 2.0;
            tune.add(new Note(time, length, 60 + random.nextInt(pitches)));
            time += length;
        }
        return tune;
    }

    /** Tries every balanced split, with no cleverness at all. */
    private static long bruteForce(ConflictGraph graph, int groups, int[] split, int part) {
        if (part == split.length) {
            int[] sizes = new int[groups];
            Arrays.stream(split).forEach(g -> sizes[g]++);
            var spread = Arrays.stream(sizes).summaryStatistics();
            return spread.getMax() - spread.getMin() <= 1 && spread.getMin() > 0 ? graph.cost(split) : Long.MAX_VALUE;
        }
        long best = Long.MAX_VALUE;
        for (int g = 0; g < groups; g++) {
            split[part] = g;
            best = Math.min(best, bruteForce(graph, groups, split, part + 1));
        }
        return best;
    }

    @Test
    void theExactSearchAgreesWithTryingEverything() {
        Random random = new Random(5);
        for (int run = 0; run < 150; run++) {
            int parts = 3 + random.nextInt(5);
            int groups = 2 + random.nextInt(parts - 1);
            List<Event> events = new ArrayList<>();
            for (int i = 0; i < 40; i++) {
                double start = random.nextInt(12_000);
                events.add(new Event(start, start + 100 + random.nextInt(900), random.nextInt(parts)));
            }
            ConflictGraph graph = new ConflictGraph(parts, events);
            var solution = new PartitionSolver(50, 5_000_000).solve(graph, groups); // Little annealing, so the search has work to do.
            assertThat(solution.optimal()).isTrue();
            assertThat(solution.cost()).isEqualTo(graph.cost(solution.groups())).isEqualTo(bruteForce(graph, groups, new int[parts], 0));
        }
    }

    @Test
    void everyArrangementIsCompleteAndFair() {
        Random random = new Random(9);
        for (int run = 0; run < 200; run++) {
            var tune = randomTune(random, 2 + random.nextInt(30), 20 + random.nextInt(100));
            int people = 1 + random.nextInt(Arranger.MAX_PLAYERS);
            var result = arranger.arrange(tune, 100, people, 55, 84);
            Set<Integer> pitches = new TreeSet<>(result.notes().stream().map(Note::pitch).toList());
            assertThat(result.players()).hasSize(people).allSatisfy(hand -> assertThat(hand).isNotEmpty().doesNotHaveDuplicates());
            assertThat(new TreeSet<>(result.players().stream().flatMap(List::stream).toList())).isEqualTo(pitches);
            assertThat(pitches).allSatisfy(p -> assertThat(p).isBetween(55, 84));
            var sizes = result.players().stream().mapToInt(List::size).summaryStatistics();
            assertThat(sizes.getMax() - sizes.getMin()).isLessThanOrEqualTo(1);
            assertThat(Arranger.count(result.notes(), 100, result.players()).lost()).isEqualTo(result.result().lost());
            if (people >= pitches.size()) {
                assertThat(result.result().lost()).isZero();
            }
        }
    }

    @Test
    void sameSongSameParts() {
        var tune = randomTune(new Random(3), 24, 200);
        assertThat(arranger.arrange(tune, 100, 7, 55, 84)).isEqualTo(arranger.arrange(tune, 100, 7, 55, 84));
    }

    @Test
    void neighboursThatFollowEachOtherAreKeptApart() {
        // C and D alternate quickly, E and F alternate quickly, much later.
        List<Note> tune = new ArrayList<>();
        for (int i = 0; i < 16; i++) {
            tune.add(new Note(i * 0.5, 0.5, i % 2 == 0 ? 60 : 62));
            tune.add(new Note(20 + i * 0.5, 0.5, i % 2 == 0 ? 64 : 65));
        }
        var result = arranger.arrange(tune, 120, 2, 55, 84);
        assertThat(result.result().lost()).isZero();
        assertThat(result.players()).allSatisfy(hand -> assertThat(hand).isNotEqualTo(List.of(60, 62)).isNotEqualTo(List.of(64, 65)));
    }

    @Test
    void musicIsMovedAsLittleAsPossible() {
        assertThat(Arranger.transposition(List.of(new Note(0, 1, 60), new Note(1, 1, 72)), 55, 84)).isZero();
        assertThat(Arranger.transposition(List.of(new Note(0, 1, 50), new Note(1, 1, 62)), 55, 84)).isEqualTo(5);
        var wide = arranger.arrange(List.of(new Note(0, 1, 30), new Note(1, 1, 60), new Note(2, 1, 95)), 100, 2, 55, 84);
        assertThat(wide.folded()).isPositive();
    }

    @Test
    void whenPeopleAreMissingNobodyElseLosesTheirInstruments() {
        Random random = new Random(12);
        for (int run = 0; run < 100; run++) {
            var full = arranger.arrange(randomTune(random, 14, 80), 100, 3 + random.nextInt(20), 55, 84);
            var absent = Set.of(0, 2);
            var cover = Arranger.without(full, 100, absent);
            assertThat(cover.get(0)).isEmpty();
            assertThat(cover.get(2)).isEmpty();
            for (int p = 0; p < cover.size(); p++) {
                boolean doubling = full.players().get(p).stream().allMatch(x -> full.players().stream().filter(h -> h.contains(x)).count() > 1);
                if (!absent.contains(p) && !doubling) {
                    assertThat(cover.get(p)).containsAll(full.players().get(p));
                }
            }
            Arranger.count(full.notes(), 100, cover); // Throws if any pitch were left without a player.
        }
    }

    @Test
    void impossibleRequestsAreExplained() {
        assertThatThrownBy(() -> arranger.arrange(List.of(), 100, 3, 55, 84)).hasMessageContaining("no notes");
        assertThatThrownBy(() -> arranger.arrange(List.of(new Note(0, 1, 60)), 100, 0, 55, 84)).hasMessageContaining("between 1 and");
        assertThatThrownBy(() -> arranger.arrange(List.of(new Note(0, 1, 60)), 100, 3, 60, 65)).hasMessageContaining("octave");
    }
}
