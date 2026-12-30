import { SharedClock } from './clock.js';

/**
 * The live connection to a room. Reconnects by itself and comes back as the same player.
 * Events: "room" (state), "hit", "status" ("live" or "reconnecting"),
 * "problem" (text), and "refused" (text) when the room can't be entered, for example because it has ended.
 */
export class RoomConnection extends EventTarget {
  clock = new SharedClock();
  me = null;
  #url;
  #identity;
  #socket = null;
  #heartbeat = null;
  #retry = null;
  #failures = 0;
  #lastPong = 0;
  #closed = false;
  #joining = false;
  #remember;

  /** @param {{name: string, wish: string, playerId?: string, secret?: string}} identity */
  constructor(code, identity, remember = () => {}) {
    super();
    const secure = location.protocol === 'https:' ? 'wss' : 'ws';
    this.#url = `${secure}://${location.host}/live/${code}`;
    this.#identity = { ...identity };
    this.#remember = remember;
    this.#connect();
    document.addEventListener('visibilitychange', this.#wake);
  }

  send(message) {
    if (this.#socket?.readyState === WebSocket.OPEN) this.#socket.send(JSON.stringify(message));
  }

  close() {
    this.#closed = true;
    document.removeEventListener('visibilitychange', this.#wake);
    clearTimeout(this.#retry);
    clearInterval(this.#heartbeat);
    this.send({ type: 'leave' });
    this.#socket?.close();
  }

  /** Phones pause pages that are out of sight. Check in as soon as this one is visible again. */
  #wake = () => {
    if (document.visibilityState !== 'visible') return;
    if (this.#socket?.readyState === WebSocket.OPEN) {
      this.#lastPong = performance.now();
      this.#ping();
    } else this.#connect();
  };

  #connect() {
    clearTimeout(this.#retry);
    if (this.#closed || this.#socket?.readyState <= WebSocket.OPEN) return;
    const socket = new WebSocket(this.#url);
    this.#socket = socket;
    socket.addEventListener('open', () => {
      this.#lastPong = performance.now();
      // A quick burst first, to have a good clock before the music starts.
      for (let i = 0; i < 8; i++) setTimeout(() => this.#ping(), i * 80);
      clearInterval(this.#heartbeat);
      this.#heartbeat = setInterval(() => {
        if (performance.now() - this.#lastPong > 6500) socket.close(); // Looks open but is dead, for example after changing Wi-Fi.
        else this.#ping();
      }, 2000);
      this.#join();
    });
    socket.addEventListener('message', (event) => this.#receive(JSON.parse(event.data)));
    socket.addEventListener('close', () => {
      if (this.#socket !== socket || this.#closed) return;
      clearInterval(this.#heartbeat);
      this.#emit('status', 'reconnecting');
      const wait = Math.min(4000, 200 * 2 ** this.#failures++) * (0.5 + Math.random() / 2);
      this.#retry = setTimeout(() => this.#connect(), wait);
    });
  }

  #join() {
    this.#joining = true;
    this.send({ type: 'join', ...this.#identity });
  }

  #ping() {
    this.send({ type: 'ping', sent: performance.now() });
  }

  #receive(message) {
    switch (message.type) {
      case 'pong': {
        const now = performance.now();
        this.#lastPong = now;
        this.clock.sample(message.sent, now, message.time);
        break;
      }
      case 'joined':
        this.#failures = 0;
        this.#joining = false;
        this.me = message.playerId;
        this.#identity.playerId = message.playerId;
        this.#identity.secret = message.secret;
        this.#remember(message.playerId, message.secret);
        this.#emit('status', 'live');
        this.#emit('room', message.room);
        message.hits.forEach((hit) => this.#emit('hit', hit));
        break;
      case 'rejoin':
        this.#join();
        break;
      case 'room':
        this.#emit('room', message);
        break;
      case 'hit':
        this.#emit('hit', message.hit);
        break;
      case 'problem':
        this.#emit(this.#joining ? 'refused' : 'problem', message.message);
        break;
    }
  }

  #emit(name, detail) {
    this.dispatchEvent(new CustomEvent(name, { detail }));
  }
}
