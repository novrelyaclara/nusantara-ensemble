package com.nusantara.ensemble.arrange;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Reads Standard MIDI Files from strangers. Every length is checked before it's used, so a damaged or
 * malicious file gives a clear error and can't claim memory it doesn't fill.
 */
public final class MidiReader {
    public static final int MAX_BYTES = 512 * 1024;
    private static final int MAX_NOTES = 20_000;
    private static final int DRUM_CHANNEL = 9;

    private final byte[] data;
    private int position;

    private MidiReader(byte[] data) {
        this.data = data;
    }

    /** One instrument of the file. Drums are left out. */
    public record Track(String name, List<Note> notes) {
    }

    /** @param beatsPerBar in quarter notes, so 6/8 has 3 */
    public record Piece(List<Track> tracks, double bpm, double beatsPerBar) {
    }

    public static Piece read(byte[] data) {
        if (data.length > MAX_BYTES) {
            throw new IllegalArgumentException("This file is too large. The limit is 512 KB.");
        }
        return new MidiReader(data).read();
    }

    private Piece read() {
        if (data.length < 14 || !tag().equals("MThd") || int32() != 6) {
            throw new IllegalArgumentException("This isn't a MIDI file.");
        }
        int16(); // The format. All of them store tracks the same way.
        int trackCount = int16();
        int division = int16();
        if (division == 0 || (division & 0x8000) != 0) {
            throw new IllegalArgumentException("This MIDI file counts in film frames instead of beats, which isn't supported.");
        }
        List<Track> tracks = new ArrayList<>();
        double bpm = 0;
        double beatsPerBar = 0;
        int total = 0;
        for (int t = 0; t < trackCount && remaining() >= 8; ) {
            String tag = tag();
            int length = int32();
            if (length < 0 || length > remaining()) {
                throw damaged();
            }
            int end = position + length;
            if (!tag.equals("MTrk")) {
                position = end; // Unknown chunks are allowed and skipped.
                continue;
            }
            t++;
            String name = "";
            Map<Integer, List<Note>> byChannel = new TreeMap<>();
            Map<Integer, List<Long>> sounding = new TreeMap<>();
            long tick = 0;
            int status = 0;
            while (position < end) {
                tick += variable();
                int first = int8();
                if (first >= 0x80) {
                    status = first;
                } else {
                    position--; // Running status: the same kind of event as before.
                }
                if (status == 0xFF || status == 0xF0 || status == 0xF7) {
                    int type = status == 0xFF ? int8() : -1;
                    int size = variable();
                    if (size > end - position) {
                        throw damaged();
                    }
                    if (type == 0x03 && name.isEmpty()) {
                        name = new String(data, position, Math.min(size, 60), StandardCharsets.UTF_8).replaceAll("[\\p{Cntrl}\\uFFFD]", "").strip();
                    } else if (type == 0x51 && size == 3 && bpm == 0) {
                        int micros = (data[position] & 0xFF) << 16 | (data[position + 1] & 0xFF) << 8 | data[position + 2] & 0xFF;
                        bpm = micros == 0 ? 0 : 60_000_000.0 / micros;
                    } else if (type == 0x58 && size >= 2 && beatsPerBar == 0) {
                        beatsPerBar = (data[position] & 0xFF) * 4.0 / (1 << Math.min(data[position + 1] & 0xFF, 6));
                    }
                    position += size;
                    if (type == 0x2F) {
                        break;
                    }
                    status = status == 0xFF ? 0 : status;
                } else if (status >= 0x80 && status < 0xF0) {
                    int channel = status & 0x0F;
                    int kind = status & 0xF0;
                    int key = int8();
                    int value = kind == 0xC0 || kind == 0xD0 ? 0 : int8();
                    int id = channel << 8 | key;
                    boolean on = kind == 0x90 && value > 0;
                    if (on) {
                        sounding.computeIfAbsent(id, k -> new ArrayList<>()).add(tick);
                    } else if ((kind == 0x80 || kind == 0x90) && sounding.containsKey(id) && !sounding.get(id).isEmpty()) {
                        long start = sounding.get(id).removeFirst();
                        if (channel != DRUM_CHANNEL && tick > start) {
                            if (++total > MAX_NOTES) {
                                throw new IllegalArgumentException("This piece has too many notes. The limit is " + MAX_NOTES + ".");
                            }
                            byChannel.computeIfAbsent(channel, k -> new ArrayList<>())
                                    .add(new Note((double) start / division, (double) (tick - start) / division, key));
                        }
                    }
                } else {
                    throw damaged();
                }
            }
            position = end;
            for (var entry : byChannel.entrySet()) {
                String label = name.isEmpty() ? "Part " + (tracks.size() + 1) : byChannel.size() == 1 ? name : name + " " + (entry.getKey() + 1);
                tracks.add(new Track(label, entry.getValue().stream().sorted(Comparator.comparingDouble(Note::start).thenComparingInt(Note::pitch)).toList()));
            }
        }
        if (tracks.isEmpty()) {
            throw new IllegalArgumentException("This MIDI file has no notes, or only drums.");
        }
        return new Piece(tracks, bpm == 0 ? 120 : Math.clamp(bpm, 30, 300), beatsPerBar < 1 || beatsPerBar > 16 ? 4 : beatsPerBar);
    }

    private int remaining() {
        return data.length - position;
    }

    private int int8() {
        if (position >= data.length) {
            throw damaged();
        }
        return data[position++] & 0xFF;
    }

    private int int16() {
        return int8() << 8 | int8();
    }

    private int int32() {
        return int16() << 16 | int16();
    }

    private String tag() {
        return "" + (char) int8() + (char) int8() + (char) int8() + (char) int8();
    }

    /** Numbers of one to four bytes with seven useful bits each. */
    private int variable() {
        int value = 0;
        for (int i = 0; i < 4; i++) {
            int next = int8();
            value = value << 7 | next & 0x7F;
            if (next < 0x80) {
                return value;
            }
        }
        throw damaged();
    }

    private static IllegalArgumentException damaged() {
        return new IllegalArgumentException("This MIDI file is damaged or cut off.");
    }
}
