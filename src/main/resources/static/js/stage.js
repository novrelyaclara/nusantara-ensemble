import { notesOf, roundMs, TOLERANCE_MS } from './music.js';

const COLORS = { field: '#17386f', band: '#24539b', line: '#8fbce8', mine: '#f2c641', other: '#a9cdf0', gong: '#e2483d', white: '#ffffff' };
const TRAVEL_MS = 2200;

function fit(canvas) {
  const ratio = Math.min(devicePixelRatio || 1, 2);
  const { clientWidth: width, clientHeight: height } = canvas;
  if (canvas.width !== Math.round(width * ratio) || canvas.height !== Math.round(height * ratio)) {
    canvas.width = Math.round(width * ratio);
    canvas.height = Math.round(height * ratio);
  }
  const context = canvas.getContext('2d');
  context.setTransform(ratio, 0, 0, ratio, 0, 0);
  context.clearRect(0, 0, width, height);
  return { context, width, height };
}

/**
 * The whole song as a circle, the way gong music is thought of: it starts and ends on the gong at the top.
 * A filled dot was played last time round. A hollow one was missed.
 *
 * @param played function (part, note index) => whether it was played, or null before the first round is over
 */
export function drawCircle(canvas, song, position, myParts, played) {
  const { context: c, width, height } = fit(canvas);
  const radius = Math.min(width, height) / 2 - 8;
  const length = roundMs(song);
  c.translate(width / 2, height / 2);
  const angle = (at) => (at / length) * 2 * Math.PI - Math.PI / 2;
  const orbit = { ANGKLUNG: 1, TIFA: 0.7, GONG: 0.44 };

  c.strokeStyle = COLORS.band;
  c.lineWidth = 9;
  for (const size of Object.values(orbit)) {
    c.beginPath();
    c.arc(0, 0, radius * size, 0, 2 * Math.PI);
    c.stroke();
  }
  if (position !== null) {
    c.strokeStyle = COLORS.white;
    c.lineWidth = 3;
    c.lineCap = 'round';
    c.beginPath();
    c.moveTo(0, 0);
    c.lineTo(Math.cos(angle(position)) * (radius + 5), Math.sin(angle(position)) * (radius + 5));
    c.stroke();
  }
  for (const part of song.parts) {
    const mine = myParts.includes(part.id);
    const color = mine ? COLORS.mine : part.instrument === 'GONG' ? COLORS.gong : COLORS.other;
    notesOf(song, part.id).forEach((note, index) => {
      const r = radius * orbit[part.instrument];
      const size = part.instrument === 'GONG' ? 8 : mine ? 4.5 : 3.4;
      c.beginPath();
      c.arc(Math.cos(angle(note.at)) * r, Math.sin(angle(note.at)) * r, size, 0, 2 * Math.PI);
      if (played === null || played(part.id, index)) {
        c.fillStyle = color;
        c.fill();
      } else {
        c.fillStyle = COLORS.field;
        c.fill();
        c.strokeStyle = color;
        c.lineWidth = 1.5;
        c.stroke();
      }
    });
  }
}

/** Your notes falling towards the instruments below. Tap when one reaches the line. */
export function drawLanes(canvas, song, elapsed, myParts, tapped) {
  const { context: c, width, height } = fit(canvas);
  const lane = width / myParts.length;
  const line = height - 14;
  const length = roundMs(song);
  const y = (time) => line - ((time - elapsed) / TRAVEL_MS) * line;

  myParts.forEach((part, index) => {
    const centre = lane * (index + 0.5);
    c.strokeStyle = COLORS.band;
    c.lineWidth = 2;
    c.beginPath();
    c.moveTo(centre, 0);
    c.lineTo(centre, line);
    c.stroke();
    const size = Math.min(lane * 0.62, 46);
    const instrument = song.parts.find((p) => p.id === part).instrument;
    const round = Math.floor(elapsed / length);
    for (const r of [round, round + 1]) {
      if (r < 0 || r >= song.rounds) continue;
      notesOf(song, part).forEach((note, n) => {
        const time = r * length + note.at;
        if (time - elapsed > TRAVEL_MS || elapsed - time > 450) return;
        const hit = tapped.has(`${part}:${r}:${n}`);
        const late = !hit && elapsed - time > TOLERANCE_MS;
        c.globalAlpha = late ? 0.25 : 1;
        c.fillStyle = hit ? COLORS.white : instrument === 'GONG' ? COLORS.gong : COLORS.mine;
        const top = y(time);
        // Taller means longer to shake.
        const tall = instrument === 'ANGKLUNG' ? Math.max(14, (note.length / TRAVEL_MS) * line * 0.6) : 14;
        c.beginPath();
        c.roundRect(centre - size / 2, top - tall, size, tall, 7);
        c.fill();
        c.globalAlpha = 1;
      });
    }
  });
  c.strokeStyle = COLORS.white;
  c.lineWidth = 3;
  c.beginPath();
  c.moveTo(0, line);
  c.lineTo(width, line);
  c.stroke();
}
