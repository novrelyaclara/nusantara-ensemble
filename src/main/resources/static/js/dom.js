/** Small helpers for building pages. Text is always set as text, so a player's name can never become markup. */
export function h(tag, props = {}, ...children) {
  const node = document.createElement(tag);
  for (const [key, value] of Object.entries(props ?? {})) {
    if (key.startsWith('on')) node.addEventListener(key.slice(2), value);
    else if (key === 'value') node.value = value;
    else if (value === true) node.setAttribute(key, '');
    else if (value !== false && value !== null && value !== undefined) node.setAttribute(key, value);
  }
  node.append(...children.flat(Infinity).filter((child) => child !== null && child !== undefined && child !== false));
  return node;
}

export function svg(tag, props = {}, ...children) {
  const node = document.createElementNS('http://www.w3.org/2000/svg', tag);
  for (const [key, value] of Object.entries(props)) node.setAttribute(key, value);
  node.append(...children);
  return node;
}

let timer;
export function notice(text) {
  const box = document.getElementById('notice');
  box.textContent = text;
  box.classList.add('shown');
  clearTimeout(timer);
  timer = setTimeout(() => box.classList.remove('shown'), 4500);
}

const NAMES = { dung: 'Dung', tak: 'Tak', gong: 'Gong' };
export const partName = (id) => NAMES[id] ?? id;

/** Drawing of the thing you play. Lower angklung notes have longer tubes, like real ones. */
export function instrument(part) {
  const art = (...shapes) => svg('svg', { viewBox: '0 0 100 160', 'aria-hidden': 'true', class: 'art' }, ...shapes);
  if (part.instrument === 'ANGKLUNG') {
    const tall = 128 - (part.midi - 65) * 3.4;
    const tube = (x, width, height) => [
      svg('rect', { x, y: 146 - height, width, height, rx: width / 2, class: 'bamboo' }),
      svg('path', { d: `M${x} ${146 - height * 0.36}h${width}`, class: 'node' }),
      svg('path', { d: `M${x + width * 0.32} ${152 - height}v${height * 0.42}`, class: 'shine' }),
    ];
    return art(svg('path', { d: 'M8 148h84M14 148V8M86 148V34M10 30h80', class: 'frame' }), ...tube(24, 25, tall), ...tube(58, 19, tall * 0.62));
  }
  if (part.instrument === 'TIFA') {
    return art(
      svg('path', { d: 'M22 34C24 74 36 84 36 104S28 140 26 148H74C72 140 64 124 64 104S76 74 78 34Z', class: 'drum' }),
      svg('path', { d: 'M32 98l36 14M32 112l36-14', class: 'carving' }),
      svg('ellipse', { cx: 50, cy: 34, rx: 30, ry: 11, class: part.id === 'dung' ? 'skin centre' : 'skin' }),
      part.id === 'dung' ? svg('ellipse', { cx: 50, cy: 34, rx: 13, ry: 5, class: 'spot' }) : svg('path', { d: 'M22 34a30 11 0 0 0 26 11', class: 'edge' }),
    );
  }
  return art(
    svg('path', { d: 'M10 150V14H90V150M36 14L40 40M64 14L60 40', class: 'frame' }),
    svg('circle', { cx: 50, cy: 80, r: 41, class: 'gong' }), svg('circle', { cx: 50, cy: 80, r: 28, class: 'ring' }), svg('circle', { cx: 50, cy: 80, r: 11, class: 'boss' }),
  );
}
