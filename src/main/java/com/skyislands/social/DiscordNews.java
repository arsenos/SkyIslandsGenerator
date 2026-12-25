package com.skyislands.social;

import java.util.ArrayList;
import java.util.List;

/**
 * Pull #22: which channel gets which language of a new version's "what's new". Every Discord channel exists twice, one
 * per language. With only the first link (a social.json from before the split) that channel keeps getting both languages.
 *
 * <p>Plain Java on purpose (no server classes), so it can be tested outside the game.
 */
final class DiscordNews {

    /** One channel to post to. {@code en}, {@code fr}: the languages that go there. */
    record Target(String link, boolean en, boolean fr) {
    }

    private DiscordNews() {
    }

    /** What still has to be posted for {@code version}. {@code postedEn}, {@code postedFr}: the version posted last. */
    static List<Target> plan(String linkEn, String linkFr, String postedEn, String postedFr, String version) {
        List<Target> out = new ArrayList<>();
        if (version.isEmpty()) return out;
        boolean both = !usable(linkFr);
        if (usable(linkEn) && !version.equals(postedEn)) out.add(new Target(linkEn, true, both));
        if (!both && !version.equals(postedFr)) out.add(new Target(linkFr, false, true));
        return out;
    }

    static boolean usable(String link) {
        return link != null && link.startsWith("https://");
    }
}
