package com.nusantara.ensemble.web;

import com.nusantara.ensemble.arrange.Arranger;
import com.nusantara.ensemble.arrange.Arranger.Arrangement;
import com.nusantara.ensemble.arrange.Key;
import com.nusantara.ensemble.arrange.MidiReader;
import com.nusantara.ensemble.arrange.Note;
import com.nusantara.ensemble.arrange.PartitionSolver;
import com.nusantara.ensemble.arrange.Playability.Count;
import com.nusantara.ensemble.live.RateLimit;
import com.nusantara.ensemble.song.Instrument;
import com.nusantara.ensemble.song.Song;
import com.nusantara.ensemble.song.SongBuilder;
import com.nusantara.ensemble.song.SongShelf;
import com.nusantara.ensemble.song.Songs;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.IntStream;

/** Uploaded files are read, used for the answer and forgotten. Only bars chosen for a live room are kept, for a day. */
@RestController
@RequestMapping("/api")
class ArrangeController {
    private static final int REQUESTS_PER_MINUTE = 60;
    private static final int SMALLEST_TO_TRY = 15;

    private final Arranger arranger = new Arranger(new PartitionSolver(10_000, 300_000));
    private final Arranger quick = new Arranger(new PartitionSolver(2_000, 0));
    private final Songs songs;
    private final SongShelf shelf;
    private final RateLimit limits;

    ArrangeController(Songs songs, SongShelf shelf, RateLimit limits) {
        this.songs = songs;
        this.shelf = shelf;
        this.limits = limits;
    }

    record TrackView(String name, int notes, boolean chosen) {
    }

    /**
     * @param players  pitches for each player. Someone absent has none.
     * @param smallest smallest group that would lose nothing, or null if even {@value SMALLEST_TO_TRY} would
     */
    record ArrangementView(String title, double bpm, double beatsPerBar, Key key, List<TrackView> tracks, List<double[]> notes,
                           int transposed, int folded, List<List<Integer>> players, boolean optimal, Count result, Count dealt, Integer smallest) {
    }

    record SongRef(String id, String title) {
    }

    @PostMapping("/arrangements")
    ArrangementView arrange(@RequestParam(required = false) MultipartFile file, @RequestParam(required = false) String songId, @RequestParam int people,
                            @RequestParam(defaultValue = "55") int low, @RequestParam(defaultValue = "84") int high,
                            @RequestParam(required = false) Set<Integer> tracks, @RequestParam(defaultValue = "") Set<Integer> absent,
                            HttpServletRequest request) {
        limit(request);
        Music music = music(file, songId, tracks);
        Arrangement arrangement = arranger.arrange(music.notes, music.bpm, people, low, high);
        List<List<Integer>> players = arrangement.players();
        Count result = arrangement.result();
        if (!absent.isEmpty()) {
            if (absent.stream().anyMatch(a -> a < 0 || a >= people)) {
                throw new IllegalArgumentException("There is no such player.");
            }
            players = Arranger.without(arrangement, music.bpm, absent);
            result = Arranger.count(arrangement.notes(), music.bpm, players);
        }
        Integer smallest = IntStream.rangeClosed(1, SMALLEST_TO_TRY).boxed()
                .filter(n -> quick.arrange(music.notes, music.bpm, n, low, high).result().lost() == 0).findFirst().orElse(null);
        return new ArrangementView(music.title, music.bpm, music.beatsPerBar, Key.of(arrangement.notes()), music.tracks,
                arrangement.notes().stream().map(n -> new double[]{n.start(), n.length(), n.pitch()}).toList(),
                arrangement.transposed(), arrangement.folded(), players, arrangement.optimal(), result, arrangement.dealt(), smallest);
    }

    /** Prepares a few bars for a live room. */
    @PostMapping("/songs")
    @ResponseStatus(HttpStatus.CREATED)
    SongRef song(@RequestParam MultipartFile file, @RequestParam(required = false) Set<Integer> tracks,
                 @RequestParam(defaultValue = "55") int low, @RequestParam(defaultValue = "84") int high,
                 @RequestParam int firstBar, @RequestParam int bars, HttpServletRequest request) {
        limit(request);
        Music music = music(file, null, tracks);
        List<Note> fitted = quick.arrange(music.notes, music.bpm, 1, low, high).notes();
        Song song = SongBuilder.excerpt(music.title, fitted, music.bpm, music.beatsPerBar, firstBar, bars);
        shelf.put(song);
        return new SongRef(song.id(), song.title());
    }

    private record Music(String title, double bpm, double beatsPerBar, List<TrackView> tracks, List<Note> notes) {
    }

    private Music music(MultipartFile file, String songId, Set<Integer> chosen) {
        if (file == null) {
            Song song = songs.find(songId == null ? "" : songId).orElseThrow(() -> new IllegalArgumentException("Choose a song or a MIDI file."));
            List<Note> notes = new ArrayList<>();
            song.parts().stream().filter(p -> p.instrument() == Instrument.ANGKLUNG)
                    .forEach(p -> song.tracks().get(p.id()).forEach(n -> notes.add(new Note(n[0], n[1], p.midi()))));
            return new Music(song.title(), song.bpm(), song.beatsPerBar(), List.of(), notes);
        }
        MidiReader.Piece piece;
        try {
            piece = MidiReader.read(file.getBytes());
        } catch (IOException e) {
            throw new IllegalArgumentException("The file didn't arrive completely. Try again.", e);
        }
        List<MidiReader.Track> all = piece.tracks();
        Set<Integer> use = chosen == null || chosen.isEmpty() ? Set.copyOf(IntStream.range(0, all.size()).boxed().toList()) : chosen;
        List<Note> notes = IntStream.range(0, all.size()).filter(use::contains).boxed().flatMap(i -> all.get(i).notes().stream()).toList();
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().replaceAll("(?i)\\.midi?$", "").replaceAll("[\\p{Cntrl}\\p{Cf}]", "").strip();
        return new Music(name.length() > 80 ? name.substring(0, 80) : name, piece.bpm(), piece.beatsPerBar(),
                IntStream.range(0, all.size()).mapToObj(i -> new TrackView(all.get(i).name(), all.get(i).notes().size(), use.contains(i))).toList(), notes);
    }

    private void limit(HttpServletRequest request) {
        if (!limits.allow("arrange:" + request.getRemoteAddr(), REQUESTS_PER_MINUTE)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "That's a lot of requests. Wait a minute.");
        }
    }
}
