package com.nusantara.ensemble.song;

import com.nusantara.ensemble.arrange.Note;
import com.nusantara.ensemble.song.Song.Part;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Makes a song for live rooms from a few bars of arranged music, and adds a drum and gong. */
public final class SongBuilder {
    private static final String[] NAMES = {"C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"};
    public static final int MAX_BARS = 16;
    private static final int MAX_NOTES = 1_500;
    /** Others are heard one round late. A round this long leaves plenty of room for slow connections. */
    private static final int SHORTEST_ROUND_MS = 6_000;
    private static final int LONGEST_ROUND_MS = 60_000;

    private SongBuilder() {
    }

    public static String noteName(int pitch) {
        return NAMES[Math.floorMod(pitch, 12)] + (pitch / 12 - 1);
    }

    /** @param firstBar counted from 0 */
    public static Song excerpt(String title, List<Note> notes, double tempo, double beatsPerBar, int firstBar, int bars) {
        if (firstBar < 0 || bars < 1 || bars > MAX_BARS) {
            throw new IllegalArgumentException("Choose between 1 and " + MAX_BARS + " bars.");
        }
        int bpm = Math.clamp(Math.round(tempo), 40, 240);
        double from = firstBar * beatsPerBar;
        double length = bars * beatsPerBar;
        long roundMs = Math.round(length * 60_000 / bpm);
        if (roundMs < SHORTEST_ROUND_MS) {
            throw new IllegalArgumentException("That's only " + roundMs / 1000 + " seconds of music. Choose more bars.");
        }
        if (roundMs > LONGEST_ROUND_MS) {
            throw new IllegalArgumentException("That's over a minute of music. Choose fewer bars.");
        }
        Map<Integer, List<double[]>> byPitch = new TreeMap<>();
        int count = 0;
        for (Note note : notes) {
            double start = grid(note.start() - from);
            if (start < 0 || start >= length) {
                continue;
            }
            double[] entry = {start, Math.max(0.125, grid(Math.min(note.length(), length - start)))};
            List<double[]> track = byPitch.computeIfAbsent(note.pitch(), p -> new ArrayList<>());
            if (track.stream().noneMatch(other -> other[0] == start)) {
                track.add(entry);
                count++;
            }
        }
        if (count == 0) {
            throw new IllegalArgumentException("There are no notes in these bars. Choose others.");
        }
        if (count > MAX_NOTES) {
            throw new IllegalArgumentException("There are too many notes in these bars to play live. Choose fewer.");
        }
        List<Part> parts = new ArrayList<>();
        Map<String, List<double[]>> tracks = new TreeMap<>();
        byPitch.forEach((pitch, track) -> {
            parts.add(new Part(noteName(pitch), Instrument.ANGKLUNG, pitch));
            tracks.put(noteName(pitch), track);
        });
        addRhythm(parts, tracks, beatsPerBar, bars);
        String cleanTitle = title.isBlank() ? "Untitled" : title.strip();
        return new Song(id(cleanTitle, bpm, beatsPerBar, bars, parts, tracks), cleanTitle, "Uploaded, bars " + (firstBar + 1) + " to " + (firstBar + bars) + ".",
                beatsPerBar, bars, bpm, 3, parts, tracks);
    }

    private static void addRhythm(List<Part> parts, Map<String, List<double[]>> tracks, double beatsPerBar, int bars) {
        List<double[]> dung = new ArrayList<>();
        List<double[]> tak = new ArrayList<>();
        List<double[]> gong = new ArrayList<>();
        for (int bar = 0; bar < bars; bar++) {
            double start = grid(bar * beatsPerBar);
            dung.add(new double[]{start, 1});
            for (int beat = 1; beat < beatsPerBar; beat++) {
                tak.add(new double[]{grid(start + beat), 1});
            }
            if (bar % 4 == 0) {
                gong.add(new double[]{start, beatsPerBar});
            }
        }
        add(parts, tracks, "dung", Instrument.TIFA, dung);
        add(parts, tracks, "tak", Instrument.TIFA, tak);
        add(parts, tracks, "gong", Instrument.GONG, gong);
    }

    private static void add(List<Part> parts, Map<String, List<double[]>> tracks, String id, Instrument instrument, List<double[]> notes) {
        if (!notes.isEmpty()) {
            parts.add(new Part(id, instrument, null));
            tracks.put(id, notes);
        }
    }

    /** To 1/48 of a beat, which holds both sixteenths and triplets exactly. */
    private static double grid(double beats) {
        return Math.round(beats * 48) / 48.0;
    }

    /** The same music always gets the same id, so uploading twice stores it once. */
    private static String id(String title, int bpm, double beatsPerBar, int bars, List<Part> parts, Map<String, List<double[]>> tracks) {
        StringBuilder text = new StringBuilder(title).append('|').append(bpm).append('|').append(beatsPerBar).append('|').append(bars);
        parts.forEach(p -> {
            text.append('|').append(p.id());
            tracks.get(p.id()).forEach(n -> text.append(' ').append(n[0]).append(',').append(n[1]));
        });
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(text.toString().getBytes(StandardCharsets.UTF_8));
            return "u-" + HexFormat.of().formatHex(hash, 0, 10);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java has SHA-256", e);
        }
    }
}
