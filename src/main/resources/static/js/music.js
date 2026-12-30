/** Timing rules of a song. No sound or screen here, so all of it can be tested. */

/** Same tolerance as the server's scoring. */
export const TOLERANCE_MS = 200;

export const msPerBeat = (song) => 60000 / song.bpm;
export const roundMs = (song) => Math.round(song.beatsPerBar * song.bars * msPerBeat(song));

/** Notes of one part as {at, length} in milliseconds from the start of a round. */
export function notesOf(song, part) {
  return song.tracks[part].map(([beat, length]) => ({ at: beat * msPerBeat(song), length: length * msPerBeat(song) }));
}

/**
 * Which written note a tap was meant for, and where it falls.
 * A tap slightly before beat one belongs to the round that is about to start.
 */
export function placeTap(song, part, elapsed) {
  const length = roundMs(song);
  const current = Math.floor(elapsed / length);
  let nearest = null;
  for (const round of [current - 1, current, current + 1]) {
    if (round < 0 || round >= song.rounds) continue;
    for (const note of notesOf(song, part)) {
      const off = elapsed - (round * length + note.at);
      if (!nearest || Math.abs(off) < Math.abs(nearest.off)) nearest = { round, note, off };
    }
  }
  if (nearest && Math.abs(nearest.off) <= 300) {
    return { round: nearest.round, at: Math.round(elapsed - nearest.round * length), off: nearest.off, note: nearest.note };
  }
  return { round: current, at: Math.round(elapsed - current * length), off: null, note: null };
}

/**
 * What sounds when, in shared time.
 *
 * Round 1 has a quiet guide. From then on you hear what the others played one round earlier. That
 * delay is always longer than the internet's, so everyone hears everyone exactly in time.
 * After the last round everybody listens to it together.
 */
export function schedule(song, startAt, hits, me, myParts) {
  const length = roundMs(song);
  const events = [];
  for (const { id } of song.parts) {
    if (myParts.includes(id)) continue;
    for (const note of notesOf(song, id)) events.push({ key: `g${id}${note.at}`, part: id, time: startAt + note.at, length: note.length, gain: 0.3 });
  }
  for (const hit of hits) {
    if (hit.player === me && hit.round < song.rounds - 1) continue;
    const note = placeTap(song, hit.part, hit.round * length + hit.at).note;
    events.push({
      key: `h${hit.player}${hit.part}${hit.round}:${hit.at}`, part: hit.part, time: startAt + (hit.round + 1) * length + hit.at,
      length: note ? note.length : msPerBeat(song) / 2, gain: 0.85,
    });
  }
  return events;
}
