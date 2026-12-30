package com.nusantara.ensemble.live;

/** The time all servers and players agree on, in milliseconds. */
public interface SharedClock {
    long now();
}
