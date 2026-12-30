package com.nusantara.ensemble.arrange;

import java.util.List;

/**
 * What one person can physically do. All rules about hands are here and nowhere else.
 *
 * <p>To play two different instruments in a row, you must sound the first, put it down and take the
 * next. If the second starts too soon, or while the first should still ring, one of the two is lost.
 * If there is only a little time, the first is cut short.
 */
public final class Playability {
    /** From the start of one note to the start of the next on another instrument. */
    public static final double CHANGE_MS = 400;
    /** Two notes may touch or overlap by this much without counting as played together. */
    static final double OVERLAP_MS = 60;
    /** Time to put an instrument down. A note without it before the next one is cut short. */
    static final double RELEASE_MS = 200;

    private Playability() {
    }

    /** One note as somebody plays it. */
    public record Event(double startMs, double endMs, int part) {
    }

    public record Count(int notes, int lost, int cutShort) {
        Count plus(Count other) {
            return new Count(notes + other.notes, lost + other.lost, cutShort + other.cutShort);
        }
    }

    static boolean collide(Event first, Event second) {
        return second.startMs - first.startMs < CHANGE_MS || first.endMs - second.startMs > OVERLAP_MS;
    }

    static boolean rushed(Event first, Event second) {
        return second.startMs - first.endMs < RELEASE_MS;
    }

    /**
     * Plays one person's notes through in order. Whatever collides with the note they are busy with is lost.
     *
     * @param events notes on this person's instruments, sorted by start
     */
    public static Count playThrough(List<Event> events) {
        Event busy = null;
        int lost = 0;
        int cut = 0;
        for (Event event : events) {
            if (busy != null && busy.part != event.part && collide(busy, event)) {
                lost++;
                continue;
            }
            if (busy != null && busy.part != event.part && rushed(busy, event)) {
                cut++;
            }
            busy = event;
        }
        return new Count(events.size(), lost, cut);
    }
}
