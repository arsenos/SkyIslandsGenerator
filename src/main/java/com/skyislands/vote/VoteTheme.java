package com.skyislands.vote;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.hypixel.hytale.logger.HytaleLogger;

import javax.annotation.Nonnull;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

/**
 * Pull #38: the theme of the weekly contest. The list is contest-themes.json in the plugin's data folder (English and French, a
 * short name and one line about it): Sam can change, add or remove themes there. Every week takes the next one of the list, so
 * none comes back before all of them had their turn. Plain Java.
 */
public record VoteTheme(@Nonnull String en, @Nonnull String fr, @Nonnull String aboutEn, @Nonnull String aboutFr) {

    /** The longest name that stays on one line of the lobby board. */
    static final int NAME_MAX = 24, ABOUT_MAX = 90;

    static final List<VoteTheme> DEFAULTS = List.of(
            new VoteTheme("Haunted harbor", "Port hanté", "Ships, fog and things that go bump in the night.", "Des navires, du brouillard et des bruits dans la nuit."),
            new VoteTheme("Tiny village", "Petit village", "Small houses, a well, and someone at every window.", "De petites maisons, un puits et quelqu'un à chaque fenêtre."),
            new VoteTheme("Crystal cave", "Grotte de cristal", "Light, gems and something that glows below.", "De la lumière, des gemmes et une lueur au fond."),
            new VoteTheme("Sky garden", "Jardin du ciel", "Flowers, paths and a quiet place to sit.", "Des fleurs, des sentiers et un coin calme pour s'asseoir."),
            new VoteTheme("Lost temple", "Temple perdu", "Old stone, vines and a secret nobody found.", "De vieilles pierres, des lianes et un secret bien caché."),
            new VoteTheme("Night market", "Marché de nuit", "Stalls, lanterns and good food after dark.", "Des kiosques, des lanternes et de bons plats le soir."),
            new VoteTheme("Dragon's nest", "Nid du dragon", "High rocks, burnt trees and a lot of gold.", "De hauts rochers, des arbres brûlés et beaucoup d'or."),
            new VoteTheme("Cozy tavern", "Taverne chaleureuse", "A warm fire, a full table and room for guests.", "Un bon feu, une table pleine et de la place pour tous."),
            new VoteTheme("Clockwork city", "Ville mécanique", "Gears, pipes and towers that never sleep.", "Des engrenages, des tuyaux et des tours qui ne dorment jamais."),
            new VoteTheme("Pirate cove", "Crique des pirates", "A hidden beach, a ship and a buried chest.", "Une plage cachée, un navire et un coffre enterré."),
            new VoteTheme("Winter feast", "Festin d'hiver", "Snow outside, light and long tables inside.", "La neige dehors, la lumière et de longues tables dedans."),
            new VoteTheme("Wizard's tower", "Tour du magicien", "Books, potions and a very tall staircase.", "Des livres, des potions et un très grand escalier."),
            new VoteTheme("Desert oasis", "Oasis du désert", "Sand all around, water and shade in the middle.", "Du sable tout autour, de l'eau et de l'ombre au milieu."),
            new VoteTheme("Royal castle", "Château royal", "Walls, banners and a throne worth guarding.", "Des murs, des bannières et un trône à protéger."),
            new VoteTheme("Treehouse town", "Village perché", "Homes in the branches, bridges in between.", "Des maisons dans les branches et des ponts entre elles."),
            new VoteTheme("Old farm", "Vieille ferme", "Fields, animals and a barn with a story.", "Des champs, des animaux et une grange avec une histoire."),
            new VoteTheme("Fairy ring", "Cercle des fées", "Mushrooms, small doors and soft light.", "Des champignons, de petites portes et une lumière douce."),
            new VoteTheme("Sky port", "Port du ciel", "Docks at the edge, balloons and flying ships.", "Des quais au bord du vide, des montgolfières et des navires."),
            new VoteTheme("Ghost town", "Ville fantôme", "Empty streets, broken signs. Who left, and why?", "Des rues vides, des panneaux cassés. Qui est parti ?"),
            new VoteTheme("Grand library", "Grande bibliothèque", "Books to the ceiling and one that is forbidden.", "Des livres jusqu'au plafond, dont un interdit."));

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /** The themes of the file; the built-in ones when there is no file (then it is written) or nothing in it can be used. */
    @Nonnull
    static List<VoteTheme> load(@Nonnull Path file) {
        try {
            if (!Files.exists(file)) {
                Files.createDirectories(file.getParent());
                Files.writeString(file, GSON.toJson(DEFAULTS), StandardCharsets.UTF_8);
                return DEFAULTS;
            }
            List<VoteTheme> out = new ArrayList<>();
            VoteTheme[] read = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), VoteTheme[].class);
            for (VoteTheme t : read == null ? new VoteTheme[0] : read) {
                VoteTheme c = t == null ? null : t.clean();
                if (c != null) out.add(c);
            }
            if (!out.isEmpty()) return List.copyOf(out);
        } catch (Exception e) {
            HytaleLogger.getLogger().at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read contest-themes.json; using the built-in themes.");
        }
        return DEFAULTS;
    }

    /** The theme of this week: the next of the list after the last one, or the first when that one isn't in it any more. */
    @Nonnull
    static VoteTheme next(@Nonnull List<VoteTheme> all, String last) {
        for (int i = 0; i < all.size(); i++) if (all.get(i).en().equals(last)) return all.get((i + 1) % all.size());
        return all.getFirst();
    }

    /** With every text there and none too long, or null when it has no name. A theme without French shows its English. */
    VoteTheme clean() {
        String e = cut(en, NAME_MAX), f = cut(fr, NAME_MAX);
        if (e.isEmpty()) return null;
        String ae = cut(aboutEn, ABOUT_MAX), af = cut(aboutFr, ABOUT_MAX);
        return new VoteTheme(e, f.isEmpty() ? e : f, ae, af.isEmpty() ? ae : af);
    }

    private static String cut(String s, int most) {
        String t = s == null ? "" : s.replaceAll("\\s+", " ").strip();
        return t.length() <= most ? t : t.substring(0, most).strip();
    }

    @Nonnull
    public String name(boolean french) {
        return french ? fr : en;
    }

    @Nonnull
    public String about(boolean french) {
        return french ? aboutFr : aboutEn;
    }
}
