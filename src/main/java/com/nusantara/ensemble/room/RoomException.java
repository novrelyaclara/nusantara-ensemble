package com.nusantara.ensemble.room;

/** A problem worth telling the player about, in words meant for them. */
public class RoomException extends RuntimeException {
    public RoomException(String message) {
        super(message);
    }
}
