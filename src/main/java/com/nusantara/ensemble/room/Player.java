package com.nusantara.ensemble.room;

import com.nusantara.ensemble.song.Instrument;

/**
 * Someone in a room.
 *
 * @param secret     proves identity when a dropped connection comes back
 * @param connection the live connection that currently speaks for this player
 * @param wish       instrument they asked for, or null for any
 */
public record Player(String id, String name, String secret, String connection, Instrument wish) {
    Player on(String newConnection) {
        return new Player(id, name, secret, newConnection, wish);
    }
}
