package com.nusantara.ensemble.arrange;

/** One written note. Times are in quarter notes from the start of the piece. */
public record Note(double start, double length, int pitch) {
    public double end() {
        return start + length;
    }
}
