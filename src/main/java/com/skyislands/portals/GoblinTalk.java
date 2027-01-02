package com.skyislands.portals;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The goblins of the World portal have names and a few words (job 103). Plain Java. One goblin talks at a time, over its own head and never in the
 * chat, and it stays quiet for a while after that. Its words are in the language of the player it sees.
 */
final class GoblinTalk {

    /** Nobody talks more often than this, in seconds, and the words stay this long. */
    static final double QUIET = 30, STAYS = 4.5;
    /** This close a goblin says something, and this close it does its own thing, in blocks. A trumpet doesn't want you closer than TOO_CLOSE. */
    static final double HEARS = 8, ACTS = 5, TOO_CLOSE = 3;
    /** After "go away!" a trumpet lets you be for so long, in seconds. */
    static final double TOOT_AGAIN = 20;

    enum Who {
        TOOTLE("SkyIslands_Portal_Goblin_Trumpet", "Tootle", "Tatata", new String[]{"Lips ready!", "Wait for the tick...", "I only know one song."},
                new String[]{"Lèvres prêtes !", "Attends le tic...", "Je connais une seule chanson."}),
        PARP("SkyIslands_Portal_Goblin_Trumpet2", "Parp", "Pouet", new String[]{"I was louder.", "Did you see my feather?", "Left goes first. Always."},
                new String[]{"J'ai joué plus fort.", "Tu as vu ma plume ?", "La gauche commence. Toujours."}),
        BOBBER("SkyIslands_Portal_Goblin_Fish", "Bobber", "Bouchon", new String[]{"Shh. They can hear you.", "The sky is full of fish.", "Same fish as yesterday."},
                new String[]{"Chut. Ils t'entendent.", "Le ciel est plein de poissons.", "Le même poisson qu'hier."}),
        PLOP("SkyIslands_Portal_Goblin_Fish2", "Plop", "Ploc", new String[]{"Almost!", "It's resting. Like me.", "Maybe a smaller gear?"},
                new String[]{"Presque !", "Il se repose. Comme moi.", "Peut-être un plus petit engrenage ?"}),
        CLANK("SkyIslands_Portal_Goblin_Juggle", "Clank", "Cling", new String[]{"Four! Maybe five!", "Don't make me laugh.", "Whose gear is this?"},
                new String[]{"Quatre ! Peut-être cinq !", "Ne me fais pas rire.", "À qui est cet engrenage ?"}),
        JIG("SkyIslands_Portal_Goblin_Dance", "Jig", "Gigue", new String[]{"One, two, three!", "The clock leads. I follow.", "My hat knows the steps."},
                new String[]{"Un, deux, trois !", "L'horloge mène. Je suis.", "Mon chapeau connaît les pas."}),
        HIYA("SkyIslands_Portal_Goblin_Wave", "Hiya", "Coucou", new String[]{"Hello up there!", "You came back!", "Mind the glass!"},
                new String[]{"Bonjour là-haut !", "Tu es de retour !", "Attention à la vitre !"});

        final String model, english, french;
        final String[] lines, linesFrench;

        Who(String model, String english, String french, String[] lines, String[] linesFrench) {
            this.model = model;
            this.english = english;
            this.french = french;
            this.lines = lines;
            this.linesFrench = linesFrench;
        }

        @Nonnull
        String says(int line, boolean inFrench) {
            int i = Math.floorMod(line, lines.length);
            return inFrench ? french + " : " + linesFrench[i] : english + ": " + lines[i];
        }

        @Nonnull
        String goAway(boolean inFrench) {
            return inFrench ? french + " : Va-t'en !" : english + ": Go away!";
        }
    }

    private double last = -QUIET;
    private int line;

    private GoblinTalk() {
    }

    static GoblinTalk start() {
        return new GoblinTalk();
    }

    /** Who this model is, or null: the ones that laugh and eat have their mouth full. */
    @Nullable
    static Who who(@Nonnull String model) {
        for (Who w : Who.values()) if (model.equals(w.model)) return w;
        return null;
    }

    /** The next words of this goblin, or null while it has to be quiet. {@code now} in seconds. */
    @Nullable
    String speak(@Nonnull Who w, double away, boolean french, double now) {
        if (away > HEARS || now - last < QUIET) return null;
        last = now;
        return w.says(line++, french);
    }

    /** "Go away!" doesn't wait for the others, but they wait for it. */
    void shouted(double now) {
        last = now;
    }

    /** A cartwheel: {how far to its left, the turn in radians} after so many seconds. There, a short rest, and back. */
    @Nonnull
    static double[] cartwheel(double t) {
        if (t <= 0 || t >= 2) return new double[]{0, 0};
        if (t < 0.8) return new double[]{0.9 * t / 0.8, 2 * Math.PI * t / 0.8};
        if (t < 1.2) return new double[]{0.9, 0};
        return new double[]{0.9 * (2 - t) / 0.8, -2 * Math.PI * (t - 1.2) / 0.8};
    }
}
