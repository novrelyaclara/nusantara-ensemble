package com.nusantara.ensemble.room;

import java.util.Optional;
import java.util.function.UnaryOperator;

/** Where rooms live. Changes to the same room never overwrite each other. */
public interface RoomStore {
    /** @param changed false if the operation left the room as it was */
    record Update(Room room, boolean changed) {
    }

    /** False if the code is already taken. */
    boolean create(Room room);

    Optional<Room> find(String code);

    /**
     * Applies a change to the newest version of a room and saves it as the next version.
     *
     * @param change may run more than once, so it must only calculate
     */
    Update update(String code, UnaryOperator<Room> change);
}
