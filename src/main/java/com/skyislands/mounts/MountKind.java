package com.skyislands.mounts;

import java.util.Locale;

/**
 * The 6 Eldoria flying mounts. Every number is the starter number of the Planner's specs sheet (Jan 1, 2027), copied as it is.
 * {@link MountSettings} holds what the server uses right now: an admin can change each number while the server runs.
 */
public enum MountKind {
    //                id                     English                  French                          cruise boost glide stamina altitude carry turn seats deg/s weight
    CLOCKSHEET_GHOST("clocksheet_ghost", "Clocksheet Ghost", "Fantôme Drap-Horloge", 8, 11, 9, 120, 8, 0, 7, 0, 90, 3),
    GEAR_ZOMBIE_BALLOON("gear_zombie_balloon", "Gear Zombie Balloon", "Ballon Zombie Engrenage", 10, 13, 7, 180, 7, 9, 6, 0, 70, 5),
    GHOST_PIRATE_BOAT("ghost_pirate_boat", "Ghost Pirate Boat", "Bateau Pirate Fantôme", 9, 12, 8, 300, 6, 18, 5, 1, 55, 7),
    PENDULUM_BAT("pendulum_bat", "Pendulum Bat", "Chauve-souris Pendule", 14, 19, 6, 90, 9, 0, 10, 0, 140, 2),
    TOY_TRAIN_WHALE("toy_train_whale", "Toy Train Whale", "Baleine Train Jouet", 8, 10, 9, 420, 5, 36, 4, 1, 45, 9),
    CRYSTAL_COFFIN_KITE("crystal_coffin_kite", "Crystal Coffin Kite", "Cerf-volant Cercueil de Cristal", 12, 20, 5, 75, 8, 0, 9, 0, 120, 3);

    public final String id, english, french;
    public final double cruise, boost, glide, stamina, altitude, carry, turn, passengers, turnDegrees, weight;

    MountKind(String id, String english, String french, double cruise, double boost, double glide, double stamina, double altitude,
              double carry, double turn, double passengers, double turnDegrees, double weight) {
        this.id = id;
        this.english = english;
        this.french = french;
        this.cruise = cruise;
        this.boost = boost;
        this.glide = glide;
        this.stamina = stamina;
        this.altitude = altitude;
        this.carry = carry;
        this.turn = turn;
        this.passengers = passengers;
        this.turnDegrees = turnDegrees;
        this.weight = weight;
    }

    /** How big it is: the small ones are the free first mount. */
    public enum Size {SMALL, MEDIUM, BIG}

    public Size size() {
        return switch (this) {
            case CLOCKSHEET_GHOST, PENDULUM_BAT, CRYSTAL_COFFIN_KITE -> Size.SMALL;
            case GEAR_ZOMBIE_BALLOON -> Size.MEDIUM;
            case GHOST_PIRATE_BOAT, TOY_TRAIN_WHALE -> Size.BIG;
        };
    }

    /** The role and the model of this mount in our files: SkyIslands_Mount_Clocksheet_Ghost. */
    public String role() {
        StringBuilder s = new StringBuilder("SkyIslands_").append("Mount");
        for (String w : id.split("_")) s.append('_').append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        return s.toString();
    }

    /** By its id, in any case and with spaces or lines: "Pendulum Bat" works too. Null when there is none. */
    public static MountKind of(String text) {
        if (text == null) return null;
        String t = text.trim().toLowerCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
        for (MountKind k : values()) if (k.id.equals(t)) return k;
        return null;
    }
}
