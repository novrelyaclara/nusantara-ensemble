package com.nusantara.ensemble.web;

import com.nusantara.ensemble.live.RoomService;
import com.nusantara.ensemble.performance.PerformanceRepository;
import com.nusantara.ensemble.room.RoomStore;
import com.nusantara.ensemble.song.Song;
import com.nusantara.ensemble.song.SongLibrary;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
class ApiController {
    private static final int ROOMS_PER_MINUTE = 20;

    private final RoomService service;
    private final RoomStore rooms;
    private final SongLibrary songs;
    private final PerformanceRepository performances;
    private final StringRedisTemplate redis;

    ApiController(RoomService service, RoomStore rooms, SongLibrary songs, PerformanceRepository performances, StringRedisTemplate redis) {
        this.service = service;
        this.rooms = rooms;
        this.songs = songs;
        this.performances = performances;
        this.redis = redis;
    }

    record RoomCode(String code) {
    }

    @GetMapping("/songs")
    List<Song> songs() {
        return songs.all();
    }

    @PostMapping("/rooms")
    @ResponseStatus(HttpStatus.CREATED)
    RoomCode create(HttpServletRequest request) {
        String key = "limit:rooms:" + request.getRemoteAddr() + ":" + System.currentTimeMillis() / 60_000;
        Long count = redis.opsForValue().increment(key);
        redis.expire(key, Duration.ofMinutes(2));
        if (count > ROOMS_PER_MINUTE) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many new rooms. Wait a minute.");
        }
        return new RoomCode(service.create().code());
    }

    @GetMapping("/rooms/{code}")
    RoomCode room(@PathVariable String code) {
        return rooms.find(code).map(room -> new RoomCode(room.code()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No room with this code."));
    }

    @GetMapping("/performances/{id}")
    PerformanceRepository.Saved performance(@PathVariable UUID id) {
        return performances.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No performance here."));
    }
}
