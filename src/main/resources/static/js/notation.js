/**
 * Number notation (not angka), which angklung groups in Indonesia read: 1 is do, a dot above is an
 * octave higher, a dot below an octave lower.
 */
const DEGREES = ['1', '1♯', '2', '2♯', '3', '4', '4♯', '5', '5♯', '6', '6♯', '7'];
const NAMES = ['C', 'C♯', 'D', 'D♯', 'E', 'F', 'F♯', 'G', 'G♯', 'A', 'A♯', 'B'];

export const pitchName = (pitch) => `${NAMES[pitch % 12]}${Math.floor(pitch / 12) - 1}`;
export const keyName = (tonic) => NAMES[tonic];

/** The do from which most notes need no dot. */
export function centralDo(pitches, tonic) {
  let best = tonic;
  let most = -1;
  for (let root = tonic; root < 128; root += 12) {
    const inside = pitches.filter((p) => p >= root && p < root + 12).length;
    if (inside > most) [best, most] = [root, inside];
  }
  return best;
}

/** @returns {{digit: string, octave: number}} octave counts dots: above when positive, below when negative */
export function number(pitch, root) {
  const distance = pitch - root;
  return { digit: DEGREES[((distance % 12) + 12) % 12], octave: Math.floor(distance / 12) };
}
