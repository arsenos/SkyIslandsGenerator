package com.skyislands.season;

import java.time.LocalDate;
import java.time.MonthDay;
import java.util.List;

/** One season of the year (Pull #62): its days (month and day, may go over New Year), its line for who joins, what falls on the lobby, its contest themes and its song. Plain Java. */
public record Season(String id, String name, String nameFr, String from, String to, String welcome, String welcomeFr, List<String> particles, List<String> themes, String song) {

    /** Duet's four, adopted on January 2, 2027. The themes are names of vote/VoteTheme; the song is the title of one of ours; particles: the first one the game knows. */
    static final List<Season> DEFAULTS = List.of(
            new Season("winter", "Winter Lanterns", "Lanternes d'hiver", "12-01", "01-07", "Winter Lanterns has begun. Snow falls on the lobby: come and see!",
                    "Les Lanternes d'hiver ont commencé. La neige tombe sur le lobby : viens voir !", List.of("Snow_Light", "Snow_Heavy"),
                    List.of("Winter feast", "Night market", "Cozy tavern", "Crystal cave"), "Lantern Night"),
            new Season("spring", "Spring Bloom", "Éclosion du printemps", "03-20", "04-20", "Spring Bloom has begun. Butterflies are back on the lobby!",
                    "L'Éclosion du printemps a commencé. Les papillons sont de retour au lobby !", List.of("Butterflies_GS", "Leaves_Oak_Wind"),
                    List.of("Sky garden", "Fairy ring", "Old farm", "Treehouse town"), "Golden Morning"),
            new Season("summer", "Summer Winds", "Vents d'été", "06-24", "07-24", "Summer Winds has begun. Leaves dance over the lobby!",
                    "Les Vents d'été ont commencé. Les feuilles dansent au-dessus du lobby !", List.of("Leaves_Oak_Wind"),
                    List.of("Pirate cove", "Sky port", "Desert oasis", "Tiny village"), "Open Sky"),
            new Season("autumn", "Haunted Harvest", "Récolte hantée", "10-10", "11-02", "Haunted Harvest has begun. Watch out for what moves in the leaves!",
                    "La Récolte hantée a commencé. Attention à ce qui bouge dans les feuilles !", List.of("Leaves_Autumn_Forest_Wind", "Leaves_Oak_Wind"),
                    List.of("Haunted harbor", "Ghost town", "Wizard's tower", "Lost temple"), "Midnight Gate"));

    /** Everything there, or this season can't be used. */
    boolean whole() {
        if (id == null || id.isBlank() || name == null || name.isBlank() || from == null || to == null) return false;
        try {
            MonthDay.parse("--" + from);
            MonthDay.parse("--" + to);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    boolean on(LocalDate day) {
        MonthDay a = MonthDay.parse("--" + from), b = MonthDay.parse("--" + to), d = MonthDay.from(day);
        return a.isAfter(b) ? !d.isBefore(a) || !d.isAfter(b) : !d.isBefore(a) && !d.isAfter(b);
    }

    public String name(boolean french) {
        return french && nameFr != null && !nameFr.isBlank() ? nameFr : name;
    }

    String welcome(boolean french) {
        String s = french && welcomeFr != null && !welcomeFr.isBlank() ? welcomeFr : welcome;
        return s == null ? "" : s;
    }

    /** The song's name in the game: "Open Sky" is SkyIslands_Own_Song_Open_Sky_1. "" = none. */
    String songId() {
        return song == null || song.isBlank() ? "" : "SkyIslands_" + "Own_Song_" + song.strip().replace(' ', '_') + "_1";
    }
}
