# Nusantara Ensemble

Play Indonesian instruments together, live, from anywhere. Bring any song, and it works out who should play what.

[![Deploy to Render](https://render.com/images/deploy-to-render-button.svg)](https://render.com/deploy?repo=https://github.com/novrelyaclara/nusantara-ensemble)

An angklung plays one note. To play a song, people have to share the notes between them. That's what makes it beautiful, and what makes it hard to arrange: a school with 40 angklungs and 25 students has to decide who holds which, so that nobody needs two at the same moment.

- **Arrange any song for any group.** Upload a MIDI file, choose the number of people, and print a part sheet for each of them in number notation. Someone is ill? Mark them as missing and see what changes.
- **Play it live.** Open a link, get your notes, and play in time with up to 40 people, each on their own phone. Notes are shared out again the moment someone joins or leaves.
- **Alone?** Add robots. They join over the same connections as people do.
- **Keep it.** A recording is packed into its own link, so it still plays when the server has forgotten it.

Angklung (West Java), tifa (Maluku and Papua) and gong are calculated in the browser. There are no sound files.

## Results

**Arranger**, on 8,877 pieces and 57,264 combinations of piece and group size, compared with dealing the angklungs out in order:

| | Folk songs (8,469) | Bach chorales (408) |
| --- | --- | --- |
| Notes lost, dealt out in order | 2.8% | 14.9% |
| Notes lost, arranged | **1.4%** | **5.0%** |
| Combinations that lose nothing | 67% → **83%** | 2% → **52%** |
| People needed to lose nothing, on average | 3.6 → **2.9** | 22.4 → **12.1** |

A note counts as lost when its player is still busy with another instrument, by the rules in `Playability.java`. That's a model, not a measurement of real players. [Full results and how they were made](benchmark/RESULTS.md).

**Server**, with simulated players on the same machine (2 virtual processors for everything, no network in between), for 60 seconds:

| Players | Notes delivered | Lost | Delay, median | Delay, 99% |
| --- | --- | --- | --- | --- |
| 1,000 in 25 rooms | 768,261 | 0 | 4 ms | 29 ms |
| 2,000 in 50 rooms | 1,494,753 | 0 | 25 ms | 380 ms |

Limited to the size of a free Render server (512 MB, a tenth of a processor), it played a whole song with 40 players, 5 of whom dropped out, and no note came too late.

## Put it online for free

1. Put this folder in a public GitHub repository.
2. Click **Deploy to Render** above, or in Render choose **New**, **Blueprint**, and pick the repository. (The button points to `novrelyaclara/nusantara-ensemble`. Change the address in this file if yours is called something else.)
3. Sign in with GitHub and confirm. The first build takes several minutes.

`render.yaml` holds all settings. The app then runs as one server without a database. Render's free servers sleep after 15 minutes without visitors, and the next visitor waits about a minute. Rooms end when the server sleeps or restarts. Shared recordings keep working, because they are in the link.

## Run it yourself

With everything, including Redis and PostgreSQL (needs Docker):

```
docker compose up --build
```

Or as a single server, as on Render (needs Java 21 and Maven):

```
mvn package
java -jar target/ensemble.jar --spring.profiles.active=standalone
```

Open <http://localhost:8080>.

## How a song is shared out

Two angklungs clash when one person can't play both: their notes overlap, or follow each other faster than a hand can change. The arranger builds a graph with an angklung at each point and the number of clashes on each line, and looks for the split into groups with the fewest clashes inside a group. This is balanced graph partitioning, which is NP-hard.

1. A greedy start places the most difficult angklungs first.
2. Simulated annealing improves it by moving and swapping.
3. Branch and bound then searches for anything better, and usually proves there is nothing. It did for 100.0% of the folk song cases and 99.7% of the chorales, in a few milliseconds each.
4. The result is played through note by note. If dealing in order loses less, that is used instead.

Tests compare the search with trying every possibility on 150 random cases. In a live room the same graph decides who takes over the notes of someone who leaves.

## How people far apart play in time

A message from Toronto to Jakarta and back takes around a quarter of a second. Musicians notice a tenth of that, so sending sound straight across can't work.

Instead the song repeats in rounds of about 18 seconds. You hear your own notes at once, and everyone else's **exactly one round later**. As long as the internet is faster than one round, it makes no difference how slow it is: everything lands on the beat. In round one a quiet guide plays, and after the last round everyone listens to what they just played.

This needs all devices to agree on the time. Each one measures its distance to the server clock with small pings and trusts the quickest. The servers all follow the Redis clock.

## What happens when someone drops out

The server gives their notes to whoever has the least to play, and moves nobody else's. If a player was doubling someone, they take over first. Tests run thousands of random arrivals and departures and check after each one that every part has a player and every player has a part.

A closed connection is noticed at once. A phone that goes silent is noticed after 7 seconds. Whoever comes back gets in as the same player.

## Architecture

```
phones ── WebSocket ──► server 1 ─┐
phones ── WebSocket ──► server 2 ─┼─► Redis        rooms, messages between servers, shared clock
phones ── WebSocket ──► server 3 ─┘
                            └───────► PostgreSQL   finished performances
```

- **Any server can serve any player.** Room state is in Redis, and changes reach all servers through Redis publish/subscribe.
- **No locks.** Each change names the version of the room it was based on. If someone else was faster, Redis refuses it and the server tries again.
- **No server is essential.** If one dies, its players reconnect to another, and the others look after the room.
- **Slow phones slow down nobody.** Every connection has its own queue and its own virtual thread.
- **Ending a song is safe to repeat.** Several servers may notice the end together, but it's stored once.

| Folder | What's in it |
| --- | --- |
| `src/main/java/.../arrange` | The arranger, the MIDI reader and the benchmark. Plain Java. |
| `src/main/java/.../store` | Where things are kept: Redis and PostgreSQL, or this server's memory |
| `src/main/java/.../room` | Rooms and sharing out parts. Plain Java, no framework in the rules. |
| `src/main/java/.../live` | WebSockets, clock, presence, messages between servers |
| `src/main/java/.../performance` | Scoring and storing |
| `src/main/resources/static` | The app: plain JavaScript modules, no build step |
| `src/main/resources/songs` | The songs |
| `benchmark` | Results, and the script that fetches the songs |
| `tools` | Simulated players and the load test |
| `deploy` | Kubernetes files, Prometheus and Grafana |

## Tests

```
docker compose up -d postgres redis
TEST_DATABASE_URL=jdbc:postgresql://localhost:5432/ensemble mvn verify
node --test src/test/js/*.test.js
```

The live tests start two complete servers against a real Redis and PostgreSQL, connect 30 players, and stop one server mid-song. Others run the single server without either.

For a larger rehearsal against a running app, with measurements at the end:

```
node tools/bots.js --players 30 --drop 10 --start
```

For the load test, start the server with `ROOMS_PER_MINUTE=1000`, then:

```
node tools/load.js --rooms 25 --players 40 --workers 4
```

To repeat the benchmark without installing anything, run **Benchmark** in the repository's Actions tab. The songs come from the Essen collection and the chorales in [music21](https://www.music21.org). They aren't included here, because the terms of the Essen collection are unclear.

## Add a song

Put a JSON file in `src/main/resources/songs`. `parts` lists what can be played (`midi` is the pitch of an angklung), and `tracks` gives each part its notes as `[beat, length]`. The server checks the file when it starts and says what's wrong if it can't be played.

Only add songs that are free to use. The two included ones were written for this project.

## Add an instrument

1. Add its name to `Instrument.java`.
2. Add its sound to `static/js/sound.js`, as a function that calculates samples.
3. Draw it in `instrument()` in `static/js/dom.js`, and give it an orbit in `static/js/stage.js`.

## Monitoring

`docker compose --profile monitoring up --build`, then open <http://localhost:3000> for players connected, notes per second, note delay and handover time.

## Kubernetes

Replace `OWNER` and `ensemble.example.com` in `deploy/k8s/app.yaml`, then:

```
kubectl create secret generic ensemble-database --from-literal=password=CHOOSE_ONE
kubectl apply -f deploy/k8s
```

The image is published by the CI workflow to GitHub's registry. Make the package public, or add a pull secret.

## Limits

- The angklung and gong are in standard Western tuning. Real gongs, and the scale that "Ombak Timur" is inspired by, are tuned differently from place to place.
- Sounds are simplified. They have not been checked by a player of these instruments.
- The arranger assumes one person can change angklungs in 0.4 seconds and can't play two at once. Real groups differ, and skilled players hold several.
- The key on part sheets is a guess, right for about 4 in 5 folk songs. It can be changed before printing.
- There are no accounts. Anyone with a room's code can join it.
- A room closes three hours after its last change.

## License

[MIT](LICENSE). The font, Plus Jakarta Sans, is under the [SIL Open Font License](src/main/resources/static/fonts/OFL.txt).
