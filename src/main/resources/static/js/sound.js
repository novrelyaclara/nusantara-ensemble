/** Instruments made from scratch: every sample is calculated, nothing is recorded. */

export const frequency = (midi) => 440 * 2 ** ((midi - 69) / 12);

/** Repeatable noise, so a rendered instrument is the same every time. */
function noise(seed) {
  let state = seed;
  return () => {
    state = (state * 1664525 + 1013904223) >>> 0;
    return state / 2147483648 - 1;
  };
}

/** One knock of an angklung's two bamboo tubes, tuned an octave apart. */
export function angklungKnock(freq, rate) {
  const out = new Float32Array(Math.round(rate * 0.32));
  const hiss = noise(7);
  let low = 0;
  for (let i = 0; i < out.length; i++) {
    const t = i / rate;
    low += (hiss() - low) * 0.35;
    const attack = Math.min(1, t / 0.002);
    const tone = 0.62 * Math.sin(2 * Math.PI * freq * t) * Math.exp(-t * 15) + 0.3 * Math.sin(4 * Math.PI * freq * t) * Math.exp(-t * 22);
    out[i] = attack * (tone + low * 0.3 * Math.exp(-t * 90));
  }
  return out;
}

/** The open, deep stroke in the middle of the drum. */
export function tifaDung(rate) {
  const out = new Float32Array(Math.round(rate * 0.5));
  const hiss = noise(11);
  let phase = 0;
  for (let i = 0; i < out.length; i++) {
    const t = i / rate;
    phase += (2 * Math.PI * (92 + 70 * Math.exp(-t * 28))) / rate;
    out[i] = Math.min(1, t / 0.002) * (0.95 * Math.sin(phase) * Math.exp(-t * 9) + hiss() * 0.12 * Math.exp(-t * 120));
  }
  return out;
}

/** The sharp stroke at the edge. */
export function tifaTak(rate) {
  const out = new Float32Array(Math.round(rate * 0.18));
  const hiss = noise(13);
  for (let i = 0; i < out.length; i++) {
    const t = i / rate;
    const ring = Math.sin(2 * Math.PI * 410 * t) + 0.6 * Math.sin(2 * Math.PI * 655 * t);
    out[i] = Math.min(1, t / 0.001) * (0.33 * ring * Math.exp(-t * 38) + hiss() * 0.28 * Math.exp(-t * 75));
  }
  return out;
}

/** A large gong. Two nearly equal tones give the slow waves (ombak) that make it breathe. */
export function gong(rate) {
  const out = new Float32Array(Math.round(rate * 5));
  const partials = [[65.4, 0.5, 0.7], [66.9, 0.34, 0.7], [131.5, 0.2, 1.1], [178, 0.1, 1.9], [246, 0.07, 2.6], [331, 0.04, 3.8]];
  for (let i = 0; i < out.length; i++) {
    const t = i / rate;
    let value = 0;
    for (const [f, level, decay] of partials) value += level * Math.sin(2 * Math.PI * f * t) * Math.exp(-t * decay);
    out[i] = value * Math.min(1, t / 0.012) * Math.min(1, (5 - t) / 0.3);
  }
  return out;
}

export class Band {
  #context = null;
  #output = null;
  #buffers = new Map();
  #shift = null; // audio time minus local time, in seconds

  /** Must be called from a tap or click, or browsers keep the sound off. */
  async start() {
    if (!this.#context) {
      this.#context = new AudioContext({ latencyHint: 'interactive' });
      const limiter = this.#context.createDynamicsCompressor(); // 30 players at once must not distort.
      limiter.threshold.value = -12;
      limiter.ratio.value = 8;
      this.#output = this.#context.createGain();
      this.#output.gain.value = 0.7;
      this.#output.connect(limiter).connect(this.#context.destination);
    }
    if (this.#context.state !== 'running') await this.#context.resume();
  }

  get running() {
    return this.#context?.state === 'running';
  }

  /** @param {{instrument: string, id: string, midi: number}} part */
  #buffer(part) {
    const key = part.midi ?? part.id;
    if (!this.#buffers.has(key)) {
      const rate = this.#context.sampleRate;
      const samples = part.instrument === 'ANGKLUNG' ? angklungKnock(frequency(part.midi), rate)
        : part.instrument === 'GONG' ? gong(rate) : part.id === 'dung' ? tifaDung(rate) : tifaTak(rate);
      const buffer = this.#context.createBuffer(1, samples.length, rate);
      buffer.copyToChannel(samples, 0);
      this.#buffers.set(key, buffer);
    }
    return this.#buffers.get(key);
  }

  /** Render ahead of time, so the first note isn't late. */
  prepare(parts) {
    if (this.#context) parts.forEach((part) => this.#buffer(part));
  }

  /** @param {number|null} local performance.now() time to be heard at, or null for right away */
  play(part, { local = null, length = 400, gain = 1 } = {}) {
    if (!this.running) return;
    const start = local === null ? this.#context.currentTime : this.#audioTime(local);
    if (part.instrument !== 'ANGKLUNG') {
      this.#knock(part, start, gain);
      return;
    }
    // Shaking an angklung is a quick run of knocks, never perfectly even.
    const knocks = Math.max(3, Math.round((length * 0.85) / 88));
    for (let i = 0; i < knocks; i++) {
      this.#knock(part, start + i * 0.088 + (i ? Math.random() * 0.012 : 0), gain * (i ? 0.5 + Math.random() * 0.22 : 0.85));
    }
  }

  tick(local, strong) {
    if (!this.running) return;
    const at = this.#audioTime(local);
    const tone = this.#context.createOscillator();
    const level = this.#context.createGain();
    tone.frequency.value = strong ? 1320 : 990;
    level.gain.setValueAtTime(0.18, at);
    level.gain.exponentialRampToValueAtTime(0.001, at + 0.07);
    tone.connect(level).connect(this.#output);
    tone.start(at);
    tone.stop(at + 0.08);
  }

  #knock(part, at, gain) {
    const source = this.#context.createBufferSource();
    const level = this.#context.createGain();
    source.buffer = this.#buffer(part);
    level.gain.value = gain;
    source.connect(level).connect(this.#output);
    source.start(Math.max(at, this.#context.currentTime));
  }

  /** When to start a sound so it leaves the speaker at a local time, whatever this device's audio delay is. */
  #audioTime(local) {
    const context = this.#context;
    const stamp = context.getOutputTimestamp?.();
    const measured = stamp?.contextTime > 0
      ? stamp.contextTime - stamp.performanceTime / 1000
      : context.currentTime - (context.outputLatency || context.baseLatency || 0) - performance.now() / 1000;
    this.#shift = this.#shift === null || Math.abs(measured - this.#shift) > 0.05 ? measured : this.#shift + (measured - this.#shift) * 0.1;
    return local / 1000 + this.#shift;
  }
}
