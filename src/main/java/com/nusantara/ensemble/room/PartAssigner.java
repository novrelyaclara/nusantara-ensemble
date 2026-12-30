package com.nusantara.ensemble.room;

import com.nusantara.ensemble.arrange.ConflictGraph;
import com.nusantara.ensemble.arrange.PartitionSolver;
import com.nusantara.ensemble.arrange.Playability.Event;
import com.nusantara.ensemble.song.Instrument;
import com.nusantara.ensemble.song.Song;
import com.nusantara.ensemble.song.Song.Part;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * Decides who plays what.
 *
 * <p>While anyone is in the room: every part has a player, and every player has a part.
 * When someone joins or leaves, as few parts as possible change hands, because a part that
 * moves mid-song is a part someone has to learn on the spot.
 *
 * <p>Works on a map from part to the ids of its players. Inputs are never modified.
 */
public final class PartAssigner {
    /** Little effort per call, because this runs while people wait, also on very small machines. */
    private static final PartitionSolver SOLVER = new PartitionSolver(3_000, 20_000);

    private final Song song;
    private final ConflictGraph graph;
    private final Map<String, Instrument> wishes;

    /** @param wishes instrument each player asked for; players without a wish are absent */
    public PartAssigner(Song song, Map<String, Instrument> wishes) {
        this.song = song;
        this.graph = graphOf(song);
        this.wishes = wishes;
    }

    public static PartAssigner forPlayers(Song song, Collection<Player> players) {
        return new PartAssigner(song, players.stream().filter(p -> p.wish() != null)
                .collect(Collectors.toMap(Player::id, Player::wish)));
    }

    /**
     * The best parts for these people from scratch: as few collisions in one person's hands as possible,
     * then wishes, then what people already had. For use before the music starts, when changes don't hurt.
     */
    public Map<String, List<String>> arrange(Map<String, List<String>> current, List<String> players) {
        Map<String, List<String>> parts = copy(Map.of());
        if (players.isEmpty()) {
            return parts;
        }
        List<Part> all = song.parts();
        int groups = Math.min(players.size(), all.size());
        int[] split = SOLVER.solve(graph, groups).groups();
        List<Integer> free = new ArrayList<>(IntStream.range(0, groups).boxed().toList());
        List<String> waiting = new ArrayList<>(players);
        // People with a wish choose first. Among equals, everyone gets the group most like what they had.
        waiting.sort(Comparator.comparing(p -> !wishes.containsKey(p)));
        for (String player : waiting) {
            Integer best = free.stream().max(Comparator.<Integer, Boolean>comparing(g -> IntStream.range(0, split.length)
                            .anyMatch(p -> split[p] == g && all.get(p).instrument() == wishes.get(player)))
                    .thenComparing(g -> IntStream.range(0, split.length)
                            .filter(p -> split[p] == g && current.getOrDefault(all.get(p).id(), List.of()).contains(player)).count())).orElse(null);
            if (best == null) {
                break; // More people than parts. The rest double someone below.
            }
            free.remove(best);
            IntStream.range(0, split.length).filter(p -> split[p] == best).forEach(p -> parts.get(all.get(p).id()).add(player));
        }
        for (String player : waiting) {
            Instrument wish = wishes.get(player);
            boolean granted = wish == null || partsOf(parts, player).stream().anyMatch(p -> instrumentOf(p) == wish);
            if (!granted || partsOf(parts, player).isEmpty()) {
                all.stream().filter(p -> wish == null || p.instrument() == wish).min(leastCrowded(parts)).ifPresent(p -> parts.get(p.id()).add(player));
            }
        }
        return parts;
    }

    public Map<String, List<String>> join(Map<String, List<String>> current, String player) {
        Map<String, List<String>> parts = copy(current);
        if (partsOf(parts, player).isEmpty()) {
            if (players(parts).isEmpty()) {
                parts.values().forEach(players -> players.add(player));
                return parts;
            }
            grantWish(parts, player);
            balance(parts, player);
            if (partsOf(parts, player).isEmpty()) {
                // Everyone is down to one part: double the one with the fewest players, busiest first.
                Part part = song.parts().stream().min(leastCrowded(parts)).orElseThrow();
                parts.get(part.id()).add(player);
            }
        }
        return parts;
    }

    public Map<String, List<String>> leave(Map<String, List<String>> current, String player) {
        Map<String, List<String>> parts = copy(current);
        parts.values().forEach(players -> players.remove(player));
        if (players(parts).isEmpty()) {
            return parts;
        }
        List<String> orphans = parts.keySet().stream().filter(p -> parts.get(p).isEmpty())
                .sorted(Comparator.comparing(p -> -noteCount(p))).toList();
        for (String orphan : orphans) {
            // Someone who only doubles another player can switch without leaving a hole.
            String heir = players(parts).stream()
                    .filter(p -> partsOf(parts, p).stream().allMatch(held -> parts.get(held).size() > 1))
                    .findFirst().orElse(null);
            if (heir != null) {
                parts.get(partsOf(parts, heir).getFirst()).remove(heir);
            } else {
                heir = players(parts).stream().min(Comparator.<String>comparingInt(p -> partsOf(parts, p).size())
                        .thenComparingLong(p -> collisions(parts, orphan, p)).thenComparing(byLoad(parts))).orElseThrow();
            }
            parts.get(orphan).add(heir);
        }
        return parts;
    }

    private void grantWish(Map<String, List<String>> parts, String player) {
        Instrument wish = wishes.get(player);
        if (wish == null) {
            return;
        }
        // Best is a part its holder can spare. Otherwise share the least crowded one.
        String part = song.parts().stream().filter(p -> p.instrument() == wish).map(Part::id)
                .min(Comparator.<String, Boolean>comparing(p -> spareHolder(parts, p) == null)
                        .thenComparing(p -> parts.get(p).size())).orElse(null);
        if (part != null) {
            String holder = spareHolder(parts, part);
            if (holder != null) {
                parts.get(part).remove(holder);
            }
            parts.get(part).add(player);
        }
    }

    /** Move parts to the newcomer until nobody has two more than they do. */
    private void balance(Map<String, List<String>> parts, String player) {
        while (true) {
            String busiest = players(parts).stream().filter(p -> !p.equals(player)).max(byLoad(parts)).orElseThrow();
            List<String> held = partsOf(parts, busiest);
            if (held.size() - partsOf(parts, player).size() < 2) {
                return;
            }
            Instrument wish = wishes.get(busiest);
            String moved = held.stream().filter(p -> !parts.get(p).contains(player))
                    .min(Comparator.<String, Boolean>comparing(p -> instrumentOf(p) == wish)
                            .thenComparingLong(p -> collisions(parts, p, player)).thenComparing(this::noteCount)).orElse(null);
            if (moved == null) {
                return;
            }
            parts.get(moved).remove(busiest);
            parts.get(moved).add(player);
        }
    }

    private Comparator<Part> leastCrowded(Map<String, List<String>> parts) {
        return Comparator.<Part>comparingInt(p -> parts.get(p.id()).size()).thenComparing(p -> -noteCount(p.id()));
    }

    /** How badly a part fits what a player already has. */
    private long collisions(Map<String, List<String>> parts, String part, String player) {
        return partsOf(parts, player).stream().mapToLong(held -> graph.weight(index(part), index(held))).sum();
    }

    private int index(String part) {
        return IntStream.range(0, song.parts().size()).filter(i -> song.parts().get(i).id().equals(part)).findFirst().orElseThrow();
    }

    private static ConflictGraph graphOf(Song song) {
        List<Part> parts = song.parts();
        List<Event> events = new ArrayList<>();
        for (int i = 0; i < parts.size(); i++) {
            for (double[] note : song.tracks().get(parts.get(i).id())) {
                // A drum or gong is struck, not held.
                double length = parts.get(i).instrument() == Instrument.ANGKLUNG ? note[1] * song.msPerBeat() : 0;
                events.add(new Event(note[0] * song.msPerBeat(), note[0] * song.msPerBeat() + length, i));
            }
        }
        int[] stations = IntStream.range(0, parts.size()).map(i -> parts.get(i).instrument() == Instrument.TIFA ? parts.size() : i).toArray();
        return new ConflictGraph(parts.size(), events, stations);
    }

    private String spareHolder(Map<String, List<String>> parts, String part) {
        return parts.get(part).stream().filter(p -> partsOf(parts, p).size() > 1 && wishes.get(p) != instrumentOf(part))
                .max(byLoad(parts)).orElse(null);
    }

    /** Fewest parts first, then fewest notes. */
    private Comparator<String> byLoad(Map<String, List<String>> parts) {
        return Comparator.<String>comparingInt(p -> partsOf(parts, p).size())
                .thenComparingInt(p -> partsOf(parts, p).stream().mapToInt(this::noteCount).sum());
    }

    private Instrument instrumentOf(String part) {
        return song.parts().stream().filter(p -> p.id().equals(part)).findFirst().orElseThrow().instrument();
    }

    private int noteCount(String part) {
        return song.tracks().get(part).size();
    }

    static List<String> partsOf(Map<String, List<String>> parts, String player) {
        return parts.keySet().stream().filter(p -> parts.get(p).contains(player)).toList();
    }

    private static List<String> players(Map<String, List<String>> parts) {
        return parts.values().stream().flatMap(List::stream).distinct().toList();
    }

    private Map<String, List<String>> copy(Map<String, List<String>> current) {
        Map<String, List<String>> copy = new LinkedHashMap<>();
        song.parts().forEach(p -> copy.put(p.id(), new ArrayList<>(current.getOrDefault(p.id(), List.of()))));
        return copy;
    }
}
