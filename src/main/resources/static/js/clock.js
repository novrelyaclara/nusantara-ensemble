/**
 * Keeps this device in step with the shared server clock.
 *
 * Each ping gives one estimate of the difference between the two clocks. Its error is at most half
 * the round trip, so the quickest recent ping is trusted and slow ones are ignored.
 */
export class SharedClock {
  #samples = [];
  #offset = null;

  get ready() {
    return this.#offset !== null;
  }

  /** Round trip of the best recent ping, in milliseconds. */
  get roundTrip() {
    return this.#samples.length ? Math.min(...this.#samples.map((s) => s.trip)) : null;
  }

  /** @param {number} sent @param {number} received local times @param {number} server shared time in between */
  sample(sent, received, server) {
    this.#samples.push({ trip: received - sent, offset: server - (sent + received) / 2 });
    if (this.#samples.length > 12) this.#samples.shift();
    const best = this.#samples.reduce((a, b) => (b.trip < a.trip ? b : a)).offset;
    // Ease small corrections in, so notes on screen never jump.
    if (this.#offset === null || Math.abs(best - this.#offset) > 40) this.#offset = best;
    else this.#offset += (best - this.#offset) * 0.25;
  }

  /** Shared time at a local moment. */
  toShared(local) {
    return local + this.#offset;
  }

  toLocal(shared) {
    return shared - this.#offset;
  }
}
