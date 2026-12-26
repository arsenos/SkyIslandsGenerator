package com.skyislands.social;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.PlayerRef;

import javax.annotation.Nonnull;
import java.util.List;

/**
 * Batch 11, item 21: a short "first steps" list for new players. Steps tick themselves off as the
 * player does them; /checklist shows it. Players who joined before batch 11 with an island get it
 * marked done so they aren't nagged.
 */
public final class Checklist {

    public static final String CREATE = "create";
    public static final String MAP = "map";
    public static final String VISIT = "visit";
    public static final String VOTE = "vote";
    public static final String PORTAL = "portal";

    private record Step(String id, String en, String fr) {
    }

    private static final List<Step> STEPS = List.of(
            new Step(CREATE, "Summon your island (right click with your Island licence in hand)", "Fais apparaître ton île (clic droit avec ta licence d'île en main)"),
            new Step(MAP, "Open the island map (/island map)", "Ouvre la carte des îles (/island map)"),
            new Step(VISIT, "Visit another player's island (/island visit <player>)", "Visite l'île d'un autre joueur (/island visit <joueur>)"),
            new Step(VOTE, "Vote for an island you like (/island vote)", "Vote pour une île que tu aimes (/island vote)"),
            new Step(PORTAL, "Go through the survival portal on the Starter Lobby", "Passe le portail de survie sur l'île de départ"));

    private Checklist() {
    }

    /** Ticks a step for an online player and says what's left. */
    public static void tick(@Nonnull PlayerRef player, @Nonnull String step) {
        SocialStore.PlayerData d = SocialStore.player(player.getUuid().toString());
        if (d.checklistDone || !d.checklist.add(step)) return;
        SocialStore.savePlayers();
        String lang = Lang.of(player);
        int left = (int) STEPS.stream().filter(s -> !d.checklist.contains(s.id())).count();
        if (left == 0) {
            d.checklistDone = true;
            SocialStore.savePlayers();
            Notice.CHECK.show(player, Lang.text(lang, "check.done"));
            return;
        }
        String name = STEPS.stream().filter(s -> s.id().equals(step)).map(s -> Lang.FR.equals(lang) ? s.fr() : s.en())
                .findFirst().orElse(step);
        Notice.CHECK.show(player, Lang.text(lang, "check.tick", name, left));
    }

    /** Ticks a step for a player by uuid if they are online. */
    public static void tick(@Nonnull String uuid, @Nonnull String step) {
        PlayerRef p = com.skyislands.IslandService.onlinePlayer(uuid);
        if (p != null) tick(p, step);
    }

    /** Pull #25: the list as a page. */
    @Nonnull
    static com.skyislands.ui.Sheet sheet(@Nonnull PlayerRef player) {
        SocialStore.PlayerData d = SocialStore.player(player.getUuid().toString());
        String lang = Lang.of(player);
        com.skyislands.ui.Sheet sheet = new com.skyislands.ui.Sheet("First steps").sign(com.skyislands.ui.Sheet.Sign.CHECK);
        int done = 0;
        for (Step s : STEPS) {
            boolean ok = d.checklistDone || d.checklist.contains(s.id());
            if (ok) done++;
            sheet.line(ok ? com.skyislands.ui.Sheet.Gem.TEAL : com.skyislands.ui.Sheet.Gem.OFF, (Lang.FR.equals(lang) ? s.fr() : s.en()).replaceAll(" \\(/.*\\)$", ""), ok ? "Done" : "");   // Pull #31: no typed commands on a page
        }
        return sheet.hint(done == STEPS.size() ? Lang.text(lang, "check.done") : "Five things to try first. Each one is ticked by itself.")
                .progress(done, STEPS.size());
    }

    /** Sends the list in the chat, at login for players who haven't finished it. */
    public static void show(@Nonnull PlayerRef player) {
        SocialStore.PlayerData d = SocialStore.player(player.getUuid().toString());
        String lang = Lang.of(player);
        if (d.checklistDone) {
            player.sendMessage(com.skyislands.social.Fr.raw(player, SocialStore.PREFIX + Lang.text(lang, "check.done")));
            return;
        }
        int done = (int) STEPS.stream().filter(s -> d.checklist.contains(s.id())).count();
        player.sendMessage(com.skyislands.social.Fr.raw(player, SocialStore.PREFIX + Lang.text(lang, "check.head", done, STEPS.size())).color(Tone.GOOD.hex));
        for (Step s : STEPS) {
            boolean ok = d.checklist.contains(s.id());
            player.sendMessage(com.skyislands.social.Fr.raw(player, "  " + (ok ? "[x] " : "[ ] ") + (Lang.FR.equals(lang) ? s.fr() : s.en()))
                    .color(ok ? Tone.HELP.hex : Tone.TEXT.hex));
        }
    }

    public static boolean finished(@Nonnull PlayerRef player) {
        SocialStore.PlayerData d = SocialStore.playerIfKnown(player.getUuid().toString());
        return d != null && d.checklistDone;
    }

    /** Players who already had an island before batch 11: mark the list done once. */
    public static void markDoneQuietly(@Nonnull String uuid) {
        SocialStore.PlayerData d = SocialStore.player(uuid);
        if (d.checklistDone) return;
        d.checklistDone = true;
        SocialStore.savePlayers();
    }
}
