/**
 * Packs a whole performance into text short enough for a link. The recording then lives in the link
 * itself, so it keeps working even when the server has forgotten it.
 *
 * Numbers are stored with seven bits per byte, small ones in a single byte, then written as base64url.
 */
const VERSION = 1;
const GRID = 48; // Steps per beat.
const INSTRUMENTS = ['ANGKLUNG', 'TIFA', 'GONG'];
const MAX_TEXT = 200_000;

class Writer {
  bytes = [];

  number(value) {
    let rest = Math.round(value);
    if (!(rest >= 0 && rest < 2 ** 50)) throw new Error('Not a number this format can hold');
    while (rest >= 128) {
      this.bytes.push((rest % 128) + 128);
      rest = Math.floor(rest / 128);
    }
    this.bytes.push(rest);
  }

  /** Small negative numbers stay small. */
  signed(value) {
    this.number(value < 0 ? -2 * value - 1 : 2 * value);
  }

  text(value) {
    const encoded = new TextEncoder().encode(value);
    this.number(encoded.length);
    this.bytes.push(...encoded);
  }
}

class Reader {
  #bytes;
  #position = 0;

  constructor(bytes) {
    this.#bytes = bytes;
  }

  number() {
    let value = 0;
    for (let scale = 1; scale < 2 ** 50; scale *= 128) {
      if (this.#position >= this.#bytes.length) break;
      const byte = this.#bytes[this.#position++];
      value += (byte % 128) * scale;
      if (byte < 128) return value;
    }
    throw new Error('This link is incomplete');
  }

  signed() {
    const value = this.number();
    return value % 2 ? -(value + 1) / 2 : value / 2;
  }

  /** A count of things that follow. More than there are bytes left can't be true. */
  count() {
    const value = this.number();
    if (value > this.#bytes.length - this.#position) throw new Error('This link is damaged');
    return value;
  }

  text() {
    const length = this.count();
    this.#position += length;
    return new TextDecoder().decode(this.#bytes.slice(this.#position - length, this.#position));
  }
}

/** @param builtIn ids of songs that come with the app and only need their name */
export function pack({ song, startedAt, score, players, hits }, builtIn) {
  const out = new Writer();
  out.number(VERSION);
  if (builtIn.includes(song.id)) out.text(song.id);
  else {
    out.text('');
    out.text(song.title);
    out.number(song.beatsPerBar * GRID);
    [song.bars, song.bpm, song.rounds, song.parts.length].forEach((n) => out.number(n));
    for (const part of song.parts) {
      out.text(part.id);
      out.number(INSTRUMENTS.indexOf(part.instrument));
      if (part.midi != null) out.number(part.midi);
      out.number(song.tracks[part.id].length);
      let last = 0;
      for (const [beat, length] of [...song.tracks[part.id]].sort((a, b) => a[0] - b[0])) {
        const at = Math.round(beat * GRID);
        out.number(at - last);
        out.number(length * GRID);
        last = at;
      }
    }
  }
  out.number(new Date(startedAt).getTime() / 1000);
  out.number(score);
  out.number(players.length);
  players.forEach((name) => out.text(name));
  out.number(hits.length);
  let last = 0;
  const partIds = song.parts.map((p) => p.id);
  for (const hit of [...hits].sort((a, b) => a.round - b.round || a.at - b.at)) {
    out.number(hit.round * partIds.length + partIds.indexOf(hit.part));
    out.signed(hit.at - last);
    last = hit.at;
  }
  let text = '';
  for (const byte of out.bytes) text += String.fromCharCode(byte);
  return btoa(text).replaceAll('+', '-').replaceAll('/', '_').replace(/=+$/, '');
}

/** @param songs those that come with the app */
export function unpack(text, songs) {
  if (text.length > MAX_TEXT || !/^[\w-]+$/.test(text)) throw new Error('This link is damaged');
  const input = new Reader(Uint8Array.from(atob(text.replaceAll('-', '+').replaceAll('_', '/')), (c) => c.charCodeAt(0)));
  if (input.number() !== VERSION) throw new Error('This link is from a different version');
  const id = input.text();
  let song = songs.find((s) => s.id === id);
  if (!song) {
    if (id) throw new Error('This song no longer exists');
    song = { id: 'linked', title: input.text(), beatsPerBar: input.number() / GRID, bars: input.number(), bpm: input.number(), rounds: input.number(), parts: [], tracks: {} };
    for (let p = input.count(); p > 0; p--) {
      const part = { id: input.text(), instrument: INSTRUMENTS[input.number()] };
      if (!part.instrument) throw new Error('This link is damaged');
      if (part.instrument === 'ANGKLUNG') part.midi = input.number();
      song.parts.push(part);
      let at = 0;
      song.tracks[part.id] = Array.from({ length: input.count() }, () => {
        at += input.number();
        return [at / GRID, input.number() / GRID];
      });
    }
    const length = song.beatsPerBar * song.bars;
    if (!(length > 0 && length <= 1000 && song.bpm > 0 && song.rounds > 0 && song.rounds <= 20 && song.parts.length)) throw new Error('This link is damaged');
  }
  const startedAt = new Date(input.number() * 1000).toISOString();
  const score = input.number();
  const players = Array.from({ length: input.count() }, () => input.text());
  let at = 0;
  const hits = Array.from({ length: input.count() }, () => {
    const code = input.number();
    at += input.signed();
    const part = song.parts[code % song.parts.length].id;
    return { round: Math.floor(code / song.parts.length), part, at };
  });
  return { song, startedAt, score, players, hits };
}
