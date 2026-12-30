package com.nusantara.ensemble.song;

import java.util.Optional;

/** Songs people uploaded. They stay for a day after they were last used. */
public interface SongShelf {
    void put(Song song);

    Optional<Song> find(String id);
}
