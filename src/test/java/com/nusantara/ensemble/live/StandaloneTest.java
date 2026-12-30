package com.nusantara.ensemble.live;

import com.nusantara.ensemble.EnsembleApplication;
import com.nusantara.ensemble.room.Room;
import com.nusantara.ensemble.room.RoomStore;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The way it runs on free hosting: one server, no Redis, no database. */
class StandaloneTest {
    private static ConfigurableApplicationContext server;
    private static int port;
    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeAll
    static void start() {
        server = new SpringApplicationBuilder(EnsembleApplication.class).profiles("standalone")
                // Addresses where nothing listens prove that neither is needed.
                .run("--server.port=0", "--spring.data.redis.url=redis://localhost:1", "--spring.datasource.url=jdbc:postgresql://localhost:1/none");
        port = ((WebServerApplicationContext) server).getWebServer().getPort();
    }

    @AfterAll
    static void stop() {
        server.close();
    }

    private record Answer(int status, JsonNode body) {
    }

    private Answer call(HttpRequest.Builder request) throws Exception {
        var response = http.send(request.build(), BodyHandlers.ofString());
        return new Answer(response.statusCode(), JsonMapper.builder().build().readTree(response.body()));
    }

    private HttpRequest.Builder to(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
    }

    private Answer upload(String path, byte[] file, Map<String, String> fields) throws Exception {
        String boundary = "edge";
        var body = new ByteArrayOutputStream();
        for (var field : fields.entrySet()) {
            body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + field.getKey() + "\"\r\n\r\n" + field.getValue() + "\r\n").getBytes(StandardCharsets.UTF_8));
        }
        if (file != null) {
            body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"Lagu Kita.mid\"\r\n\r\n").getBytes(StandardCharsets.UTF_8));
            body.writeBytes(file);
            body.writeBytes("\r\n".getBytes(StandardCharsets.UTF_8));
        }
        body.writeBytes(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return call(to(path).header("Content-Type", "multipart/form-data; boundary=" + boundary).POST(BodyPublishers.ofByteArray(body.toByteArray())));
    }

    /** One track at 120 beats a minute: the scale of C, one note per beat, for eight bars. */
    private static byte[] scale() {
        int[] pitches = {60, 62, 64, 65, 67, 69, 71, 72};
        var track = new ByteArrayOutputStream();
        for (int i = 0; i < 32; i++) {
            track.writeBytes(new byte[]{0, (byte) 0x90, (byte) pitches[i % 8], 80, 96, (byte) 0x80, (byte) pitches[i % 8], 0});
        }
        track.writeBytes(new byte[]{0, (byte) 0xFF, 0x2F, 0});
        var file = new ByteArrayOutputStream();
        file.writeBytes(new byte[]{'M', 'T', 'h', 'd', 0, 0, 0, 6, 0, 0, 0, 1, 0, 96, 'M', 'T', 'r', 'k', 0, 0, (byte) (track.size() >> 8), (byte) track.size()});
        file.writeBytes(track.toByteArray());
        return file.toByteArray();
    }

    @Test
    void anUploadedSongIsArrangedPlayedScoredAndReplayed() throws Exception {
        Answer arranged = upload("/api/arrangements", scale(), Map.of("people", "3"));
        assertThat(arranged.status).isEqualTo(200);
        assertThat(arranged.body.path("title").asString("")).isEqualTo("Lagu Kita");
        assertThat(arranged.body.path("players").size()).isEqualTo(3);
        assertThat(arranged.body.path("result").path("notes").asInt()).isEqualTo(32);
        assertThat(arranged.body.path("result").path("lost").asInt()).isZero();
        assertThat(arranged.body.path("key").path("tonic").asInt()).isZero();

        Answer missing = upload("/api/arrangements", scale(), Map.of("people", "3", "absent", "0,1"));
        assertThat(missing.body.path("players").get(0).size()).isZero();
        assertThat(missing.body.path("players").get(2).size()).isEqualTo(8);

        Answer song = upload("/api/songs", scale(), Map.of("firstBar", "2", "bars", "4"));
        assertThat(song.status).isEqualTo(201);
        String songId = song.body.path("id").asString("");
        assertThat(upload("/api/songs", scale(), Map.of("firstBar", "2", "bars", "4")).body.path("id").asString("")).isEqualTo(songId);
        assertThat(call(to("/api/songs/" + songId)).body.path("tracks").path("C4").size()).isEqualTo(2);

        String code = call(to("/api/rooms?songId=" + songId).POST(BodyPublishers.noBody())).body.path("code").asString("");
        TestPlayer ani = TestPlayer.join(port, code, "Ani");
        TestPlayer budi = TestPlayer.join(port, code, "Budi");
        ani.awaitRoom(room -> room.path("players").size() == 2);
        ani.send(Map.of("type", "start"));
        budi.awaitRoom(room -> room.path("phase").asString("").equals("PLAYING"));
        RoomStore rooms = server.getBean(RoomStore.class);
        rewind(rooms, code, 5_500);
        String mine = ani.room.path("parts").properties().stream().filter(e -> e.getValue().get(0).asString("").equals(ani.id)).findFirst().orElseThrow().getKey();
        ani.send(Map.of("type", "hit", "part", mine, "round", 0, "at", 0));
        budi.await(m -> m.path("type").asString("").equals("hit"));
        rewind(rooms, code, 60_000);
        budi.awaitRoom(room -> room.path("phase").asString("").equals("FINISHED"));
        Answer saved = call(to("/api/performances/" + budi.room.path("performance").path("id").asString("")));
        assertThat(saved.status).isEqualTo(200);
        assertThat(saved.body.path("song").path("title").asString("")).isEqualTo("Lagu Kita");
        assertThat(saved.body.path("hits").size()).isEqualTo(1);
    }

    private static void rewind(RoomStore rooms, String code, long ms) {
        rooms.update(code, r -> new Room(r.code(), r.version(), r.songId(), r.phase(), r.hostId(), r.players(), r.away(),
                r.parts(), new Room.Performance(r.performance().id(), r.performance().startAt() - ms, 0, List.of())));
    }

    @Test
    void mistakesGetClearAnswers() throws Exception {
        assertThat(upload("/api/arrangements", "not music".getBytes(StandardCharsets.UTF_8), Map.of("people", "3")).status).isEqualTo(400);
        assertThat(upload("/api/arrangements", scale(), Map.of("people", "0")).status).isEqualTo(400);
        assertThat(upload("/api/arrangements", scale(), Map.of("people", "3", "absent", "7")).status).isEqualTo(400);
        assertThat(upload("/api/arrangements", scale(), Map.of("people", "3", "absent", "0,1,2")).status).isEqualTo(400);
        assertThat(upload("/api/arrangements", scale(), Map.of("people", "3", "low", "90", "high", "50")).status).isEqualTo(400);
        assertThat(upload("/api/arrangements", scale(), Map.of("people", "3", "tracks", "9")).status).isEqualTo(400);
        assertThat(upload("/api/arrangements", scale(), Map.of("people", "many")).status).isEqualTo(400);
        assertThat(upload("/api/arrangements", null, Map.of("people", "3")).status).isEqualTo(400);
        assertThat(upload("/api/songs", scale(), Map.of("firstBar", "90", "bars", "4")).body.path("detail").asString("")).contains("no notes");
        assertThat(upload("/api/songs", scale(), Map.of("firstBar", "0", "bars", "1")).body.path("detail").asString("")).contains("more bars");
        assertThat(upload("/api/songs", new byte[600 * 1024], Map.of("firstBar", "0", "bars", "4")).status).isEqualTo(413);
        assertThat(call(to("/api/rooms?songId=nope").POST(BodyPublishers.noBody())).status).isEqualTo(400);
        assertThat(call(to("/api/songs/nope")).status).isEqualTo(404);
    }

    @Test
    void onlyThePublicPagesAreReachable() throws Exception {
        assertThat(http.send(to("/api/health").build(), BodyHandlers.ofString()).body()).isEqualTo("ok");
        assertThat(http.send(to("/arrange").build(), BodyHandlers.ofString()).body()).contains("<html");
        assertThat(http.send(to("/actuator/prometheus").build(), BodyHandlers.ofString()).statusCode()).isEqualTo(404);
    }
}
