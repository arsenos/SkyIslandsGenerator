package com.skyislands.social;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.PlayerRef;

import javax.annotation.Nonnull;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Batch 11, item 7: English and French. Each player picks one right after the arrival (or with /lang);
 * until then English is used. Every batch-11 message and the Welcome page come in both languages;
 * older messages are still English only (they move over a few at a time).
 */
public final class Lang {

    public static final String EN = "en";
    public static final String FR = "fr";

    private static final Map<String, String[]> TEXT = new HashMap<>();

    private static void t(String key, String en, String fr) {
        TEXT.put(key, new String[]{en, fr});
    }

    static {
        // language
        t("lang.set", "Language set to English. Change it any time with /lang fr.",
                "Langue réglée au français. Tu peux la changer avec /lang en.");
        t("lang.usage", "Use /lang en or /lang fr.", "Utilise /lang en ou /lang fr.");
        // visits
        t("visit.notice", "%s is visiting your island %s.", "%s visite ton île %s.");
        t("visit.away", "While you were away: %s visit(s) and %s vote(s) on your islands.",
                "Pendant ton absence : %s visite(s) et %s vote(s) sur tes îles.");
        t("visit.flying", "Flying you to %s...", "En route vers %s...");
        t("visit.log.none", "Nobody has visited %s yet.", "Personne n'a encore visité %s.");
        t("visit.log.head", "Latest visitors of %s:", "Derniers visiteurs de %s :");
        t("visit.landing.set", "Visitors to %s now arrive where you stand.", "Les visiteurs de %s arrivent maintenant où tu es.");
        t("visit.landing.reset", "Visitors to %s arrive at the island spawn again.", "Les visiteurs de %s arrivent de nouveau au point d'apparition.");
        t("visit.landing.outside", "Stand inside your island's protected square to set the landing spot.",
                "Place-toi dans le carré protégé de ton île pour choisir le point d'arrivée.");
        // names
        t("name.set", "Your island is now called %s.", "Ton île s'appelle maintenant %s.");
        t("name.cleared", "Your island's name was removed.", "Le nom de ton île a été retiré.");
        t("name.bad", "That name isn't allowed. Use 2 to 24 letters, numbers or spaces, and no rude words.",
                "Ce nom n'est pas permis. Utilise de 2 à 24 lettres, chiffres ou espaces, sans gros mots.");
        t("name.long", "That name is too long: %s characters. It can have %s at most.", "Ce nom est trop long : %s caractères. Il peut en avoir %s au maximum.");
        // info card
        t("info.head", "Island: %s", "Île : %s");
        t("info.owner", "Owner: %s", "Propriétaire : %s");
        t("info.size", "Size: %s blocks wide", "Taille : %s blocs de large");
        t("info.created", "Created: %s", "Créée le : %s");
        t("info.votes", "Votes this week: %s", "Votes cette semaine : %s");
        t("info.visitors.open", "Visitors: welcome", "Visiteurs : bienvenue");
        t("info.visitors.closed", "Visitors: closed (trusted players only)", "Visiteurs : fermé (joueurs de confiance seulement)");
        t("info.preset", "Style: %s", "Style : %s");
        t("info.code.own", "Island code: %s (only you see this; others can copy your island with it)",
                "Code de l'île : %s (toi seul le vois ; les autres peuvent copier ton île avec)");
        t("info.code", "To copy this island, ask its owner for the island code.",
                "Pour copier cette île, demande le code de l'île à son propriétaire.");
        // chat
        t("chat.island.on", "Island chat ON: your messages go to everyone on this island. /ic again turns it off.",
                "Chat d'île ACTIVÉ : tes messages vont à tous ceux sur cette île. /ic encore pour le désactiver.");
        t("chat.island.off", "Island chat OFF: back to normal chat.", "Chat d'île DÉSACTIVÉ : retour au chat normal.");
        t("chat.island.nowhere", "You're not on an island right now, so the message went nowhere.",
                "Tu n'es pas sur une île en ce moment, le message n'a été envoyé à personne.");
        // afk
        t("afk.kick", "Kicked for being inactive: you were away for %s minutes. See you soon!",
                "Expulsé pour inactivité : tu étais absent depuis %s minutes. À bientôt !");
        t("afk.soon", "You've been away a while. Move or chat in the next minute to stay connected.",
                "Tu es absent depuis un moment. Bouge ou écris dans la prochaine minute pour rester connecté.");
        // rewards
        t("reward.daily", "Daily reward (day %s in a row): %s.", "Récompense du jour (jour %s de suite) : %s.");
        t("reward.full", "Your inventory is full, so today's reward is waiting: make room and rejoin.",
                "Ton inventaire est plein, ta récompense attend : fais de la place et reconnecte-toi.");
        // achievements
        t("ach.got", "Achievement unlocked: %s! New title: %s. Show it with /title.",
                "Succès débloqué : %s! Nouveau titre : %s. Affiche-le avec /title.");
        t("ach.broadcast", "%s unlocked the achievement %s!", "%s a débloqué le succès %s!");
        t("title.none", "You haven't earned a title yet. Achievements give titles: /achievements.",
                "Tu n'as pas encore de titre. Les succès donnent des titres : /achievements.");
        t("title.shown", "Titles shown: %s", "Titres affichés : %s");
        t("title.cleared", "No title shown now.", "Aucun titre affiché.");
        t("title.max", "You can show 2 titles at most. /title clear starts over.",
                "Tu peux afficher 2 titres au maximum. /title clear pour recommencer.");
        t("title.unknown", "You don't have that title. Your titles: %s", "Tu n'as pas ce titre. Tes titres : %s");
        // checklist
        t("check.head", "First steps (%s of %s done):", "Premiers pas (%s sur %s faits) :");
        t("check.done", "First steps done! Well done, have fun on The Floating Isles.",
                "Premiers pas terminés! Bravo, amuse-toi bien sur The Floating Isles.");
        t("check.tick", "First step done: %s. %s more: /checklist", "Étape faite : %s. Encore %s : /checklist");
        // stats
        t("stats.head", "Stats for %s:", "Statistiques de %s :");
        // survival reset
        t("reset.left", "The survival world resets in %s.", "Le monde de survie se réinitialise dans %s.");
        // restart
        t("restart.warn", "The server restarts in %s for its daily restart. It's back in about a minute.",
                "Le serveur redémarre dans %s (redémarrage quotidien). Il revient dans environ une minute.");
        // welcome
        t("welcome.new", "Welcome %s to The Floating Isles! Say hi!", "Bienvenue à %s sur The Floating Isles! Dites bonjour!");
        // what's new
        t("news.head", "What's new in version %s:", "Nouveautés de la version %s :");
    }

    private Lang() {
    }

    /** "en" or "fr" for this player (English until they pick). */
    @Nonnull
    public static String of(@Nonnull PlayerRef player) {
        SocialStore.PlayerData d = SocialStore.playerIfKnown(player.getUuid().toString());
        return d != null && FR.equals(d.lang) ? FR : EN;
    }

    public static boolean chosen(@Nonnull PlayerRef player) {
        SocialStore.PlayerData d = SocialStore.playerIfKnown(player.getUuid().toString());
        return d != null && (EN.equals(d.lang) || FR.equals(d.lang));
    }

    public static void set(@Nonnull PlayerRef player, @Nonnull String lang) {
        SocialStore.PlayerData d = SocialStore.player(player.getUuid().toString());
        d.lang = FR.equals(lang.toLowerCase(Locale.ROOT)) ? FR : EN;
        SocialStore.savePlayers();
    }

    /** The text for this key in the player's language, with %s filled in. */
    @Nonnull
    public static String t(@Nonnull PlayerRef player, @Nonnull String key, Object... args) {
        return text(of(player), key, args);
    }

    @Nonnull
    public static String text(@Nonnull String lang, @Nonnull String key, Object... args) {
        String[] s = TEXT.get(key);
        if (s == null) return key;
        String pattern = FR.equals(lang) ? s[1] : s[0];
        if (FR.equals(lang)) return com.skyislands.social.Fr.fill(pattern, args);   // Pull #31
        try {
            return args.length == 0 ? pattern : String.format(Locale.ROOT, pattern, args);
        } catch (RuntimeException e) {
            return pattern;
        }
    }

    /** Sends a "[Sky Islands] ..." line in the player's language. */
    public static void say(@Nonnull PlayerRef player, @Nonnull String key, Object... args) {
        player.sendMessage(com.skyislands.social.Fr.raw(player, SocialStore.PREFIX + t(player, key, args)).color(Tone.TEXT.hex));
    }

    /** Sends the line to every online player, each in their own language. */
    public static void broadcast(@Nonnull String color, @Nonnull String key, Object... args) {
        try {
            for (PlayerRef p : com.hypixel.hytale.server.core.universe.Universe.get().getPlayers()) {
                p.sendMessage(com.skyislands.social.Fr.raw(p, SocialStore.PREFIX + t(p, key, args)).color(color));
            }
        } catch (RuntimeException ignored) {
            // nobody online / universe not ready
        }
    }
}
