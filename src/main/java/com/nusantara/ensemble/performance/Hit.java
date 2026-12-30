package com.nusantara.ensemble.performance;

/**
 * One note someone played.
 *
 * @param at milliseconds from the start of the round. Slightly negative when a player anticipates beat one.
 */
public record Hit(String player, String part, int round, int at) {
}
