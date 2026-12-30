package com.nusantara.ensemble.web;

import com.nusantara.ensemble.EnsembleProperties;
import com.nusantara.ensemble.live.RateLimit;
import com.nusantara.ensemble.live.RoomService;
import com.nusantara.ensemble.performance.Performances;
import com.nusantara.ensemble.room.RoomStore;
import com.nusantara.ensemble.song.Song;
import com.nusantara.ensemble.song.SongLibrary;
import com.nusantara.ensemble.song.Songs;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
class ApiController {

    private final RoomService service;
    private final RoomStore rooms;
    private final SongLibrary library;
    private final Songs songs;
    private final Performances performances;
    private final RateLimit limits;
    private final EnsembleProperties properties;

    ApiController(RoomService service, RoomStore rooms, SongLibrary library, Songs songs, Performances performances, RateLimit limits,
                  EnsembleProperties properties) {
        this.service = service;
        this.rooms = rooms;
        this.library = library;
        this.songs = songs;
        this.performances = performances;
        this.limits = limits;
        this.properties = properties;
    }

    record RoomCode(String code) {
    }

    @GetMapping("/songs")
    List<Song> songs() {
        return library.all();
    }

    @GetMapping("/songs/{id}")
    Song song(@PathVariable String id) {
        return songs.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "This song has expired. Upload it again."));
    }

    @PostMapping("/rooms")
    @ResponseStatus(HttpStatus.CREATED)
    RoomCode create(@RequestParam(defaultValue = SongLibrary.FIRST_SONG) String songId, HttpServletRequest request) {
        if (!limits.allow("rooms:" + request.getRemoteAddr(), properties.roomsPerMinute())) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many new rooms. Wait a minute.");
        }
        return new RoomCode(service.create(songId).code());
    }

    @GetMapping("/rooms/{code}")
    RoomCode room(@PathVariable String code) {
        return rooms.find(code).map(room -> new RoomCode(room.code()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No room with this code."));
    }

    @GetMapping("/performances/{id}")
    Performances.Saved performance(@PathVariable UUID id) {
        return performances.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No performance here."));
    }

    /** For hosts that check whether the server is up. */
    @GetMapping("/health")
    String health() {
        return "ok";
    }
}
