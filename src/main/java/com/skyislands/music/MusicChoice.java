package com.skyislands.music;

import javax.annotation.Nonnull;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Pull #49 (Sam): what one player wants to hear: The Isles Music (our songs, on from the start) and Hytale Music (off from the start), and each song on
 * its own. For their ears only. What the keys show is what counts: a side is on while one of its songs is on. Saved with the player. Plain Java.
 */
public final class MusicChoice {

    /** The two lists of the music menu. */
    public enum Side { ISLES, HYTALE }

    public boolean isles = true;
    public boolean hytale;
    /** Songs that are off although their side is on. A new song is on by itself when its side is. */
    public Set<String> off = new LinkedHashSet<>();

    /** Draft 16 (Sam, job 81): songs that don't take turns away from islands, although they are on. Play still plays them. Islands keep their owner's choice. */
    public Set<String> notElsewhere = new LinkedHashSet<>();

    private Set<String> notElsewhere() {
        if (notElsewhere == null) notElsewhere = new LinkedHashSet<>();   // saved by an older version
        return notElsewhere;
    }

    /** The Elsewhere switch of a song, as it stands. */
    public boolean elsewhere(@Nonnull String song) {
        return !notElsewhere().contains(song);
    }

    public void elsewhere(@Nonnull String song, boolean yes) {
        if (yes) notElsewhere().remove(song);
        else notElsewhere().add(song);
    }

    public void elsewhere(@Nonnull Collection<String> songs, boolean yes) {
        if (yes) notElsewhere().removeAll(songs);
        else notElsewhere().addAll(songs);
    }

    /** True when this song takes turns away from islands: it is on, and may play elsewhere. */
    public boolean turnElsewhere(@Nonnull Side side, @Nonnull String song) {
        return on(side, song) && elsewhere(song);
    }

    /** Every song of this side on, or every one off. */
    public void all(@Nonnull Side side, boolean on, @Nonnull Collection<String> songs) {
        if (on) off().removeAll(songs);
        set(side, on, songs);
    }

    /** What the key over a column does next: true is "all on". A mixed column goes all on first. */
    public boolean nextOn(@Nonnull Side side, @Nonnull Collection<String> songs) {
        return !songs.stream().allMatch(s -> on(side, s));
    }

    public boolean nextElsewhere(@Nonnull Collection<String> songs) {
        return !songs.stream().allMatch(this::elsewhere);
    }

    public boolean on(@Nonnull Side side) {
        return side == Side.ISLES ? isles : hytale;
    }

    public boolean on(@Nonnull Side side, @Nonnull String song) {
        return on(side) && !off().contains(song);
    }

    private Set<String> off() {
        if (off == null) off = new LinkedHashSet<>();   // an edited file
        return off;
    }

    /** The switch under a heading. The songs come back as the player had them; when that would be none, all of them. */
    public void set(@Nonnull Side side, boolean on, @Nonnull Collection<String> songs) {
        if (side == Side.ISLES) isles = on;
        else hytale = on;
        if (on && !songs.isEmpty() && off().containsAll(songs)) off().removeAll(songs);
    }

    /** One song on or off. A song switched on while its side is off brings the side back with that song alone, as the menu showed it. */
    public void set(@Nonnull Side side, @Nonnull String song, boolean on, @Nonnull Collection<String> songs) {
        if (on) {
            if (!on(side)) off().addAll(songs);
            off().remove(song);
            if (side == Side.ISLES) isles = true;
            else hytale = true;
        } else if (on(side)) {
            off().add(song);
            if (off().containsAll(songs)) set(side, false, songs);   // the last one: the side is off
        }
    }
}
