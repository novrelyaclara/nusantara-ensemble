import { SharedClock } from './clock.js';
import { notesOf, roundMs } from './music.js';

const NAMES = ['Sari', 'Budi', 'Ani', 'Dewi', 'Rizky', 'Putu', 'Made', 'Intan', 'Agus', 'Wulan', 'Yohan', 'Maria', 'Fajar', 'Ratna', 'Joko'];

/**
 * A simulated player that joins over a real connection and plays its notes a little off the beat.
 * Used by the "Add robots" button, the rehearsal tool and the load test. Runs in browsers and Node.
 *
 * Events: 'room' after each change, 'sent' and 'heard' with the note, 'problem' with a message.
 */
export class Robot extends EventTarget {
  clock = new SharedClock();
  room = null;
  song = null;
  alive = true;
  #urls;
  #code;
  #loadSong;
  #sloppy;
  #played = new Set();
  #timers = [];
  #next = null;
  #joining = false;
  #failures = 0;

  /**
   * @param urls     servers to use, starting with the first. If one goes away it tries the next.
   * @param loadSong async function from a song's id to the song
   */
  constructor({ urls, code, index, loadSong, sloppy = 60 }) {
    super();
    this.#urls = urls;
    this.#code = code;
    this.#loadSong = loadSong;
    this.#sloppy = sloppy;
    const again = Math.floor(index / NAMES.length);
    this.name = `${NAMES[index % NAMES.length]}${again ? ` ${again + 1}` : ''} (robot)`;
    this.offset = index;
    this.#connect(index);
  }

  #connect(attempt) {
    const url = this.#urls[attempt % this.#urls.length].replace(/^http/, 'ws');
    this.socket = new WebSocket(`${url}/live/${this.#code}`);
    this.socket.onopen = () => {
      this.#join();
      this.#timers = [0, 80, 160, 240, 320, 400].map((delay) => setTimeout(() => this.#ping(), delay));
      this.#timers.push(setInterval(() => this.#ping(), 2000));
    };
    this.socket.onmessage = (event) => this.#receive(JSON.parse(event.data));
    this.socket.onclose = () => {
      this.#timers.forEach(clearInterval); // Clears timeouts too.
      clearTimeout(this.#next);
      if (this.alive) setTimeout(() => this.alive && this.#connect(attempt + 1), Math.min(5000, 300 * 1.5 ** this.#failures++));
    };
    this.socket.onerror = () => {}; // A close event always follows and handles it.
  }

  send(message) {
    if (this.socket.readyState === WebSocket.OPEN) this.socket.send(JSON.stringify(message));
  }

  quit() {
    this.alive = false;
    this.send({ type: 'leave' });
    this.vanish();
  }

  /** Gone without a word, like a phone that lost its connection. */
  vanish() {
    this.alive = false;
    clearTimeout(this.#next);
    this.socket.close();
  }

  #join() {
    this.#joining = true;
    this.send({ type: 'join', name: this.name, playerId: this.id, secret: this.secret });
  }

  #ping() {
    this.send({ type: 'ping', sent: performance.now() });
  }

  #tell(type, detail) {
    this.dispatchEvent(Object.assign(new Event(type), { detail }));
  }

  #receive(message) {
    if (message.type === 'pong') {
      const waiting = !this.clock.ready;
      this.clock.sample(message.sent, performance.now(), message.time);
      if (waiting && this.clock.ready) this.#plan();
    } else if (message.type === 'rejoin') this.#join();
    else if (message.type === 'joined') {
      this.#joining = false;
      this.#failures = 0;
      this.id = message.playerId;
      this.secret = message.secret;
      this.#update(message.room);
    } else if (message.type === 'room') this.#update(message);
    else if (message.type === 'hit' && message.hit.player !== this.id) this.#tell('heard', message.hit);
    else if (message.type === 'problem') {
      this.#tell('problem', message.message);
      if (this.#joining) this.vanish(); // The room is full or has ended.
    }
  }

  async #update(room) {
    if (this.room && room.version <= this.room.version) return;
    const song = this.song?.id === room.songId ? this.song : await this.#loadSong(room.songId);
    if (this.room && room.version <= this.room.version) return; // Something newer arrived while loading.
    this.song = song;
    this.room = room;
    this.#plan();
    this.#tell('room', room);
  }

  /** Sets a timer for the next note of the parts held right now. */
  #plan() {
    clearTimeout(this.#next);
    if (this.room?.phase !== 'PLAYING' || !this.clock.ready || !this.alive) return;
    const { id, startAt } = this.room.performance;
    const length = roundMs(this.song);
    const elapsed = this.clock.toShared(performance.now()) - startAt;
    let soonest = null;
    for (const part of this.song.parts.filter((p) => this.room.parts[p.id].includes(this.id))) {
      notesOf(this.song, part.id).forEach((note, n) => {
        // Always the same distance for the same note, so runs can be compared.
        const wobble = ((Math.sin(n * 12.9898 + this.offset * 78.233) * 43758.5453) % 1) * this.#sloppy;
        for (let round = Math.max(0, Math.floor(elapsed / length)); round < this.song.rounds; round++) {
          const key = `${id}:${part.id}:${round}:${n}`;
          const time = round * length + note.at + wobble;
          if (time < elapsed - 150 || this.#played.has(key)) continue;
          if (!soonest || time < soonest.time) soonest = { time, key, part: part.id, round };
          break;
        }
      });
    }
    if (!soonest) return;
    this.#next = setTimeout(() => {
      this.#played.add(soonest.key);
      const at = Math.round(this.clock.toShared(performance.now()) - startAt - soonest.round * length);
      this.send({ type: 'hit', part: soonest.part, round: soonest.round, at });
      this.#tell('sent', { player: this.id, part: soonest.part, round: soonest.round, at });
      this.#plan();
    }, Math.max(0, soonest.time - elapsed));
  }
}
