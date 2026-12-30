// Fills a room with simulated players over real connections. Needs Node 22 or newer, nothing to install.
//
//   node tools/bots.js --room ABCDE --players 5            play along with you
//   node tools/bots.js --players 30 --drop 10 --start      open a room, start, and drop 10 mid-song
//   --url URL     default http://localhost:8080. Repeat with commas to spread players over servers.
//   --sloppy MS   how far off the beat they play (default 60)
import { SharedClock } from '../src/main/resources/static/js/clock.js';
import { notesOf, roundMs } from '../src/main/resources/static/js/music.js';
import { parseArgs } from 'node:util';

const { values } = parseArgs({ options: {
  url: { type: 'string', default: 'http://localhost:8080' }, room: { type: 'string' }, players: { type: 'string', default: '5' },
  drop: { type: 'string', default: '0' }, sloppy: { type: 'string', default: '60' }, start: { type: 'boolean', default: false }, seed: { type: 'string', default: '1' },
} });
const urls = values.url.split(',');
const NAMES = ['Sari', 'Budi', 'Ani', 'Dewi', 'Rizky', 'Putu', 'Made', 'Intan', 'Agus', 'Wulan', 'Yohan', 'Maria', 'Fajar', 'Ratna', 'Joko'];
const songs = await (await fetch(`${urls[0]}/api/songs`)).json();
const code = values.room ?? (await (await fetch(`${urls[0]}/api/rooms`, { method: 'POST' })).json()).code;
if (!code) throw new Error('Could not open a room. Is the server running?');
console.log(`Room ${code}`);

const stats = { sent: 0, received: 0, late: 0, delays: [], handovers: [], spread: [] };
let dropping = null;

class Bot {
  clock = new SharedClock();
  room = null;
  alive = true;
  played = new Set();
  heard = new Map();

  constructor(index) {
    this.name = `${NAMES[index % NAMES.length]}${index >= NAMES.length ? ` ${Math.floor(index / NAMES.length) + 1}` : ''}`;
    this.url = urls[index % urls.length];
    this.connect();
  }

  connect() {
    const target = this.url.replace(/^http/, 'ws');
    this.socket = new WebSocket(`${target}/live/${code}`);
    this.socket.onopen = () => {
      this.send({ type: 'join', name: this.name, playerId: this.id, secret: this.secret });
      for (let i = 0; i < 6; i++) setTimeout(() => this.ping(), i * 60);
      this.timers = [setInterval(() => this.ping(), 2000), setInterval(() => this.play(), 10)];
    };
    this.socket.onmessage = (event) => this.receive(JSON.parse(event.data));
    this.socket.onclose = () => {
      this.timers?.forEach(clearInterval);
      if (!this.alive) return;
      this.url = urls[(urls.indexOf(this.url) + 1) % urls.length]; // Try the next server, like a load balancer would.
      setTimeout(() => this.connect(), 300);
    };
    this.socket.onerror = () => {}; // A close event always follows and handles it.
  }

  send(message) {
    if (this.socket.readyState === WebSocket.OPEN) this.socket.send(JSON.stringify(message));
  }

  ping() {
    this.send({ type: 'ping', sent: performance.now() });
  }

  receive(message) {
    if (message.type === 'pong') this.clock.sample(message.sent, performance.now(), message.time);
    else if (message.type === 'rejoin') this.send({ type: 'join', name: this.name, playerId: this.id, secret: this.secret });
    else if (message.type === 'joined') {
      this.id = message.playerId;
      this.secret = message.secret;
      this.update(message.room);
    } else if (message.type === 'room') this.update(message);
    else if (message.type === 'hit' && message.hit.player !== this.id) {
      const song = songs.find((s) => s.id === this.room.songId);
      const due = this.room.performance.startAt + (message.hit.round + 1) * roundMs(song) + message.hit.at;
      const now = this.clock.toShared(performance.now());
      stats.received++;
      if (now > due) stats.late++;
      stats.delays.push(now - (due - roundMs(song)));
    } else if (message.type === 'problem') console.log(`${this.name}: ${message.message}`);
  }

  update(room) {
    if (!this.room || room.version > this.room.version) this.room = room;
    if (dropping && this === bots[0] && !room.players.some((p) => dropping.ids.has(p.id)) && Object.values(room.parts).every((p) => p.length > 0)) {
      stats.handovers.push(performance.now() - dropping.at);
      dropping = null;
    }
  }

  play() {
    if (this.room?.phase !== 'PLAYING' || !this.clock.ready) return;
    const song = songs.find((s) => s.id === this.room.songId);
    const elapsed = this.clock.toShared(performance.now()) - this.room.performance.startAt;
    const round = Math.floor(elapsed / roundMs(song));
    if (round < 0 || round >= song.rounds) return;
    for (const part of song.parts) {
      if (!this.room.parts[part.id].includes(this.id)) continue;
      notesOf(song, part.id).forEach((note, n) => {
        const key = `${this.room.performance.id}:${part.id}:${round}:${n}`;
        const at = elapsed - round * roundMs(song);
        const wobble = (Math.sin(n * 12.9898 + this.name.length * 78.233 + round) * 43758.5453 % 1) * Number(values.sloppy);
        if (this.played.has(key) || at < note.at + wobble || at > note.at + 180) return;
        this.played.add(key);
        this.send({ type: 'hit', part: part.id, round, at: Math.round(at) });
        stats.sent++;
      });
    }
  }

  quit() {
    this.alive = false;
    this.socket.close();
  }
}

const bots = Array.from({ length: Number(values.players) }, (_, i) => new Bot(i));
const until = async (condition, what, limit = 30000) => {
  const deadline = performance.now() + limit;
  while (!condition()) {
    if (performance.now() > deadline) throw new Error(`Gave up waiting for ${what}`);
    await new Promise((resolve) => setTimeout(resolve, 50));
  }
};
await until(() => bots.every((b) => b.room && b.clock.ready), 'everyone to join');
console.log(`${bots.length} players joined`);
if (values.start) {
  await until(() => bots[0].room.players.length >= bots.length, 'a full room');
  bots.forEach((b) => b.room.hostId === b.id && b.send({ type: 'start' }));
}
console.log(values.start ? 'Starting' : 'Waiting for the host to start');
await until(() => bots[0].room.phase === 'PLAYING', 'the song to start', 3_600_000);
const song = songs.find((s) => s.id === bots[0].room.songId);
const length = roundMs(song);

if (Number(values.drop) > 0) {
  await until(() => bots[0].clock.toShared(performance.now()) > bots[0].room.performance.startAt + length * 1.3, 'round 2', 120_000);
  const leaving = bots.slice(-Number(values.drop));
  dropping = { at: performance.now(), ids: new Set(leaving.map((b) => b.id)) };
  leaving.forEach((b) => b.quit());
  console.log(`${leaving.length} players dropped out`);
}
await until(() => bots[0].room.phase === 'FINISHED', 'the end', length * (song.rounds + 2) + 60_000);

const sorted = stats.delays.sort((a, b) => a - b);
const percentile = (p) => (sorted.length ? Math.round(sorted[Math.min(sorted.length - 1, Math.floor(sorted.length * p))]) : null);
const clocks = bots.filter((b) => b.alive).map((b) => b.clock.toShared(0));
const result = {
  players: bots.length, dropped: Number(values.drop), notesSent: stats.sent, notesDelivered: stats.received,
  deliveredTooLateToPlay: stats.late, delayMs: { median: percentile(0.5), p99: percentile(0.99) },
  handoverMs: stats.handovers.map(Math.round), clockSpreadMs: Math.round((Math.max(...clocks) - Math.min(...clocks)) * 10) / 10,
  roundScores: bots[0].room.performance.roundScores, recording: `${urls[0]}/replay/${bots[0].room.performance.id}`,
};
console.log(JSON.stringify(result, null, 2));
process.exit(0);
