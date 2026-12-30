package com.nusantara.ensemble.song;

import org.springframework.stereotype.Component;

import java.util.Optional;

/** All songs, whether they come with the app or were uploaded. */
@Component
public class Songs {
    private final SongLibrary library;
    private final SongShelf shelf;

    public Songs(SongLibrary library, SongShelf shelf) {
        this.library = library;
        this.shelf = shelf;
    }

    public Optional<Song> find(String id) {
        return library.find(id).or(() -> shelf.find(id));
    }
}
