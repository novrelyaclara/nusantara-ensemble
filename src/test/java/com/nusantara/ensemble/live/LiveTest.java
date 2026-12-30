package com.nusantara.ensemble.live;

import com.nusantara.ensemble.EnsembleApplication;
import com.nusantara.ensemble.performance.PerformanceRepository;
import com.nusantara.ensemble.room.Room;
import com.nusantara.ensemble.room.RoomStore;
import com.nusantara.ensemble.song.Song;
import com.nusantara.ensemble.song.SongLibrary;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import tools.jackson.databind.JsonNode;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** Two complete servers sharing a real Redis and PostgreSQL, with players connected to both. */
class LiveTest {
    private final List<ConfigurableApplicationContext> servers = new ArrayList<>();
    private ConfigurableApplicationContext first;
    private ConfigurableApplicationContext second;

    private ConfigurableApplicationContext server() {
        String database = System.getenv().getOrDefault("TEST_DATABASE_URL", "jdbc:postgresql://localhost:5432/ensemble_test");
        var context = new SpringApplicationBuilder(EnsembleApplication.class).properties(Map.of("spring.jmx.enabled", "false"))
                .run("--server.port=0", "--management.server.port=0", "--ensemble.silence-ms=2500", "--spring.datasource.url=" + database);
        servers.add(context);
        return context;
    }

    @BeforeEach
    void start() {
        first = server();
        second = server();
    }

    @AfterEach
    void stop() {
        servers.forEach(ConfigurableApplicationContext::close);
    }

    private static int port(ConfigurableApplicationContext server) {
        return ((WebServerApplicationContext) server).getWebServer().getPort();
    }

    private String newRoom() {
        return first.getBean(RoomService.class).create().code();
    }

    private Song song() {
        return first.getBean(SongLibrary.class).get(SongLibrary.FIRST_SONG);
    }

    private static boolean whole(JsonNode room, int players) {
        if (room.path("players").size() != players) {
            return false;
        }
        for (JsonNode holders : room.path("parts")) {
            if (holders.isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private static String partOf(TestPlayer player) {
        return player.room.path("parts").properties().stream().filter(entry -> entry.getValue().valueStream()
                .anyMatch(id -> id.asString("").equals(player.id))).findFirst().orElseThrow().getKey();
    }

    /** Pretend the song started earlier, so tests don't wait through it. */
    private void rewind(String code, long ms) {
        first.getBean(RoomStore.class).update(code, r -> new Room(r.code(), r.version(), r.songId(), r.phase(), r.hostId(), r.players(), r.away(),
                r.parts(), new Room.Performance(r.performance().id(), r.performance().startAt() - ms, 0, List.of())));
    }

    @Test
    void playersOnDifferentServersHearEachOther() throws Exception {
        String code = newRoom();
        TestPlayer ani = TestPlayer.join(port(first), code, "Ani");
        TestPlayer budi = TestPlayer.join(port(second), code, "Budi");
        ani.awaitRoom(room -> whole(room, 2));
        ani.send(Map.of("type", "start"));
        budi.awaitRoom(room -> room.path("phase").asString("").equals("PLAYING"));
        rewind(code, 6_000);
        ani.send(Map.of("type", "hit", "part", partOf(ani), "round", 0, "at", 700));
        JsonNode hit = budi.await(m -> m.path("type").asString("").equals("hit")).path("hit");
        assertThat(hit.path("player").asString("")).isEqualTo(ani.id);
        assertThat(hit.path("at").asInt()).isEqualTo(700);
    }

    @Test
    void thirtyPlayersSurviveAServerBeingKilledMidSong() throws Exception {
        String code = newRoom();
        List<TestPlayer> stay = new ArrayList<>();
        List<TestPlayer> lose = new ArrayList<>();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var joining = new ArrayList<java.util.concurrent.Future<?>>();
            for (int i = 0; i < 30; i++) {
                int n = i;
                joining.add(pool.submit(() -> {
                    TestPlayer player = TestPlayer.join(port(n % 2 == 0 ? first : second), code, "Player " + n);
                    synchronized (stay) {
                        (n % 2 == 0 ? stay : lose).add(player);
                    }
                    return null;
                }));
            }
            for (var each : joining) {
                each.get();
            }
        }
        stay.getFirst().awaitRoom(room -> whole(room, 30));
        String host = stay.getFirst().room.path("hostId").asString("");
        for (TestPlayer player : stay) {
            player.send(Map.of("type", "start")); // Only the host's counts.
        }
        for (TestPlayer player : lose) {
            player.send(Map.of("type", "start"));
        }
        stay.getFirst().awaitRoom(room -> room.path("phase").asString("").equals("PLAYING"));
        assertThat(host).isNotEmpty();

        second.close();
        // Half of the lost players reconnect to the server that is left, as the app does. The others never return.
        for (int i = 0; i < 7; i++) {
            TestPlayer old = lose.get(i);
            TestPlayer back = TestPlayer.connect(port(first), code);
            back.send(Map.of("type", "join", "name", "Back " + i, "playerId", old.id, "secret", old.secret));
            back.awaitJoined();
            assertThat(back.id).isEqualTo(old.id);
            keepAlive(back);
            stay.add(back);
        }
        stay.forEach(LiveTest::keepAlive);
        for (TestPlayer player : stay) {
            player.awaitRoom(room -> whole(room, 22));
        }
        assertThat(stay.getFirst().room.path("phase").asString("")).isEqualTo("PLAYING");
    }

    private static void keepAlive(TestPlayer player) {
        Thread.ofVirtual().start(() -> {
            while (!player.closed) {
                try {
                    player.send(Map.of("type", "ping", "sent", 1));
                    Thread.sleep(500);
                } catch (Exception e) {
                    return; // The test is over.
                }
            }
        });
    }

    @Test
    void aSilentPlayerIsReplacedAndMayReturn() throws Exception {
        String code = newRoom();
        TestPlayer ani = TestPlayer.join(port(first), code, "Ani");
        TestPlayer budi = TestPlayer.join(port(second), code, "Budi");
        ani.awaitRoom(room -> whole(room, 2));
        keepAlive(ani);
        ani.awaitRoom(room -> whole(room, 1)); // Budi never pings, like a phone that was put away.
        budi.send(Map.of("type", "ping", "sent", 1));
        budi.await(m -> m.path("type").asString("").equals("rejoin"));
        budi.received.clear();
        budi.send(Map.of("type", "join", "name", "Budi", "playerId", budi.id, "secret", budi.secret));
        String before = budi.id;
        budi.awaitJoined();
        assertThat(budi.id).isEqualTo(before);
        ani.awaitRoom(room -> whole(room, 2));
    }

    @Test
    void aFinishedSongIsScoredAndSavedOnce() throws Exception {
        String code = newRoom();
        TestPlayer ani = TestPlayer.join(port(first), code, "Ani");
        TestPlayer budi = TestPlayer.join(port(second), code, "Budi");
        keepAlive(ani);
        keepAlive(budi);
        ani.send(Map.of("type", "start"));
        ani.awaitRoom(room -> room.path("phase").asString("").equals("PLAYING"));
        rewind(code, 5_500);
        ani.send(Map.of("type", "hit", "part", partOf(ani), "round", 0, "at", 0));
        ani.await(m -> m.path("type").asString("").equals("hit"));
        rewind(code, 4 * song().roundMs());
        budi.awaitRoom(room -> room.path("phase").asString("").equals("FINISHED"));
        UUID id = UUID.fromString(budi.room.path("performance").path("id").asString(""));
        var saved = first.getBean(PerformanceRepository.class).find(id).orElseThrow();
        assertThat(saved.players()).containsExactly("Ani", "Budi");
        assertThat(saved.hits()).hasSize(1);
        first.getBean(PerformanceRepository.class).save(saved); // A second server doing the same must be harmless.
        assertThat(second.getBean(PerformanceRepository.class).find(id).orElseThrow().hits()).hasSize(1);
        var response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://localhost:" + port(second) + "/api/performances/" + id)).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("Budi").doesNotContain(ani.id).doesNotContain("secret");
    }

    @Test
    void concurrentChangesAreNeverLost() throws Exception {
        RoomStore a = first.getBean(RoomStore.class);
        RoomStore b = second.getBean(RoomStore.class);
        String code = newRoom();
        AtomicInteger seen = new AtomicInteger();
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 40; i++) {
                String id = "p" + i;
                RoomStore store = i % 2 == 0 ? a : b;
                pool.submit(() -> {
                    store.update(code, room -> room.join(new com.nusantara.ensemble.room.Player(id, id, "s", "c", null), song()));
                    seen.incrementAndGet();
                });
            }
        }
        assertThat(seen.get()).isEqualTo(40);
        assertThat(a.find(code).orElseThrow().players()).hasSize(40);
        assertThat(a.find(code).orElseThrow().version()).isEqualTo(40);
    }

    @Test
    void badInputGetsAnAnswerNotACrash() throws Exception {
        TestPlayer lost = TestPlayer.connect(port(first), "ZZZZZ");
        lost.send(Map.of("type", "join", "name", "Ani"));
        assertThat(lost.await(m -> m.path("type").asString("").equals("problem")).path("message").asString("")).contains("doesn't exist");

        String code = newRoom();
        TestPlayer ani = TestPlayer.join(port(first), code, "  A\u0000ni\u202E   the very long-winded  ");
        assertThat(ani.room.path("players").get(0).path("name").asString("")).isEqualTo("Ani the very long-wi");
        ani.sendRaw("not json");
        ani.sendRaw("[1,2]");
        ani.send(Map.of("type", "hit", "part", "nope", "round", -5, "at", 1));
        TestPlayer budi = TestPlayer.join(port(first), code, "Budi");
        budi.send(Map.of("type", "start"));
        assertThat(budi.await(m -> m.path("type").asString("").equals("problem")).path("message").asString("")).contains("host");
        TestPlayer thief = TestPlayer.connect(port(first), code);
        thief.send(Map.of("type", "join", "name", "Eve", "playerId", ani.id, "secret", "guess"));
        thief.awaitJoined();
        assertThat(thief.id).isNotEqualTo(ani.id);
        ani.send(Map.of("type", "ping", "sent", 5));
        ani.await(m -> m.path("type").asString("").equals("pong"));
    }
}
