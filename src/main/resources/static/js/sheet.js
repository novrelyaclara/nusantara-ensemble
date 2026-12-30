import { h, svg } from './dom.js';
import { centralDo, keyName, number, pitchName } from './notation.js';

const BARS_PER_LINE = 4;
const WIDTH = 1000;
const LEFT = 60;
const ROW = 27;

function digits(pitch, root, x, y, size, className) {
  const { digit, octave } = number(pitch, root);
  const dots = Array.from({ length: Math.abs(octave) }, (_, i) =>
    svg('circle', { cx: x, cy: octave > 0 ? y - size * 0.92 - i * 5 : y + size * 0.3 + i * 5, r: size * 0.09, class: className }));
  const label = svg('text', { x, y, 'font-size': size, 'text-anchor': 'middle', class: className });
  label.textContent = digit;
  return [label, ...dots];
}

/** Highest note at each moment: what a listener hears as the tune, and what players follow. */
export function tune(notes) {
  const top = new Map();
  for (const [start, length, pitch] of notes) if (!top.has(start) || top.get(start)[2] < pitch) top.set(start, [start, length, pitch]);
  return [...top.values()].sort((a, b) => a[0] - b[0]);
}

/** One line of music: a row of blocks for each of your instruments, and the tune in numbers underneath to follow along. */
function line(arrangement, mine, root, firstBar, bars) {
  const { beatsPerBar, notes } = arrangement;
  const from = firstBar * beatsPerBar;
  const scale = (WIDTH - LEFT - 4) / (BARS_PER_LINE * beatsPerBar);
  const x = (beat) => LEFT + (beat - from) * scale;
  const end = x(from + bars * beatsPerBar);
  const rows = 22 + mine.length * ROW;
  const inside = ([start]) => start >= from && start < from + bars * beatsPerBar;
  const shapes = [];
  const text = (value, props) => {
    const node = svg('text', props);
    node.textContent = value;
    shapes.push(node);
  };
  text(`Bar ${firstBar + 1}`, { x: LEFT, y: 14, 'font-size': 14, class: 'count' });
  for (let beat = 0; beat < bars * beatsPerBar; beat++) shapes.push(svg('path', { d: `M${x(from + beat)} 22V${rows}`, class: 'beat' }));
  [...mine].reverse().forEach((pitch, row) => {
    const y = 22 + row * ROW;
    shapes.push(svg('path', { d: `M${LEFT} ${y + ROW}H${end}`, class: 'beat' }));
    text(pitchName(pitch), { x: LEFT - 10, y: y + 19, 'font-size': 17, 'text-anchor': 'end', class: 'tune-mine' });
    for (const [start, length] of notes.filter((n) => n[2] === pitch && inside(n))) {
      const width = Math.max(12, Math.min(length * scale, end - x(start)) - 3);
      shapes.push(svg('rect', { x: x(start) + 1.5, y: y + 3, width, height: ROW - 6, rx: 5, class: 'mine' }));
    }
  });
  for (let bar = 0; bar <= bars; bar++) shapes.push(svg('path', { d: `M${x(from + bar * beatsPerBar)} 22V${rows + 34}`, class: 'barline' }));
  let last = -Infinity;
  for (const [start, , pitch] of tune(notes).filter(inside)) {
    if (x(start) - last < 12) continue; // Numbers must not overlap in very fast passages.
    last = x(start);
    shapes.push(...digits(pitch, root, x(start) + 10, rows + 24, 17, mine.includes(pitch) ? 'tune-mine' : 'tune'));
  }
  return svg('svg', { viewBox: `0 0 ${WIDTH} ${rows + 44}`, class: 'staff', 'aria-hidden': 'true' }, ...shapes);
}

/** One page or more for each player who is there. */
export function sheets(arrangement, tonic) {
  const { notes, players, beatsPerBar, title, bpm } = arrangement;
  const root = centralDo(notes.map((n) => n[2]), tonic);
  const bars = Math.ceil(Math.max(...notes.map(([start]) => start)) / beatsPerBar + 1e-6);
  return players.map((mine, player) => mine.length > 0 && h('section', { class: 'sheet' },
    h('header', {}, h('div', {}, h('h2', {}, `Player ${player + 1}`), h('p', {}, title)), h('p', {}, `1 = ${keyName(tonic)}, ${Math.round(bpm)} beats a minute`)),
    h('p', { class: 'hand' }, 'You play ', h('strong', {}, mine.map(pitchName).join(', ')), '. Blocks show when, and for how long. The numbers are the tune.'),
    Array.from({ length: Math.ceil(bars / BARS_PER_LINE) }, (_, i) => line(arrangement, mine, root, i * BARS_PER_LINE, Math.min(BARS_PER_LINE, bars - i * BARS_PER_LINE))),
  )).filter(Boolean);
}
