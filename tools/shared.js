import { roundMs } from '../src/main/resources/static/js/music.js';

export async function until(condition, what, limit = 30_000, every = 50) {
  const deadline = performance.now() + limit;
  while (!condition()) {
    if (performance.now() > deadline) throw new Error(`Gave up waiting for ${what}`);
    await new Promise((resolve) => setTimeout(resolve, every));
  }
}

export async function openRoom(url) {
  const response = await fetch(`${url}/api/rooms`, { method: 'POST' });
  const answer = await response.json();
  if (!response.ok) throw new Error(`Could not open a room: ${answer.detail}`);
  return answer.code;
}

export function songLoader(url) {
  const songs = new Map();
  return (id) => {
    if (!songs.has(id)) songs.set(id, fetch(`${url}/api/songs/${id}`).then((r) => r.json()));
    return songs.get(id);
  };
}

/** Counts notes, and measures the time from a player sending one to each other player receiving it. */
export class Listener {
  #sentAt = new Map();
  #delays = [];
  #sent = 0;
  #late = 0;
  #counting = true;

  follow(robot) {
    const name = (hit) => `${hit.player}:${hit.part}:${hit.round}:${hit.at}`;
    robot.addEventListener('sent', ({ detail }) => {
      if (!this.#counting) return;
      this.#sent++;
      this.#sentAt.set(name(detail), performance.now());
    });
    robot.addEventListener('heard', ({ detail }) => {
      const now = performance.now();
      const from = this.#sentAt.get(name(detail));
      if (from === undefined) return; // Someone else in the room may be playing too.
      this.#delays.push(now - from);
      const due = robot.room.performance.startAt + (detail.round + 1) * roundMs(robot.song) + detail.at;
      if (robot.clock.toShared(now) > due) this.#late++;
    });
  }

  /** Notes sent while not counting are left out, and so are their arrivals. */
  count(on) {
    this.#counting = on;
  }

  report() {
    const sorted = Float64Array.from(this.#delays).sort();
    const at = (share) => (sorted.length ? Math.round(sorted[Math.min(sorted.length - 1, Math.floor(sorted.length * share))] * 10) / 10 : null);
    return { notesSent: this.#sent, notesDelivered: sorted.length, deliveredTooLateToPlay: this.#late, delayMs: { median: at(0.5), p99: at(0.99), worst: at(1) } };
  }
}
