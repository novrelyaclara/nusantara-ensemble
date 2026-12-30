import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { centralDo, number, pitchName } from '../../main/resources/static/js/notation.js';
import { pack, unpack } from '../../main/resources/static/js/recording.js';

const load = (id) => JSON.parse(readFileSync(new URL(`../../main/resources/songs/${id}.json`, import.meta.url)));
const song = load('pagi-di-pasar');

/** Everyone plays everything, a little off the beat. */
function perform(played) {
  const hits = [];
  const ms = 60_000 / played.bpm;
  for (let round = 0; round < played.rounds; round++) {
    for (const part of played.parts) played.tracks[part.id].forEach(([beat], n) => hits.push({ round, part: part.id, at: Math.round(beat * ms + ((n * 37) % 90) - 45) }));
  }
  return { song: played, startedAt: '2026-12-29T18:30:12.000Z', score: 93, players: ['Sari', 'Agus 🎶', 'Ñandú'], hits };
}
const ordered = (hits) => [...hits].map((h) => `${h.round} ${String(h.at + 1000).padStart(8, '0')} ${h.part}`).sort();

test('a recording comes back from its link unchanged', () => {
  const saved = perform(song);
  const link = pack(saved, [song.id]);
  const back = unpack(link, [song]);
  assert.deepEqual({ ...back, hits: ordered(back.hits) }, { ...saved, hits: ordered(saved.hits) });
  assert.match(link, /^[\w-]+$/);
  assert.ok(link.length < 2000, `${saved.hits.length} notes took ${link.length} characters`);
});

test('an uploaded song travels inside the link', () => {
  const own = { ...song, id: 'u-123', title: 'Lagu Sekolah', beatsPerBar: 3.5, tracks: Object.fromEntries(Object.entries(song.tracks).map(([k, v]) => [k, v.map(([b, l]) => [b * 0.75 + 1 / 48, l / 2])])) };
  const back = unpack(pack(perform(own), [song.id]), [song]);
  assert.equal(back.song.title, own.title);
  assert.equal(back.song.beatsPerBar, 3.5);
  assert.deepEqual(back.song.parts.map((p) => [p.id, p.instrument, p.midi ?? null]), own.parts.map((p) => [p.id, p.instrument, p.midi ?? null]));
  for (const part of own.parts) {
    own.tracks[part.id].forEach(([beat, length], i) => {
      assert.ok(Math.abs(back.song.tracks[part.id][i][0] - beat) < 0.011);
      assert.ok(Math.abs(back.song.tracks[part.id][i][1] - length) < 0.011);
    });
  }
});

test('damaged links fail cleanly', () => {
  const link = pack(perform({ ...song, id: 'u-1' }), []);
  let refused = 0;
  for (let i = 0; i < 5000; i++) {
    const at = (i * 7919) % link.length;
    const bad = i % 2 ? link.slice(0, at) : link.slice(0, at) + 'A_-9z'[i % 5] + link.slice(at + 1);
    try {
      const { hits, song: found } = unpack(bad, [song]);
      assert.ok(hits.every((h) => Number.isInteger(h.round) && found.parts.some((p) => p.id === h.part)));
    } catch (error) {
      assert.ok(error instanceof Error && !(error instanceof RangeError) && !(error instanceof assert.AssertionError), String(error));
      refused++;
    }
  }
  assert.ok(refused >= 2400);
  for (const nonsense of ['', '!!!', 'AAAA', 'x'.repeat(300_000)]) assert.throws(() => unpack(nonsense, [song]));
});

test('number notation', () => {
  assert.equal(pitchName(60), 'C4');
  assert.deepEqual([60, 62, 64, 65, 67, 69, 71, 72].map((p) => number(p, 60).digit).join(''), '12345671');
  assert.equal(number(72, 60).octave, 1);
  assert.equal(number(59, 60).octave, -1);
  assert.equal(centralDo([67, 69, 71, 74, 60], 7), 67);
});
