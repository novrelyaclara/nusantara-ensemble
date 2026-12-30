package com.nusantara.ensemble.arrange;

import com.nusantara.ensemble.arrange.Playability.Event;

import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

/**
 * How badly any two parts go together in one person's hands.
 *
 * <p>Each part is a point and each pair of parts has a weight. Giving a song to a group then means
 * splitting the points into as many equal groups as there are players, with as little weight inside
 * the groups as possible.
 *
 * <p>One lost note outweighs any number of notes cut short, and one of those outweighs any uneven
 * share of the work. The share of work can be written as a weight too, because the sum of squared
 * loads grows by twice the product of two parts' note counts whenever they end up together.
 */
public final class ConflictGraph {
    static final long LOST = 1_000_000_000L;
    static final long CUT = 10_000L;
    private static final long UNEVEN = 9_999L;

    private final long[][] weights;
    private final int[] noteCounts;

    public ConflictGraph(int parts, List<Event> events) {
        this(parts, events, IntStream.range(0, parts).toArray());
    }

    /** @param stations parts with the same number are played on one instrument, like the two strokes of a drum, and never collide */
    public ConflictGraph(int parts, List<Event> events, int[] stations) {
        weights = new long[parts][parts];
        noteCounts = new int[parts];
        List<Event> sorted = events.stream().sorted(Comparator.comparingDouble(Event::startMs)).toList();
        double longest = sorted.stream().mapToDouble(e -> e.endMs() - e.startMs()).max().orElse(0);
        double reach = Math.max(Playability.CHANGE_MS, longest + Playability.RELEASE_MS);
        for (int i = 0; i < sorted.size(); i++) {
            Event first = sorted.get(i);
            noteCounts[first.part()]++;
            for (int j = i + 1; j < sorted.size() && sorted.get(j).startMs() - first.startMs() < reach; j++) {
                Event second = sorted.get(j);
                if (stations[first.part()] == stations[second.part()]) {
                    continue;
                }
                if (Playability.collide(first, second)) {
                    add(first.part(), second.part(), LOST);
                } else if (Playability.rushed(first, second)) {
                    add(first.part(), second.part(), CUT);
                }
            }
        }
        double total = Math.max(1, sorted.size());
        for (int a = 0; a < parts; a++) {
            for (int b = a + 1; b < parts; b++) {
                add(a, b, Math.round(UNEVEN * (noteCounts[a] / total) * (noteCounts[b] / total)));
            }
        }
    }

    private void add(int a, int b, long weight) {
        weights[a][b] += weight;
        weights[b][a] += weight;
    }

    public int size() {
        return weights.length;
    }

    public long weight(int a, int b) {
        return weights[a][b];
    }

    public int notes(int part) {
        return noteCounts[part];
    }

    /** Total weight inside groups. */
    public long cost(int[] groups) {
        long cost = 0;
        for (int a = 0; a < groups.length; a++) {
            for (int b = a + 1; b < groups.length; b++) {
                if (groups[a] == groups[b]) {
                    cost += weights[a][b];
                }
            }
        }
        return cost;
    }
}
