package com.nusantara.ensemble.live;

import com.nusantara.ensemble.room.Room;

import java.util.List;
import java.util.Map;

/** What players may see of a room. Secrets and connection ids stay on the server. */
public record RoomView(String type, long version, String code, String songId, Room.Phase phase, String hostId,
                       List<Member> players, Map<String, List<String>> parts, Room.Performance performance) {
    public record Member(String id, String name) {
    }

    public static RoomView of(Room room) {
        return new RoomView("room", room.version(), room.code(), room.songId(), room.phase(), room.hostId(),
                room.players().stream().map(p -> new Member(p.id(), p.name())).toList(), room.parts(), room.performance());
    }
}
