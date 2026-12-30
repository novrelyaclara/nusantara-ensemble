package com.nusantara.ensemble.live;

import java.util.Set;

/** When each player was last heard from. */
public interface Presence {
    void arrive(String room, String player, long now);

    /** False if the player was already given up on and has to join again. */
    boolean refresh(String room, String player, long now);

    void depart(String room, String player);

    Set<String> silentSince(String room, long time);
}
