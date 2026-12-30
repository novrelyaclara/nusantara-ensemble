import { h, instrument, notice } from './dom.js';
import { keyName, pitchName } from './notation.js';
import { sheets } from './sheet.js';

const LOWEST = 48;
const HIGHEST = 96;

/** The page that fits a song to a group. Calls api() and go() from the app. @returns function to leave the page */
export function arrangePage({ show, api, go, songs }) {
  const state = { songId: songs[0].id, file: null, people: 8, low: 55, high: 84, tracks: null, absent: new Set() };
  let current = null;
  let request = null;
  let timer = null;
  let keyFor = null;

  const people = h('input', { type: 'range', id: 'people', min: 1, max: 40, value: state.people });
  const count = h('output', { for: 'people' }, String(state.people));
  const upload = h('input', { type: 'file', id: 'file', accept: '.mid,.midi,audio/midi' });
  const uploadName = h('span', {}, 'Upload a MIDI file');
  const tracks = h('fieldset', { class: 'tracks', hidden: true });
  const answer = h('div', { class: 'answer', 'aria-live': 'polite' });
  const list = h('ol', { class: 'hands' });
  const actions = h('div', { class: 'choices' });
  const uploadChoice = h('input', { type: 'radio', name: 'song', tabindex: '-1', onclick: () => state.file || upload.click(), onchange: () => upload.files[0] && upload.dispatchEvent(new Event('change')) });
  const key = h('select', { id: 'key' }, Array.from({ length: 12 }, (_, i) => h('option', { value: String(i) }, keyName(i))));
  const paper = h('div', { class: 'paper', 'aria-hidden': 'true' });

  const range = (id, value, change) => {
    const select = h('select', { id, onchange: () => { change(Number(select.value)); state.absent.clear(); update(); } },
      Array.from({ length: HIGHEST - LOWEST + 1 }, (_, i) => LOWEST + i).map((p) => h('option', { value: String(p), selected: p === value }, pitchName(p))));
    return select;
  };

  people.addEventListener('input', () => {
    state.people = Number(people.value);
    count.textContent = people.value;
    state.absent.clear();
    update(150);
  });
  upload.addEventListener('change', () => {
    if (!upload.files[0]) return;
    [state.file] = upload.files;
    state.songId = null;
    uploadChoice.checked = true;
    state.tracks = null;
    state.absent.clear();
    uploadName.textContent = state.file.name;
    update();
  });

  function form() {
    const data = new FormData();
    if (state.file) data.set('file', state.file);
    else data.set('songId', state.songId);
    data.set('low', state.low);
    data.set('high', state.high);
    if (state.tracks) data.set('tracks', [...state.tracks].join(','));
    return data;
  }

  function update(delay = 0) {
    clearTimeout(timer);
    timer = setTimeout(async () => {
      request?.abort();
      const mine = new AbortController();
      request = mine;
      const data = form();
      data.set('people', state.people);
      data.set('absent', [...state.absent].join(','));
      answer.classList.add('waiting');
      try {
        current = await api('/arrangements', { method: 'POST', body: data, signal: mine.signal });
        draw();
      } catch (error) {
        if (error.name === 'AbortError') return;
        current = null;
        answer.replaceChildren(h('h2', {}, 'This can’t be arranged'), h('p', {}, error.message));
        list.replaceChildren();
        actions.replaceChildren();
      }
      if (request === mine) answer.classList.remove('waiting');
    }, delay);
  }

  function draw() {
    const { result, dealt, smallest, transposed, folded, players, tracks: found } = current;
    const missing = state.absent.size;
    const lines = [];
    if (missing) lines.push(`With ${missing === 1 ? 'one person' : `${missing} people`} missing. Everyone else keeps their angklungs.`);
    if (!missing && dealt.lost > result.lost) lines.push(`Handing the angklungs out in order would lose ${dealt.lost}.`);
    if (result.lost && smallest && smallest > players.length - missing) lines.push(`A group of ${smallest} can play all of them.`);
    if (transposed) lines.push(`Moved ${transposed > 0 ? 'up' : 'down'} ${Math.abs(transposed)} semitone${Math.abs(transposed) === 1 ? '' : 's'} to fit your angklungs.`);
    if (folded) lines.push(`${folded} note${folded === 1 ? ' was' : 's were'} still out of range and moved by an octave.`);
    answer.replaceChildren(h('h2', {}, result.lost ? `${result.lost} of ${result.notes} notes are lost` : `All ${result.notes} notes can be played`), ...lines.map((text) => h('p', {}, text)));

    list.replaceChildren(...players.map((hand, i) => h('li', { class: hand.length ? '' : 'absent' },
      h('strong', {}, `Player ${i + 1}`),
      h('span', { class: 'tubes' }, hand.length ? hand.map((midi) => h('span', { class: 'tube' }, instrument({ instrument: 'ANGKLUNG', midi: Math.max(62, Math.min(90, midi)) }), pitchName(midi))) : 'Not here'),
      h('button', { class: 'small', 'aria-pressed': String(!hand.length), 'aria-label': `Player ${i + 1} is missing`, onclick: () => {
        if (state.absent.has(i)) state.absent.delete(i);
        else if (state.absent.size + 1 < state.people) state.absent.add(i);
        else return void notice('Somebody has to be there.');
        update();
      } }, hand.length ? 'Missing' : 'Back'))));

    if (keyFor !== `${current.title} ${transposed}`) { // Keep a key the person chose while they try group sizes.
      keyFor = `${current.title} ${transposed}`;
      key.value = String(current.key.tonic);
    }
    tracks.hidden = found.length < 2;
    tracks.replaceChildren(h('legend', {}, 'Which parts of the file?'), ...found.map((track, i) => h('label', { class: 'check' },
      h('input', { type: 'checkbox', checked: track.chosen, onchange: (event) => {
        state.tracks ??= new Set(found.flatMap((t, n) => (t.chosen ? [n] : [])));
        if (event.target.checked) state.tracks.add(i);
        else state.tracks.delete(i);
        if (!state.tracks.size) {
          state.tracks.add(i);
          event.target.checked = true;
          return void notice('Keep at least one part.');
        }
        state.absent.clear();
        update();
      } }), `${track.name} (${track.notes} notes)`)));

    actions.replaceChildren(h('button', { class: 'main', onclick: print }, 'Print part sheets'), ...live());
  }

  function print() {
    paper.replaceChildren(...sheets(current, Number(key.value)));
    window.print();
  }

  function live() {
    const start = async (makeSong) => {
      try {
        const songId = state.file ? (await api('/songs', { method: 'POST', body: makeSong() })).id : state.songId;
        go(`/r/${(await api(`/rooms?songId=${encodeURIComponent(songId)}`, { method: 'POST' })).code}`);
      } catch (error) {
        notice(error.message);
      }
    };
    if (!state.file) return [h('button', { onclick: () => start() }, 'Play it live')];
    const total = Math.ceil(Math.max(...current.notes.map(([at]) => at)) / current.beatsPerBar + 1e-6);
    const suggested = Math.min(total, 16, Math.max(1, Math.round(18 / ((60 / current.bpm) * current.beatsPerBar))));
    const first = h('input', { type: 'number', id: 'first', min: 1, max: total, value: 1, required: true });
    const bars = h('input', { type: 'number', id: 'bars', min: 1, max: 16, value: suggested, required: true });
    return [h('form', { class: 'live', onsubmit: (event) => {
      event.preventDefault();
      start(() => {
        const data = form();
        data.set('firstBar', Number(first.value) - 1);
        data.set('bars', bars.value);
        return data;
      });
    } }, h('label', { for: 'first' }, 'Play live from bar'), first, h('label', { for: 'bars' }, 'for'), bars, h('span', {}, 'bars'), h('button', {}, 'Open a room'))];
  }

  show('arrange',
    h('header', {}, h('h1', {}, 'Any song, for as many people as you have'),
      h('p', {}, 'Everyone gets their own angklungs, chosen so that nobody has to play two at once.')),
    h('div', { class: 'desk' },
      h('div', { class: 'settings' },
        h('div', { class: 'people-count' }, h('label', { for: 'people' }, 'People'), count, people),
        h('fieldset', { class: 'songs' }, h('legend', {}, 'Song'),
          songs.map((song, i) => h('label', { class: 'wish' }, h('input', { type: 'radio', name: 'song', checked: i === 0, onchange: () => {
            Object.assign(state, { songId: song.id, file: null, tracks: null });
            state.absent.clear();
            update();
          } }), h('span', {}, h('strong', {}, song.title)))),
          h('label', { class: 'wish upload' }, uploadChoice, uploadName),
          upload),
        tracks,
        h('details', {}, h('summary', {}, 'Which angklungs do you have?'),
          h('div', { class: 'range' }, h('label', { for: 'low' }, 'From'), range('low', state.low, (v) => { state.low = v; }), h('label', { for: 'high' }, 'to'), range('high', state.high, (v) => { state.high = v; }))),
        h('div', { class: 'range' }, h('label', { for: 'key' }, 'On the sheets, 1 ='), key),
      ),
      h('div', { class: 'outcome' }, answer, actions, list)),
    paper);
  update();
  return () => {
    clearTimeout(timer);
    request?.abort();
  };
}
