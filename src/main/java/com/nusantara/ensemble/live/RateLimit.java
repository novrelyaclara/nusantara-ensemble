package com.nusantara.ensemble.live;

public interface RateLimit {
    /** True until the key has been used more often than allowed in the current minute. */
    boolean allow(String key, int perMinute);
}
