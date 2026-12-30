import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { SharedClock } from '../../main/resources/static/js/clock.js';
import { notesOf, placeTap, roundMs, schedule } from '../../main/resources/static/js/music.js';
import { angklungKnock, frequency, gong, tifaDung, tifaTak } from '../../main/resources/static/js/sound.js';

const load = (id) => JSON.parse(readFileSync(new URL(`../../main/resources/songs/${id}.json`, import.meta.url)));
const song = load('pagi-di-pasar');
const RATE = 48000;

/** Strength of one frequency in a sound (Goertzel). */
function strength(samples, freq) {
  const k = 2 * Math.cos((2 * Math.PI * freq) / RATE);
  let a = 0;
  let b = 0;
  for (const x of samples) [a, b] = [x + k * a - b, a];
  return Math.sqrt(a * a + b * b - k * a * b) / samples.length;
}

test('every angklung is in tune, within a twelfth of a semitone', () => {
  for (const id of ['pagi-di-pasar', 'ombak-timur']) {
    for (const part of load(id).parts.filter((p) => p.midi)) {
      const target = frequency(part.midi);
      const sound = angklungKnock(target, RATE);
      let best = [0, 0];
      for (let cents = -60; cents <= 60; cents += 2) {
        const level = strength(sound, target * 2 ** (cents / 1200));
        if (level > best[1]) best = [cents, level];
      }
      assert.ok(Math.abs(best[0]) <= 8, `${part.id} is ${best[0]} cents off`);
      assert.ok(strength(sound, target * 2) > strength(sound, target * 1.4), `${part.id} has its octave tube`);
    }
  }
});

test('sounds never clip and always fade to silence', () => {
  for (const sound of [angklungKnock(523.25, RATE), tifaDung(RATE), tifaTak(RATE), gong(RATE)]) {
    const peak = sound.reduce((m, x) => Math.max(m, Math.abs(x)), 0);
    assert.ok(peak > 0.3 && peak <= 1.05, `peak ${peak}`);
    assert.ok(Math.abs(sound.at(-1)) < 0.02);
    assert.ok(sound.every(Number.isFinite));
  }
});

test('the clock trusts quick pings and ignores slow, lopsided ones', () => {
  const clock = new SharedClock();
  assert.equal(clock.ready, false);
  clock.sample(0, 10, 100_005); // true difference: 100 000
  for (let i = 1; i < 10; i++) clock.sample(i * 100, i * 100 + 400, 100_000 + i * 100 + 380);
  assert.ok(Math.abs(clock.toShared(5000) - 105_000) < 1);
  assert.equal(clock.toLocal(clock.toShared(1234)), 1234);
});

test('a tap belongs to the note it was meant for, also across the start of a round', () => {
  const length = roundMs(song);
  assert.equal(length, 19200);
  assert.deepEqual(pick(placeTap(song, 'gong', 40)), { round: 0, at: 40, off: 40 });
  assert.deepEqual(pick(placeTap(song, 'gong', length - 60)), { round: 1, at: -60, off: -60 });
  assert.deepEqual(pick(placeTap(song, 'gong', -100)), { round: 0, at: -100, off: -100 });
  assert.equal(placeTap(song, 'gong', 4000).off, null);
  // After the last round there is nothing left to play.
  assert.equal(placeTap(song, 'gong', length * song.rounds + 10).round, song.rounds);
});
const pick = ({ round, at, off }) => ({ round, at, off });

test('others are heard exactly one round later, and yourself only in the last listen', () => {
  const length = roundMs(song);
  const hits = [{ player: 'me', part: 'gong', round: 0, at: 5 }, { player: 'you', part: 'tak', round: 0, at: 610 }, { player: 'me', part: 'gong', round: 2, at: 5 }];
  const events = schedule(song, 1000, hits, 'me', ['gong']).filter((e) => e.key.startsWith('h'));
  assert.deepEqual(events.map((e) => [e.part, e.time]), [['tak', 1000 + length + 610], ['gong', 1000 + 3 * length + 5]]);
});

test('the guide plays round one for every part except yours', () => {
  const events = schedule(song, 0, [], 'me', ['gong', 'tak']);
  const expected = song.parts.filter((p) => !['gong', 'tak'].includes(p.id)).reduce((n, p) => n + notesOf(song, p.id).length, 0);
  assert.equal(events.length, expected);
  assert.ok(events.every((e) => e.time < roundMs(song) && e.part !== 'gong'));
});

test('two sounds of the same event never share a key with another', () => {
  const events = schedule(song, 0, [{ player: 'a', part: 'tak', round: 1, at: 15 }, { player: 'a', part: 'tak', round: 11, at: 5 }], 'me', []);
  assert.equal(new Set(events.map((e) => e.key)).size, events.length);
});
