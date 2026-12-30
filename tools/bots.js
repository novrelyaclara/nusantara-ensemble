// Fills a room with simulated players over real connections. Needs Node 22 or newer, nothing to install.
//
//   node tools/bots.js --room ABCDE --players 5            play along with you
//   node tools/bots.js --players 30 --drop 10 --start      open a room, start, and drop 10 mid-song
//   --url URL     default http://localhost:8080. Repeat with commas to spread players over servers.
//   --sloppy MS   how far off the beat they play (default 60)
import { parseArgs } from 'node:util';
import { roundMs } from '../src/main/resources/static/js/music.js';
import { Robot } from '../src/main/resources/static/js/robot.js';
import { Listener, openRoom, songLoader, until } from './shared.js';

const { values } = parseArgs({ options: {
  url: { type: 'string', default: 'http://localhost:8080' }, room: { type: 'string' }, players: { type: 'string', default: '5' },
  drop: { type: 'string', default: '0' }, sloppy: { type: 'string', default: '60' }, start: { type: 'boolean', default: false },
} });
const urls = values.url.split(',');
const drop = Number(values.drop);
const code = values.room ?? await openRoom(urls[0]);
console.log(`Room ${code}`);

const listener = new Listener();
const loadSong = songLoader(urls[0]);
const bots = Array.from({ length: Number(values.players) }, (_, index) => new Robot({ urls, code, index, loadSong, sloppy: Number(values.sloppy) }));
bots.forEach((bot) => listener.follow(bot));
bots[0].addEventListener('problem', ({ detail }) => console.log(detail));

await until(() => bots.every((b) => b.room && b.clock.ready), 'everyone to join');
console.log(`${bots.length} players joined`);
if (values.start) {
  await until(() => bots[0].room.players.length >= bots.length, 'a full room');
  bots.find((b) => b.room.hostId === b.id).send({ type: 'start' });
}
console.log(values.start ? 'Starting' : 'Waiting for the host to start');
await until(() => bots[0].room.phase === 'PLAYING', 'the song to start', 3_600_000);
const { song } = bots[0];
const length = roundMs(song);

let handoverMs = null;
if (drop > 0) {
  await until(() => bots[0].clock.toShared(performance.now()) > bots[0].room.performance.startAt + length * 1.3, 'round 2', 120_000);
  const leaving = bots.slice(-drop);
  const gone = new Set(leaving.map((b) => b.id));
  const droppedAt = performance.now();
  leaving.forEach((b) => b.vanish());
  console.log(`${drop} players dropped out`);
  await until(() => !bots[0].room.players.some((p) => gone.has(p.id)) && Object.values(bots[0].room.parts).every((p) => p.length > 0), 'their parts to be taken over', 30_000, 1);
  handoverMs = Math.round(performance.now() - droppedAt);
}
await until(() => bots[0].room.phase === 'FINISHED', 'the end', length * (song.rounds + 2) + 60_000);

const clocks = bots.filter((b) => b.alive).map((b) => b.clock.toShared(0));
console.log(JSON.stringify({
  players: bots.length, dropped: drop, handoverMs, ...listener.report(),
  clockSpreadMs: Math.round((Math.max(...clocks) - Math.min(...clocks)) * 10) / 10,
  roundScores: bots[0].room.performance.roundScores, recording: `${urls[0]}/replay/${bots[0].room.performance.id}`,
}, null, 2));
process.exit(0);
