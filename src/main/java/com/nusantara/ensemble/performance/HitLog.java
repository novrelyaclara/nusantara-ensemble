package com.nusantara.ensemble.performance;

import java.util.List;
import java.util.UUID;

/** Notes of a performance in progress. */
public interface HitLog {
    void add(UUID performance, Hit hit);

    List<Hit> all(UUID performance);
}
