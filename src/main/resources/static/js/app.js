import { arrangePage } from './arrange.js';
import { h, instrument, notice, partName } from './dom.js';
import { msPerBeat, notesOf, placeTap, roundMs, schedule, TOLERANCE_MS } from './music.js';
import { RoomConnection } from './net.js';
import { pack, unpack } from './recording.js';
import { Robot } from './robot.js';
import { Band } from './sound.js';
import { drawCircle, drawLanes } from './stage.js';

const app = document.getElementById('app');
const band = new Band();
const MAX_PLAYERS = 40;
const ROBOTS_AT_ONCE = 5;

/** Songs that come with the app. */
let songs = [];
const uploaded = new Map();
let leavePage = () => {};

/** Private browsing can refuse storage. Nothing here depends on it. */
const memory = {
  get(store, key) {
    try { return store().getItem(key); } catch { return null; }
  },
  set(store, key, value) {
    try { store().setItem(key, value); } catch { /* Only a convenience: the name or place is asked for again. */ }
  },
};
const local = () => localStorage;
const session = () => sessionStorage;

async function api(path, options) {
  const response = await fetch(`/api${path}`, options);
  const body = await response.json().catch(() => ({}));
  if (!response.ok) throw Object.assign(new Error(body.detail ?? 'The server did not answer properly. Try again.'), { status: response.status });
  return body;
}

function go(path) {
  history.pushState(null, '', path);
  route();
}

function show(name, ...content) {
  const samePage = app.className === name;
  const focused = app.contains(document.activeElement) ? document.activeElement : null;
  app.className = name;
  app.replaceChildren(...content.flat().filter(Boolean));
  if (!samePage) scrollTo(0, 0);
  else if (focused) {
    // The lobby redraws when people come and go. Whoever uses a keyboard should keep their place.
    [...app.querySelectorAll(focused.tagName)].find((n) => n.value === focused.value && n.textContent === focused.textContent)?.focus({ preventScroll: true });
  }
}

async function route() {
  leavePage();
  leavePage = () => {};
  const [, page, id] = location.pathname.split('/');
  try {
    if (!songs.length) songs = await api('/songs');
    if (page === 'r' && id) await joinPage(decodeURIComponent(id).toUpperCase());
    else if (page === 'replay') await replayPage(id);
    else if (page === 'arrange') leavePage = arrangePage({ show, api, go, songs });
    else homePage();
  } catch (error) {
    show('message', h('h1', {}, error.status === 404 ? 'Nothing here' : error.badLink ? 'This recording can’t be opened' : 'Can’t reach the ensemble'),
      h('p', {}, error.status === 404 ? 'This link is wrong, or the room has closed. Rooms close three hours after the last change.' : error.badLink ? `${error.message}. Copy the whole link and try again.` : 'Check your connection, then try again.'),
      h('button', { class: 'main', onclick: () => (error.status === 404 ? go('/') : route()) }, error.status === 404 ? 'Go to the start' : 'Try again'));
  }
}

// ---- Instruments you can touch ------------------------------------------------

/** @param play called with the part and the time of the touch */
function pad(part, play, key) {
  const node = h('button', { type: 'button', class: `pad ${part.instrument.toLowerCase()}`, 'data-part': part.id, 'aria-label': `Play ${partName(part.id)}` },
    instrument(part), h('span', { class: 'name' }, partName(part.id)), key && h('kbd', {}, key));
  const strike = (time) => {
    node.classList.remove('struck');
    void node.offsetWidth; // Restarts the shake when notes come quickly.
    node.classList.add('struck');
    play(part, time);
  };
  // pointerdown, because click waits until the finger lifts.
  node.addEventListener('pointerdown', (event) => {
    event.preventDefault();
    strike(event.timeStamp);
  });
  node.addEventListener('keydown', (event) => {
    if ((event.key === 'Enter' || event.key === ' ') && !event.repeat) {
      event.preventDefault();
      strike(event.timeStamp);
    }
  });
  // Screen readers activate buttons with a click that no pointer or key came before.
  node.addEventListener('click', (event) => event.detail === 0 && !event.pointerType && strike(performance.now()));
  node.strike = strike;
  return node;
}

// ---- Start ----------------------------------------------------------------------

function homePage() {
  const angklungs = songs.find((s) => s.id === 'pagi-di-pasar').parts.filter((p) => p.instrument === 'ANGKLUNG');
  const code = h('input', { id: 'code', name: 'code', maxlength: 5, autocomplete: 'off', autocapitalize: 'characters', spellcheck: 'false', required: true, placeholder: 'ABCDE' });
  const start = h('button', { class: 'main', onclick: async () => {
    start.disabled = true;
    try {
      go(`/r/${(await api('/rooms', { method: 'POST' })).code}`);
    } catch (error) {
      notice(error.message);
      start.disabled = false;
    }
  } }, 'Start a room');
  const join = h('form', { onsubmit: async (event) => {
    event.preventDefault();
    const value = code.value.trim().toUpperCase();
    try {
      await api(`/rooms/${encodeURIComponent(value)}`);
      go(`/r/${value}`);
    } catch (error) {
      notice(error.message);
    }
  } }, h('label', { for: 'code' }, 'Have a code?'), h('div', { class: 'together' }, code, h('button', {}, 'Join room')));
  show('home',
    h('header', {}, h('h1', {}, 'One angklung plays one note. A song needs all of us.'),
      h('p', {}, 'Play angklung, tifa and gong together, live, from anywhere. Each phone becomes an instrument.')),
    h('div', { class: 'rack', role: 'group', 'aria-label': 'Try the angklung' },
      angklungs.map((part) => pad(part, async () => { await band.start(); band.play(part); }))),
    h('div', { class: 'choices' }, start, join),
    h('p', {}, 'Teaching a group? ', h('a', { href: '/arrange' }, 'Arrange any song for your number of people')));
}

// ---- Join -----------------------------------------------------------------------

async function joinPage(code) {
  await api(`/rooms/${encodeURIComponent(code)}`);
  const saved = JSON.parse(memory.get(session, `room:${code}`) ?? 'null');
  const name = h('input', { id: 'name', maxlength: 20, required: true, autocomplete: 'nickname', value: memory.get(local, 'name') ?? '' });
  const wishes = [['', 'Anything'], ['ANGKLUNG', 'Angklung'], ['TIFA', 'Tifa'], ['GONG', 'Gong']];
  show('join', h('h1', {}, `Join room ${code}`),
    h('form', { onsubmit: async (event) => {
      event.preventDefault();
      const wish = new FormData(event.target).get('wish');
      memory.set(local, 'name', name.value.trim());
      await band.start();
      roomPage(code, { name: name.value.trim(), wish, ...saved });
    } },
      h('label', { for: 'name' }, 'Your name'), name,
      h('fieldset', {}, h('legend', {}, 'What would you like to play?'),
        wishes.map(([value, label], i) => h('label', { class: 'wish' }, h('input', { type: 'radio', name: 'wish', value, checked: i === 0 }), h('span', {}, label)))),
      h('button', { class: 'main' }, 'Join room')),
    h('p', { class: 'quiet' }, 'Turn your sound on. On an iPhone, switch off silent mode too.'));
}

// ---- Room -----------------------------------------------------------------------

function roomPage(code, identity) {
  const connection = new RoomConnection(code, identity, (playerId, secret) => memory.set(session, `room:${code}`, JSON.stringify({ playerId, secret })));
  let room = null;
  let song = null;
  let hits = [];
  let tapped = new Set();
  let sounded = new Set();
  let performanceId = null;
  let frame = null;
  let stage = null;
  let shaking = false;
  let closed = false;
  const robots = [];
  let handover = { until: 0, names: [], parts: [] };

  const myParts = () => (room ? song.parts.filter((p) => room.parts[p.id].includes(connection.me)).map((p) => p.id) : []);
  const isHost = () => room.hostId === connection.me;
  const nameOf = (id) => room.players.find((p) => p.id === id)?.name ?? 'Someone';
  const elapsed = (time = performance.now()) => connection.clock.toShared(time) - room.performance.startAt;
  const partOf = (id) => song.parts.find((p) => p.id === id);

  function tap(part, time) {
    if (room.phase !== 'PLAYING' || !connection.clock.ready) {
      band.play(part);
      return;
    }
    const now = elapsed(time);
    const place = placeTap(song, part.id, now);
    band.play(part, { length: place.note?.length ?? 300 });
    if (place.round < 0 || place.round >= song.rounds) return;
    connection.send({ type: 'hit', part: part.id, round: place.round, at: place.at });
    if (place.note && Math.abs(place.off) <= TOLERANCE_MS) {
      tapped.add(`${part.id}:${place.round}:${notesOf(song, part.id).findIndex((n) => n.at === place.note.at)}`);
      feedback(Math.abs(place.off) < 70 ? 'Right on time' : place.off < 0 ? 'A little early' : 'A little late');
    } else feedback('Watch the line');
  }

  let feedbackTimer;
  function feedback(text) {
    if (!stage) return;
    stage.feedback.textContent = text;
    clearTimeout(feedbackTimer);
    feedbackTimer = setTimeout(() => { if (stage) stage.feedback.textContent = ''; }, 700);
  }

  // Sounds are handed to the audio system a moment ahead, which plays them to the exact sample.
  const conductor = setInterval(() => {
    if (room?.phase !== 'PLAYING' || !connection.clock.ready) return;
    const now = performance.now();
    const beat = msPerBeat(song);
    const start = room.performance.startAt;
    for (let i = 4; i > 0; i--) play(`tick${i}`, start - i * beat, (at) => band.tick(at, i === 4));
    for (const event of schedule(song, start, hits, connection.me, myParts())) {
      play(event.key, event.time, (at) => band.play(partOf(event.part), { local: at, length: event.length, gain: event.gain }));
    }
    function play(key, shared, sound) {
      const at = connection.clock.toLocal(shared);
      if (at > now + 200 || at < now - 40 || sounded.has(key)) return;
      sounded.add(key);
      sound(at);
    }
  }, 40);

  function playedLastRound(round) {
    if (round < 1) return null;
    const last = hits.filter((hit) => hit.round === round - 1);
    return (part, index) => {
      const { at } = notesOf(song, part)[index];
      return last.some((hit) => hit.part === part && Math.abs(hit.at - at) <= TOLERANCE_MS);
    };
  }

  function animate() {
    frame = requestAnimationFrame(animate);
    if (!stage || room.phase !== 'PLAYING' || !connection.clock.ready) return;
    const now = elapsed();
    const length = roundMs(song);
    const round = Math.floor(now / length);
    drawCircle(stage.circle, song, now < 0 ? null : now % length, myParts(), playedLastRound(round));
    drawLanes(stage.lanes, song, now, myParts(), tapped);
    const text = now < 0 ? `Starts in ${Math.ceil(-now / 1000)}` : round >= song.rounds ? 'Listen: this was you, together' : `Round ${round + 1} of ${song.rounds}`;
    if (stage.round.textContent !== text) stage.round.textContent = text;
  }

  function pads() {
    const mine = myParts();
    const box = h('div', { class: `pads${mine.length > 6 ? ' many' : ''}`, role: 'group', 'aria-label': 'Your instruments' }, mine.map((id, i) => pad(partOf(id), tap, '1234567890-='[i] ?? '\u00a0')));
    // Alone with a big song there are more instruments than fit. Then notes and instruments scroll sideways together.
    stage?.board.style.setProperty('--instruments', mine.length);
    return box;
  }

  function shakeButton() {
    const canShake = 'DeviceMotionEvent' in window && matchMedia('(pointer: coarse)').matches;
    if (!canShake || shaking || !myParts().some((id) => partOf(id).instrument === 'ANGKLUNG')) return null;
    return h('button', { class: 'small', onclick: async (event) => {
      try {
        if (DeviceMotionEvent.requestPermission && (await DeviceMotionEvent.requestPermission()) !== 'granted') throw new Error('refused');
        shaking = true;
        addEventListener('devicemotion', onShake);
        event.target.remove();
        notice('Shake your phone to play your angklung.');
      } catch {
        notice('Shaking needs permission to use motion. You can still tap.');
      }
    } }, 'Shake to play');
  }

  let lastShake = 0;
  function onShake(event) {
    const a = event.acceleration;
    if (!a || a.x === null || event.timeStamp - lastShake < 220 || Math.hypot(a.x, a.y, a.z) < 13) return;
    lastShake = event.timeStamp;
    const mine = myParts().map(partOf).filter((p) => p.instrument === 'ANGKLUNG');
    if (!mine.length) return;
    // With several angklungs, a shake means the one whose note is due.
    const due = (part) => (room.phase === 'PLAYING' ? Math.abs(placeTap(song, part.id, elapsed(event.timeStamp)).off ?? 1e9) : 0);
    const part = mine.reduce((best, next) => (due(next) < due(best) ? next : best));
    app.querySelector(`[data-part="${CSS.escape(part.id)}"]`)?.strike(event.timeStamp);
  }

  function people() {
    return h('ul', { class: 'people' }, room.players.map((player) => {
      const parts = song.parts.filter((p) => room.parts[p.id].includes(player.id)).map((p) => partName(p.id));
      return h('li', {}, h('strong', {}, player.name), player.id === room.hostId && ', host', player.id === connection.me && ' (you)', h('span', {}, parts.join(', ')));
    }));
  }

  async function shareRecording(id) {
    try {
      const saved = await api(`/performances/${id}`);
      await share(`${location.origin}/replay#${pack(saved, songs.map((s) => s.id))}`, `Listen to us play ${song.title}`, 'Link copied. The recording is in the link itself, so it never expires.');
    } catch (error) {
      notice(error.message);
    }
  }

  async function share(link, text, copied) {
    try {
      if (navigator.share && matchMedia('(pointer: coarse)').matches) await navigator.share({ title: 'Nusantara Ensemble', text, url: link });
      else {
        await navigator.clipboard.writeText(link);
        notice(copied);
      }
    } catch (error) {
      if (error.name !== 'AbortError') notice(`Share this link: ${link}`);
    }
  }

  const shareButton = () => h('button', { onclick: () => share(`${location.origin}/r/${code}`, 'Come play with me', 'Link copied. Send it to your friends.') }, 'Invite friends');

  const startButton = (label) => h('button', { class: 'main', onclick: () => connection.send({ type: 'start' }) }, label);
  const hostName = () => h('p', { class: 'quiet' }, `${nameOf(room.hostId)} starts the song.`);

  const songById = async (id) => songs.find((s) => s.id === id) ?? uploaded.get(id) ?? api(`/songs/${encodeURIComponent(id)}`);

  function robotButtons() {
    const free = MAX_PLAYERS - room.players.length;
    return h('div', { class: 'choices' },
      free >= ROBOTS_AT_ONCE && h('button', { class: 'small', onclick: () => {
        for (let i = 0; i < ROBOTS_AT_ONCE; i++) robots.push(new Robot({ urls: [location.origin], code, index: robots.length, loadSong: songById }));
      } }, `Add ${ROBOTS_AT_ONCE} robots`),
      robots.length > 0 && h('button', { class: 'small', onclick: () => {
        robots.splice(0).forEach((robot) => robot.quit());
      } }, 'Send the robots home'));
  }

  function lobby() {
    stage = null;
    const picker = h('fieldset', { class: 'songs', disabled: !isHost() }, h('legend', {}, 'Song'), (songs.includes(song) ? songs : [song, ...songs]).map((s) =>
      h('label', { class: 'wish' }, h('input', { type: 'radio', name: 'song', value: s.id, checked: s.id === song.id, onchange: () => connection.send({ type: 'choose', songId: s.id }) }),
        h('span', {}, h('strong', {}, s.title), s.about))));
    show('lobby', h('header', {}, h('div', {}, h('p', {}, 'Room code'), h('h1', { class: 'code' }, code)), shareButton()),
      h('section', { class: 'mine' }, h('h2', {}, 'Your instruments. Try them.'), pads(), shakeButton()),
      h('section', {}, h('h2', {}, room.players.length === 1 ? 'Only you so far' : `${room.players.length} players`), people(), isHost() && robotButtons()),
      picker, song.parts.length > 6 * room.players.length && h('p', { class: 'quiet' }, `This song has ${song.parts.length} instruments. It gets easier with more friends.`),
      isHost() ? startButton('Start the song') : hostName());
  }

  function playing() {
    stage = {
      round: h('h1', { 'aria-live': 'polite' }), feedback: h('p', { class: 'feedback' }),
      board: h('div', { class: 'board' }),
      circle: h('canvas', { class: 'circle', role: 'img', 'aria-label': 'The song as a circle' }), lanes: h('canvas', { class: 'lanes', 'aria-hidden': 'true' }),
    };
    show('playing', h('header', {}, h('div', {}, stage.round, h('p', {}, song.title), stage.feedback), stage.circle), stage.board, shakeButton());
    stage.board.append(stage.lanes, pads());
  }

  function finished() {
    stage = null;
    const { id, score, roundScores } = room.performance;
    show('finished', h('header', {}, h('p', {}, `You played ${song.title}`), h('h1', {}, `${score}% of the notes, together`)),
      h('ol', { class: 'rounds' }, roundScores.map((value, i) => h('li', {}, h('span', {}, `Round ${i + 1}`), h('progress', { max: 100, value, 'aria-label': `Round ${i + 1}` }), h('span', {}, `${value}%`)))),
      h('div', { class: 'choices' }, isHost() ? startButton('Play it again') : hostName(),
        isHost() && h('button', { onclick: () => connection.send({ type: 'choose', songId: song.id }) }, 'Back to the lobby'),
        h('button', { onclick: () => shareRecording(id) }, 'Share the recording'), h('a', { href: `/replay/${id}`, target: '_blank' }, 'Listen to it')));
  }

  let newest = 0;
  connection.addEventListener('room', async ({ detail }) => {
    if (detail.version < newest) return;
    newest = detail.version;
    if (!songs.some((s) => s.id === detail.songId) && !uploaded.has(detail.songId)) {
      try {
        uploaded.set(detail.songId, await songById(detail.songId));
      } catch (error) {
        return notice(error.message);
      }
      if (detail.version < newest || closed) return; // Something newer arrived meanwhile.
    }
    const before = room && room.songId === detail.songId ? { room, parts: myParts() } : null;
    const drawn = room && `${room.phase}${room.performance?.id}`;
    room = detail;
    song = songs.find((s) => s.id === room.songId) ?? uploaded.get(room.songId);
    band.prepare(song.parts);
    if (room.performance?.id !== performanceId) {
      performanceId = room.performance?.id;
      hits = [];
      tapped = new Set();
      sounded = new Set();
    }
    if (room.phase === 'PLAYING') {
      const mine = myParts();
      if (drawn !== `PLAYING${room.performance.id}` || !stage) playing();
      else if (before.parts.join() !== mine.join()) {
        app.querySelector('.pads').replaceWith(pads());
        const gained = mine.filter((id) => !before.parts.includes(id));
        for (const id of gained) app.querySelector(`[data-part="${CSS.escape(id)}"]`).classList.add('new');
        if (gained.length) {
          // Several people can leave at once, for example when their Wi-Fi goes. Tell it as one story.
          if (performance.now() > handover.until) handover = { names: [], parts: [] };
          handover.until = performance.now() + 3000;
          handover.names.push(...before.room.players.filter((p) => !room.players.some((q) => q.id === p.id)).map((p) => p.name));
          handover.parts = [...handover.parts, ...gained].filter((id) => mine.includes(id));
          const who = handover.names.length === 0 ? '' : handover.names.length === 1 ? `${handover.names[0]} left. ` : `${handover.names.length} players left. `;
          notice(`${who}You now play ${new Intl.ListFormat('en').format(handover.parts.map(partName))}.`);
        }
      }
    } else if (room.phase === 'FINISHED') finished();
    else lobby();
  });
  connection.addEventListener('hit', ({ detail }) => {
    const known = hits.some((x) => x.player === detail.player && x.part === detail.part && x.round === detail.round && x.at === detail.at);
    if (!known) hits.push(detail);
  });
  connection.addEventListener('status', ({ detail }) => {
    document.body.classList.toggle('reconnecting', detail === 'reconnecting');
    if (detail === 'reconnecting') notice('Connection lost. Getting you back in.');
  });
  connection.addEventListener('problem', ({ detail }) => notice(detail));
  connection.addEventListener('refused', ({ detail }) => {
    leavePage();
    leavePage = () => {};
    show('message', h('h1', {}, room ? 'This room has ended' : 'You can’t join this room'),
      h('p', {}, room ? 'The server restarted, or nobody played for a long time. Start a new room and share its code.' : detail),
      h('button', { class: 'main', onclick: () => go('/') }, 'Go to the start'));
  });

  const onKey = (event) => {
    if (event.repeat || event.ctrlKey || event.metaKey || event.altKey || event.target.matches('input')) return;
    const index = '1234567890-='.indexOf(event.key);
    if (index >= 0) app.querySelectorAll('.pads .pad')[index]?.strike(event.timeStamp);
  };
  addEventListener('keydown', onKey);
  frame = requestAnimationFrame(animate);
  show('message', h('p', {}, 'Joining the room'));

  leavePage = () => {
    closed = true;
    robots.forEach((robot) => robot.quit());
    connection.close();
    clearInterval(conductor);
    cancelAnimationFrame(frame);
    removeEventListener('keydown', onKey);
    removeEventListener('devicemotion', onShake);
    document.body.classList.remove('reconnecting');
  };
}

// ---- Recording --------------------------------------------------------------------

async function replayPage(id) {
  let saved;
  if (id) {
    saved = await api(`/performances/${encodeURIComponent(id)}`);
    // From here on the address holds the recording itself, so whoever copies it has a link that lasts.
    history.replaceState(null, '', `/replay#${pack(saved, songs.map((s) => s.id))}`);
  } else {
    try {
      saved = unpack(location.hash.slice(1), songs);
    } catch (error) {
      throw Object.assign(error, { badLink: true });
    }
  }
  const { song } = saved;
  const length = roundMs(song);
  const total = length * song.rounds;
  const circle = h('canvas', { class: 'circle', role: 'img', 'aria-label': 'The song as a circle' });
  const status = h('p', { 'aria-live': 'polite' }, '');
  let startedAt = null;
  let next = 0;
  const notes = saved.hits.map((hit) => ({ ...hit, time: hit.round * length + hit.at })).sort((a, b) => a.time - b.time);

  const button = h('button', { class: 'main', onclick: async () => {
    await band.start();
    band.prepare(song.parts);
    startedAt = performance.now() + 600;
    next = 0;
    button.textContent = 'Play from the start';
  } }, 'Play the recording');
  const conductor = setInterval(() => {
    if (startedAt === null) return;
    for (; next < notes.length && startedAt + notes[next].time < performance.now() + 200; next++) {
      const { part, time } = notes[next];
      band.play(song.parts.find((p) => p.id === part), { local: startedAt + time, length: placeTap(song, part, time).note?.length ?? 300, gain: 0.85 });
    }
  }, 40);
  let frame;
  const animate = () => {
    frame = requestAnimationFrame(animate);
    const now = startedAt === null ? null : performance.now() - startedAt;
    const active = now !== null && now >= 0 && now < total;
    const round = active ? Math.floor(now / length) : 0;
    const heard = saved.hits.filter((hit) => hit.round === round);
    drawCircle(circle, song, active ? now % length : null, [], (part, index) =>
      heard.some((hit) => hit.part === part && Math.abs(hit.at - notesOf(song, part)[index].at) <= TOLERANCE_MS));
    const text = active ? `Round ${round + 1} of ${song.rounds}` : '';
    if (status.textContent !== text) status.textContent = text;
  };
  const names = new Intl.ListFormat('en').format(saved.players);
  show('replay', h('h1', {}, song.title), h('p', {}, `Played by ${names} on ${new Date(saved.startedAt).toLocaleDateString('en', { dateStyle: 'long' })}`),
    circle, status, h('div', { class: 'choices' }, button, h('a', { href: '/' }, 'Start your own room')), h('p', { class: 'quiet' }, `${saved.score}% of the notes, together`));
  animate();
  leavePage = () => {
    clearInterval(conductor);
    cancelAnimationFrame(frame);
  };
}

addEventListener('popstate', route);
addEventListener('click', (event) => {
  // Links within the app don't reload it.
  const link = event.target.closest('a');
  if (!link || link.target || link.origin !== location.origin || event.ctrlKey || event.metaKey || event.shiftKey) return;
  event.preventDefault();
  go(link.pathname);
});
route();
