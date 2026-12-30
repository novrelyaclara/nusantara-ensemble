// Fills many rooms at once and measures how long notes take. Needs Node 22 or newer, nothing to install.
// Start the server with ROOMS_PER_MINUTE=1000 first, and never aim this at a server that isn't yours.
//
//   node tools/load.js --rooms 25 --players 40 --seconds 60
//   --workers N   processes to share the simulated players, so they don't slow down each other (default 1)
import { fork } from 'node:child_process';
import { parseArgs } from 'node:util';
import { Robot } from '../src/main/resources/static/js/robot.js';
import { Listener, openRoom, songLoader, until } from './shared.js';

const { values } = parseArgs({ options: {
  url: { type: 'string', default: 'http://localhost:8080' }, rooms: { type: 'string', default: '10' }, players: { type: 'string', default: '40' },
  seconds: { type: 'string', default: '60' }, workers: { type: 'string', default: '1' }, worker: { type: 'boolean', default: false },
} });
const [rooms, players, seconds, workers] = [values.rooms, values.players, values.seconds, values.workers].map(Number);

if (workers > 1) {
  const share = Array.from({ length: workers }, (_, i) => Math.floor((rooms + i) / workers)).filter((n) => n > 0);
  const reports = await Promise.all(share.map((n) => new Promise((resolve, reject) => {
    const child = fork(process.argv[1], ['--url', values.url, '--rooms', n, '--players', players, '--seconds', seconds, '--worker'].map(String));
    child.on('message', resolve);
    child.on('exit', (status) => status && reject(new Error('A worker failed')));
  })));
  const sum = (pick) => reports.reduce((total, r) => total + pick(r), 0);
  print({
    rooms, players: sum((r) => r.players), seconds, lostPlayers: sum((r) => r.lostPlayers), notesSent: sum((r) => r.notesSent), notesDelivered: sum((r) => r.notesDelivered),
    deliveriesPerSecond: sum((r) => r.deliveriesPerSecond), missing: sum((r) => r.missing), deliveredTooLateToPlay: sum((r) => r.deliveredTooLateToPlay),
    delayMsOfSlowestWorker: { median: Math.max(...reports.map((r) => r.delayMs.median)), p99: Math.max(...reports.map((r) => r.delayMs.p99)), worst: Math.max(...reports.map((r) => r.delayMs.worst)) },
  });
} else {
  const listener = new Listener();
  listener.count(false);
  const loadSong = songLoader(values.url);
  const groups = [];
  for (let r = 0; r < rooms; r++) {
    const code = await openRoom(values.url);
    const group = Array.from({ length: players }, (_, index) => new Robot({ urls: [values.url], code, index, loadSong }));
    group.forEach((robot) => listener.follow(robot));
    groups.push(group);
    // One room after another, like people arriving, rather than all in the same instant.
    await until(() => group.every((b) => b.room?.players.length === players && b.clock.ready), 'a room to fill', 60_000);
    // Rooms start at different points of the song, so the load is even.
    const host = group.find((b) => b.room.hostId === b.id);
    host.addEventListener('room', ({ detail }) => detail.phase === 'FINISHED' && setTimeout(() => host.send({ type: 'start' }), 500));
    host.send({ type: 'start' });
  }
  await until(() => groups.every((g) => g[0].room.phase !== 'LOBBY'), 'every room to start', 60_000);
  await new Promise((resolve) => setTimeout(resolve, 6000));
  listener.count(true);
  await new Promise((resolve) => setTimeout(resolve, seconds * 1000));
  listener.count(false);
  await new Promise((resolve) => setTimeout(resolve, 3000)); // Let the last notes arrive.
  const report = listener.report();
  const all = groups.flat();
  const result = {
    rooms, players: all.length, seconds, lostPlayers: groups.reduce((n, g) => n + players - g[0].room.players.length, 0), notesSent: report.notesSent, notesDelivered: report.notesDelivered,
    deliveriesPerSecond: Math.round(report.notesDelivered / seconds),
    missing: report.notesSent * (players - 1) - report.notesDelivered, deliveredTooLateToPlay: report.deliveredTooLateToPlay, delayMs: report.delayMs,
  };
  if (values.worker) process.send(result, () => process.exit(0));
  else print(result);
}

function print(result) {
  console.log(JSON.stringify(result, null, 2));
  process.exit(0);
}
