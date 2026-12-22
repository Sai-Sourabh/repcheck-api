package com.repcheck.api.domain;

/**
 * How a set was done. Sets are only ever compared with sets of the same variant:
 * MAG close with MAG close, one side at a time with one side at a time.
 *
 * @param grip attachment and width such as BAR_WIDE or MAG_CLOSE, or null when it was not logged
 */
public record SetVariant(String grip, boolean unilateral) {

    public static final String GRIPS = "(BAR|MAG)_(CLOSE|REGULAR|WIDE)";

    /**
     * How many times the logged weight is moved per rep. One side at a time on a cable or machine moves it twice.
     * Dumbbell weights are logged per hand either way, so their volume does not change.
     */
    public static int sides(boolean unilateral, String equipment) {
        return unilateral && !"DUMBBELL".equals(equipment) ? 2 : 1;
    }
}
