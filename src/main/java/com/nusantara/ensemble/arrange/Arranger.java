package com.nusantara.ensemble.arrange;

import com.nusantara.ensemble.arrange.Playability.Count;
import com.nusantara.ensemble.arrange.Playability.Event;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.IntStream;

/** Turns a piece of music into one part per person, for any number of people. */
public final class Arranger {
    public static final int MAX_PLAYERS = 60;
    private final PartitionSolver solver;

    public Arranger(PartitionSolver solver) {
        this.solver = solver;
    }

    /**
     * @param transposed  semitones the music was moved to fit the instruments
     * @param folded      notes that still didn't fit and were moved by octaves
     * @param players     pitches for each player, lowest first
     * @param optimal     whether no split with fewer colliding pairs exists
     * @param result      how many notes this group loses
     * @param dealt       the same if the instruments were dealt out in order, like cards
     */
    public record Arrangement(List<Note> notes, int transposed, int folded, List<List<Integer>> players, boolean optimal, Count result, Count dealt) {
    }

    /** @param low lowest and @param high highest instrument the group owns, as MIDI pitches */
    public Arrangement arrange(List<Note> music, double bpm, int people, int low, int high) {
        if (music.isEmpty()) {
            throw new IllegalArgumentException("There are no notes to arrange.");
        }
        if (people < 1 || people > MAX_PLAYERS) {
            throw new IllegalArgumentException("Choose between 1 and " + MAX_PLAYERS + " players.");
        }
        if (high - low < 11) {
            throw new IllegalArgumentException("The instruments need to cover at least one octave.");
        }
        int shift = transposition(music, low, high);
        List<Note> fitted = music.stream().map(n -> new Note(n.start(), n.length(), fold(n.pitch() + shift, low, high)))
                .distinct().sorted(Comparator.comparingDouble(Note::start).thenComparingInt(Note::pitch)).toList();
        int folded = (int) music.stream().filter(n -> n.pitch() + shift < low || n.pitch() + shift > high).count();

        List<Integer> pitches = List.copyOf(new TreeSet<>(fitted.stream().map(Note::pitch).toList()));
        List<Event> events = events(fitted, pitches, bpm);
        ConflictGraph graph = new ConflictGraph(pitches.size(), events);
        int groups = Math.min(people, pitches.size());
        PartitionSolver.Solution solution = solver.solve(graph, groups);
        int[] dealt = IntStream.range(0, pitches.size()).map(p -> p % groups).toArray();
        Count dealtCount = count(events, dealt, groups);
        int[] split = solution.groups();
        Count result = count(events, split, groups);
        // The graph judges pairs of parts. Played through, a simpler split can now and then lose a note less.
        if (dealtCount.lost() < result.lost()) {
            split = dealt;
            result = dealtCount;
        }
        List<List<Integer>> players = hands(pitches, split, groups);
        // More people than pitches: double the busiest ones. Nobody sits out.
        List<Integer> busiest = IntStream.range(0, pitches.size()).boxed().sorted(Comparator.comparing(p -> -graph.notes(p))).toList();
        for (int extra = 0; players.size() < people; extra++) {
            players.add(List.of(pitches.get(busiest.get(extra % busiest.size()))));
        }
        return new Arrangement(fitted, shift, folded, players, solution.optimal(), result, dealtCount);
    }

    /**
     * Covers for people who are missing. Everyone else keeps what they have and has practised,
     * and each abandoned pitch goes where it costs the fewest notes.
     *
     * @return pitches for each player; absent ones have none
     */
    public static List<List<Integer>> without(Arrangement arrangement, double bpm, Collection<Integer> absent) {
        List<List<Integer>> players = new ArrayList<>(arrangement.players());
        absent.forEach(player -> players.set(player, List.of()));
        List<Integer> present = IntStream.range(0, players.size()).filter(p -> !absent.contains(p)).boxed().toList();
        if (present.isEmpty()) {
            throw new IllegalArgumentException("Somebody has to be there.");
        }
        List<Integer> pitches = List.copyOf(new TreeSet<>(arrangement.notes().stream().map(Note::pitch).toList()));
        ConflictGraph graph = new ConflictGraph(pitches.size(), events(arrangement.notes(), pitches, bpm));
        List<Integer> orphans = IntStream.range(0, pitches.size()).filter(p -> players.stream().noneMatch(hand -> hand.contains(pitches.get(p))))
                .boxed().sorted(Comparator.comparing(p -> -graph.notes(p))).toList();
        for (int orphan : orphans) {
            // Someone who only doubles a pitch can change instruments without leaving a hole.
            int heir = present.stream().filter(p -> players.get(p).stream().allMatch(held -> players.stream().filter(h -> h.contains(held)).count() > 1))
                    .findFirst().orElse(-1);
            if (heir >= 0) {
                players.set(heir, List.of(pitches.get(orphan)));
                continue;
            }
            heir = present.stream().min(Comparator.<Integer>comparingLong(p -> players.get(p).stream().mapToLong(held -> graph.weight(orphan, pitches.indexOf(held))).sum())
                    .thenComparingInt(p -> players.get(p).size())).orElseThrow();
            List<Integer> hand = new ArrayList<>(players.get(heir));
            hand.add(pitches.get(orphan));
            hand.sort(null);
            players.set(heir, List.copyOf(hand));
        }
        return players;
    }

    /** Plays the arrangement through and counts. Where a pitch is doubled, one success is enough. */
    public static Count count(List<Note> notes, double bpm, List<List<Integer>> players) {
        List<Integer> pitches = List.copyOf(new TreeSet<>(notes.stream().map(Note::pitch).toList()));
        int[] owner = new int[pitches.size()];
        for (int p = 0; p < owner.length; p++) {
            int pitch = pitches.get(p);
            // The holder with the fewest other instruments is the safest one.
            owner[p] = IntStream.range(0, players.size()).filter(i -> players.get(i).contains(pitch)).boxed()
                    .min(Comparator.comparingInt(i -> players.get(i).size())).orElseThrow(() -> new IllegalArgumentException("Nobody plays pitch " + pitch));
        }
        return count(events(notes, pitches, bpm), owner, players.size());
    }

    private static Count count(List<Event> events, int[] owner, int groups) {
        Count total = new Count(0, 0, 0);
        for (int g = 0; g < groups; g++) {
            int group = g;
            total = total.plus(Playability.playThrough(events.stream().filter(e -> owner[e.part()] == group).toList()));
        }
        return total;
    }

    private static List<Event> events(List<Note> notes, List<Integer> pitches, double bpm) {
        double ms = 60_000 / bpm;
        return notes.stream().map(n -> new Event(n.start() * ms, n.end() * ms, pitches.indexOf(n.pitch())))
                .sorted(Comparator.comparingDouble(Event::startMs)).toList();
    }

    private static List<List<Integer>> hands(List<Integer> pitches, int[] groups, int count) {
        List<List<Integer>> hands = new ArrayList<>();
        for (int g = 0; g < count; g++) {
            int group = g;
            hands.add(IntStream.range(0, groups.length).filter(p -> groups[p] == group).mapToObj(pitches::get).toList());
        }
        hands.sort(Comparator.comparing(List::getFirst));
        return new ArrayList<>(hands);
    }

    /** The smallest move that leaves the fewest notes outside the range. */
    static int transposition(List<Note> music, int low, int high) {
        return IntStream.rangeClosed(-60, 60).boxed().min(Comparator.<Integer>comparingLong(shift -> music.stream()
                        .filter(n -> n.pitch() + shift < low || n.pitch() + shift > high).count())
                .thenComparingInt(Math::abs)).orElseThrow();
    }

    private static int fold(int pitch, int low, int high) {
        int folded = pitch;
        while (folded < low) {
            folded += 12;
        }
        while (folded > high) {
            folded -= 12;
        }
        return folded;
    }
}
