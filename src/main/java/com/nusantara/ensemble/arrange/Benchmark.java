package com.nusantara.ensemble.arrange;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.IntStream;

/**
 * Measures the arranger on many songs.
 *
 * <p>Only group sizes smaller than the number of pitches are counted. With an instrument each, any
 * way of handing them out works, and including those cases would flatter every method.
 */
public final class Benchmark {
    /** The collections don't record tempo, so every song is played at the same one. */
    static final double BPM = 100;
    private static final int LOW = 55;
    private static final int HIGH = 84;

    private Benchmark() {
    }

    private record Song(String collection, String name, List<Note> notes) {
    }

    /** One song played by one size of group. */
    private record Case(String collection, int people, int notes, int arranged, int dealt, int blocks, boolean optimal, double ms) {
    }

    private record Smallest(String collection, int arranged, int dealt) {
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 2) {
            System.err.println("Usage: java -jar ensemble.jar benchmark SONGS.jsonl REPORT.md");
            System.exit(1);
        }
        JsonMapper mapper = JsonMapper.builder().build();
        List<Song> songs = new ArrayList<>();
        for (String line : Files.readAllLines(Path.of(args[0]))) {
            JsonNode json = mapper.readTree(line);
            List<Note> notes = new ArrayList<>();
            json.path("notes").forEach(n -> notes.add(new Note(n.get(0).asDouble(), n.get(1).asDouble(), n.get(2).asInt())));
            songs.add(new Song(json.path("collection").asString(), json.path("name").asString(), notes));
        }
        Arranger arranger = new Arranger(new PartitionSolver(20_000, 2_000_000));
        songs.stream().limit(200).forEach(s -> arranger.arrange(s.notes(), BPM, 3, LOW, HIGH)); // Warm up, so timing is fair.
        List<Case> cases = songs.parallelStream().flatMap(song -> sizes(song).mapToObj(people -> measure(arranger, song, people))).toList();
        List<Smallest> smallest = songs.parallelStream().map(song -> smallest(arranger, song)).toList();

        StringBuilder report = new StringBuilder("""
                # Arranger benchmark

                Each song is arranged for every group size that is smaller than its number of pitches, from 2 people for
                folk songs and 4 for chorales, up to 20. A note is lost when its player is still busy with another
                instrument (see `Playability.java`). All songs are played at 100 beats per minute.

                """);
        Map<String, List<Song>> collections = new TreeMap<>();
        songs.forEach(s -> collections.computeIfAbsent(s.collection(), c -> new ArrayList<>()).add(s));
        for (String collection : collections.keySet().stream().sorted(java.util.Comparator.reverseOrder()).toList()) {
            List<Case> mine = cases.stream().filter(c -> c.collection().equals(collection)).toList();
            List<Smallest> groups = smallest.stream().filter(s -> s.collection().equals(collection)).toList();
            report.append(section(collection, collections.get(collection).size(), mine, groups));
        }
        Files.writeString(Path.of(args[1]), report);
        System.out.println(report);
    }

    private static IntStream sizes(Song song) {
        int pitches = (int) song.notes().stream().mapToInt(Note::pitch).distinct().count();
        return IntStream.rangeClosed(song.collection().equals("chorale") ? 4 : 2, Math.min(20, pitches - 1));
    }

    private static Case measure(Arranger arranger, Song song, int people) {
        long start = System.nanoTime();
        var result = arranger.arrange(song.notes(), BPM, people, LOW, HIGH);
        double ms = (System.nanoTime() - start) / 1e6;
        return new Case(song.collection(), people, result.result().notes(), result.result().lost(), result.dealt().lost(),
                Arranger.count(result.notes(), BPM, blocks(result.notes(), people)).lost(), result.optimal(), ms);
    }

    /** Neighbouring pitches together, as if handing out a sorted rack from left to right. */
    private static List<List<Integer>> blocks(List<Note> notes, int people) {
        List<Integer> pitches = List.copyOf(new TreeSet<>(notes.stream().map(Note::pitch).toList()));
        int groups = Math.min(people, pitches.size());
        List<List<Integer>> hands = new ArrayList<>();
        for (int g = 0; g < groups; g++) {
            hands.add(pitches.subList(g * pitches.size() / groups, (g + 1) * pitches.size() / groups));
        }
        return hands;
    }

    private static Smallest smallest(Arranger arranger, Song song) {
        int arranged = 0;
        int dealt = 0;
        for (int people = 1; arranged == 0 || dealt == 0; people++) {
            var result = arranger.arrange(song.notes(), BPM, people, LOW, HIGH);
            if (arranged == 0 && result.result().lost() == 0) {
                arranged = people;
            }
            if (dealt == 0 && result.dealt().lost() == 0) {
                dealt = people;
            }
        }
        return new Smallest(song.collection(), arranged, dealt);
    }

    private static String section(String collection, int songs, List<Case> cases, List<Smallest> smallest) {
        long notes = cases.stream().mapToLong(Case::notes).sum();
        long arranged = cases.stream().mapToLong(Case::arranged).sum();
        long dealt = cases.stream().mapToLong(Case::dealt).sum();
        long blocks = cases.stream().mapToLong(Case::blocks).sum();
        double[] times = cases.stream().mapToDouble(Case::ms).sorted().toArray();
        Map<String, String> rows = new LinkedHashMap<>();
        rows.put("Songs", whole(songs));
        rows.put("Arrangements measured", whole(cases.size()));
        rows.put("Notes lost, dealt out like cards", percent(dealt, notes));
        rows.put("Notes lost, neighbouring pitches together", percent(blocks, notes));
        rows.put("**Notes lost, arranged**", "**" + percent(arranged, notes) + "**");
        rows.put("Fewer lost notes than dealing", percent(dealt - arranged, dealt));
        rows.put("Fewer lost notes than the better simple method", percent(Math.min(dealt, blocks) - arranged, Math.min(dealt, blocks)));
        rows.put("Arrangements with no lost note: dealt / arranged", percent(cases.stream().filter(c -> c.dealt() == 0).count(), cases.size())
                + " / " + percent(cases.stream().filter(c -> c.arranged() == 0).count(), cases.size()));
        rows.put("Average smallest group that loses nothing: dealt / arranged", String.format(Locale.ROOT, "%.1f / %.1f people",
                smallest.stream().mapToInt(Smallest::dealt).average().orElse(0), smallest.stream().mapToInt(Smallest::arranged).average().orElse(0)));
        rows.put("Proven that no split has fewer colliding pairs", percent(cases.stream().filter(Case::optimal).count(), cases.size()));
        rows.put("Worse than dealing (ruled out by design)", percent(cases.stream().filter(c -> c.arranged() > c.dealt()).count(), cases.size()));
        rows.put("Time per arrangement: median / 99%", String.format(Locale.ROOT, "%.1f / %.1f ms", times[times.length / 2], times[(int) (times.length * 0.99)]));
        StringBuilder text = new StringBuilder("## " + (collection.equals("folk") ? "Folk songs (Essen collection, one melody)" : "Bach chorales (four voices at once)") + "\n\n| | |\n| --- | --- |\n");
        rows.forEach((name, value) -> text.append("| ").append(name).append(" | ").append(value).append(" |\n"));
        text.append("\nNotes lost by group size:\n\n| People | Arrangements | Dealt | Neighbours | Arranged |\n| --- | --- | --- | --- | --- |\n");
        cases.stream().mapToInt(Case::people).distinct().sorted().forEach(people -> {
            List<Case> some = cases.stream().filter(c -> c.people() == people).toList();
            long all = some.stream().mapToLong(Case::notes).sum();
            text.append("| ").append(people).append(" | ").append(whole(some.size()));
            for (long lost : new long[]{some.stream().mapToLong(Case::dealt).sum(), some.stream().mapToLong(Case::blocks).sum(), some.stream().mapToLong(Case::arranged).sum()}) {
                text.append(" | ").append(percent(lost, all));
            }
            text.append(" |\n");
        });
        return text.append("\n").toString();
    }

    private static String whole(long number) {
        return String.format(Locale.ROOT, "%,d", number);
    }

    private static String percent(long part, long all) {
        return String.format(Locale.ROOT, "%.1f%%", all == 0 ? 0 : 100.0 * part / all);
    }
}
