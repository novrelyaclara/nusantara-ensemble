# Nusantara Ensemble

Play Indonesian instruments together, live, from anywhere.

An angklung plays one note. To play a song, people have to share the notes between them. This app does the same with phones: open a link, get your notes, and play in time with everyone else.

- Angklung (West Java), tifa (Maluku and Papua) and gong, with sounds calculated in the browser. There are no recordings.
- 1 to 40 players. Notes are shared out again the moment someone joins or leaves.
- Every performance is saved and can be replayed from a link.

## Try it

You need Docker. In a GitHub Codespace it's already there.

```
docker compose up --build
```

Open <http://localhost:8080>. To hear a full group on your own, start a room and send in some simulated players (needs Node 22):

```
node tools/bots.js --room YOURCODE --players 5
```

To invite friends to a Codespace, open the **Ports** tab, right-click port 8080, set **Port Visibility** to **Public**, and share the address.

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
| `src/main/java/.../room` | Rooms and sharing out parts. Plain Java, no framework in the rules. |
| `src/main/java/.../live` | WebSockets, clock, presence, messages between servers |
| `src/main/java/.../performance` | Scoring and storing |
| `src/main/resources/static` | The app: plain JavaScript modules, no build step |
| `src/main/resources/songs` | The songs |
| `deploy` | Kubernetes files, Prometheus and Grafana |

## Tests

```
docker compose up -d postgres redis
TEST_DATABASE_URL=jdbc:postgresql://localhost:5432/ensemble mvn verify
node --test src/test/js/*.test.js
```

The live tests start two complete servers against a real Redis and PostgreSQL, connect 30 players, and stop one server mid-song.

For a larger rehearsal against a running app, with measurements at the end:

```
node tools/bots.js --players 30 --drop 10 --start
```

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
- There are no accounts. Anyone with a room's code can join it.
- A room closes three hours after its last change.

## License

[MIT](LICENSE). The font, Plus Jakarta Sans, is under the [SIL Open Font License](src/main/resources/static/fonts/OFL.txt).
