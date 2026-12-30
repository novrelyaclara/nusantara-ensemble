package com.nusantara.ensemble.room;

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
    private final Song song;
    private final Map<String, Instrument> wishes;

    /** @param wishes instrument each player asked for; players without a wish are absent */
    public PartAssigner(Song song, Map<String, Instrument> wishes) {
        this.song = song;
        this.wishes = wishes;
    }

    public static PartAssigner forPlayers(Song song, Collection<Player> players) {
        return new PartAssigner(song, players.stream().filter(p -> p.wish() != null)
                .collect(Collectors.toMap(Player::id, Player::wish)));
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
                Part part = song.parts().stream().min(Comparator.<Part>comparingInt(p -> parts.get(p.id()).size())
                        .thenComparing(p -> -noteCount(p.id()))).orElseThrow();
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
                heir = players(parts).stream().min(byLoad(parts)).orElseThrow();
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
                            .thenComparing(this::noteCount)).orElse(null);
            if (moved == null) {
                return;
            }
            parts.get(moved).remove(busiest);
            parts.get(moved).add(player);
        }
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
