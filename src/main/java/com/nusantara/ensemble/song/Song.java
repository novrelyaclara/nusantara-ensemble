package com.nusantara.ensemble.song;

import java.util.List;
import java.util.Map;

/**
 * A short piece that repeats in rounds.
 *
 * @param tracks for each part, its notes as [beat, length in beats]
 */
public record Song(String id, String title, String about, int beatsPerBar, int bars, int bpm, int rounds,
                   List<Part> parts, Map<String, List<double[]>> tracks) {

    /** One thing one person can play: a single angklung pitch, one drum sound, or the gong. */
    public record Part(String id, Instrument instrument, Integer midi) {
    }

    public Song {
        double beats = (double) beatsPerBar * bars;
        require(id, bpm > 0 && rounds > 0 && beats > 0, "tempo, rounds and length must be positive");
        require(id, parts.stream().map(Part::id).distinct().count() == parts.size(), "part names must be unique");
        for (Part part : parts) {
            List<double[]> notes = tracks.get(part.id());
            require(id, notes != null && !notes.isEmpty(), "part " + part.id() + " has no notes");
            require(id, (part.instrument() == Instrument.ANGKLUNG) == (part.midi() != null), "only angklung parts have a pitch");
            for (double[] note : notes) {
                require(id, note.length == 2 && note[0] >= 0 && note[0] < beats && note[1] > 0, "bad note in " + part.id());
            }
        }
        require(id, tracks.size() == parts.size(), "every track needs a part");
        parts = List.copyOf(parts);
        tracks = Map.copyOf(tracks);
    }

    public long roundMs() {
        return Math.round(beatsPerBar * bars * msPerBeat());
    }

    public double msPerBeat() {
        return 60_000.0 / bpm;
    }

    public boolean hasPart(String partId) {
        return tracks.containsKey(partId);
    }

    private static void require(String song, boolean condition, String problem) {
        if (!condition) {
            throw new IllegalArgumentException("Song " + song + ": " + problem);
        }
    }
}
