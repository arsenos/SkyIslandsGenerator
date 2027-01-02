package com.skyislands.mounts;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Every number of every mount that an admin can change while the server runs. Plain Java: no game, no file.
 * A number outside its range is refused, never bent: the admin reads why. {@code Mounts} saves what differs from the defaults.
 */
public final class MountSettings {

    /** One number: its id in the command, its name in both languages, its range and its step in the menu. */
    public enum Key {
        CRUISE("cruise", "Cruise speed", "Vitesse de croisière", 2, 40, 1),
        BOOST("boost", "Boost speed", "Vitesse du turbo", 2, 60, 1),
        UP("up", "Climbing speed", "Vitesse de montée", 1, 30, 0.5),
        DOWN("down", "Sinking speed", "Vitesse de descente", 1, 40, 0.5),
        ACCELERATION("acceleration", "Speeding up", "Accélération", 1, 60, 1),
        DECELERATION("deceleration", "Slowing down", "Freinage", 1, 60, 1),
        GLIDE("glide", "Gliding when tired", "Vol plané sans énergie", 1, 10, 1),
        STAMINA("stamina", "Energy, in seconds", "Énergie, en secondes", 10, 1800, 10),
        REST("rest", "Energy back per second", "Énergie regagnée par seconde", 0.5, 60, 0.5),
        ALTITUDE("altitude", "Highest place it flies", "Hauteur maximale", 50, 318, 10),
        TURN("turn", "Turning, degrees per second", "Virage, degrés par seconde", 10, 360, 5),
        WEIGHT("weight", "Steering weight", "Lourdeur du volant", 1, 10, 1),
        DRIFT_TURN("drift_turn", "Extra turning in a drift", "Virage en dérapage", 1, 3, 0.1),
        DRIFT_SLIDE("drift_slide", "How much a drift slides", "Glisse du dérapage", 0, 1, 0.05),
        DRIFT_COST("drift_cost", "Energy a drift takes per second", "Énergie d'un dérapage par seconde", 0, 10, 0.5),
        BANK("bank", "Leaning in a turn, degrees", "Inclinaison en virage, degrés", 0, 60, 1),
        PITCH("pitch", "Nose up and down, degrees", "Nez en haut et en bas, degrés", 0, 45, 1),
        BOB("bob", "Floating up and down, blocks", "Balancement sur place, blocs", 0, 1, 0.05),
        BOB_SPEED("bob_speed", "Floating, times per second", "Balancements par seconde", 0, 3, 0.05),
        SCALE("scale", "Size", "Taille", 0.5, 12, 0.25);

        public final String id, english, french;
        public final double min, max, step;

        Key(String id, String english, String french, double min, double max, double step) {
            this.id = id;
            this.english = english;
            this.french = french;
            this.min = min;
            this.max = max;
            this.step = step;
        }

        public static Key of(String text) {
            if (text == null) return null;
            String t = text.trim().toLowerCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
            for (Key k : values()) if (k.id.equals(t)) return k;
            return null;
        }
    }

    /** What changed: for the answer and for the log. */
    public record Change(MountKind mount, Key key, double before, double after) {
    }

    private final Map<MountKind, Map<Key, Double>> changed = new EnumMap<>(MountKind.class);

    /**
     * The start values. Cruise, boost, glide, stamina, turning and weight come from the specs sheet. The sheet rates altitude from 1 to 10:
     * that sets how fast the mount climbs, no longer how high: all of them reach the top of the world less 2 blocks. The rest is Duet's proposal, to be felt in the game.
     */
    public static double normal(MountKind m, Key k) {
        return switch (k) {
            case CRUISE -> m.cruise;
            case BOOST -> m.boost;
            case UP -> round(m.altitude * 0.6);
            case DOWN -> round(m.altitude * 0.8);
            case ACCELERATION -> round(m.cruise * (1.5 - m.weight * 0.1));      // light ones are at full speed in under a second
            case DECELERATION -> round(m.cruise * (1.8 - m.weight * 0.12));
            case GLIDE -> m.glide;
            case STAMINA -> m.stamina;
            case REST -> round(m.stamina / 30);                                 // 30 seconds of rest fills it
            case ALTITUDE -> 318;                                                 // every mount flies as high as it wants (Sam, Jan 2, 2027)
            case TURN -> m.turnDegrees;
            case WEIGHT -> m.weight;
            case DRIFT_TURN -> 1.6;
            case DRIFT_SLIDE -> round(0.4 + m.weight * 0.05);                    // heavy ones slide further
            case DRIFT_COST -> 1;
            case BANK -> round(40 - m.weight * 3);
            case PITCH -> round(24 - m.weight * 1.2);
            case BOB -> 0.25;
            case BOB_SPEED -> round(0.7 - m.weight * 0.05);
            case SCALE -> 4;                                                    // what the finished models were drawn for
        };
    }

    private static double round(double v) {
        return Math.round(v * 100) / 100.0;
    }

    public synchronized double get(MountKind m, Key k) {
        Map<Key, Double> own = changed.get(m);
        Double v = own == null ? null : own.get(k);
        return v == null ? normal(m, k) : v;
    }

    /** Null when it is fine, else why not, in English (the French text is in fr-additions.txt). */
    public synchronized String why(MountKind m, Key k, double v) {
        if (!Double.isFinite(v)) return "That is not a number.";
        if (v < k.min || v > k.max) return "Too low or too high.";
        if (k == Key.BOOST && v < get(m, Key.CRUISE)) return "Boost can't be slower than cruise.";
        if (k == Key.CRUISE && v > get(m, Key.BOOST)) return "Cruise can't be faster than boost.";
        return null;
    }

    /** Sets it. Null when nothing changed. Throws when {@link #why} says no. */
    public synchronized Change set(MountKind m, Key k, double v) {
        String no = why(m, k, v);
        if (no != null) throw new IllegalArgumentException(no);
        double before = get(m, k);
        if (Math.abs(before - v) < 1e-9) return null;
        Map<Key, Double> own = changed.computeIfAbsent(m, x -> new EnumMap<>(Key.class));
        if (Math.abs(normal(m, k) - v) < 1e-9) own.remove(k);
        else own.put(k, v);
        if (own.isEmpty()) changed.remove(m);
        return new Change(m, k, before, v);
    }

    /** Everything of one mount back to the start values. */
    public synchronized List<Change> reset(MountKind m) {
        List<Change> out = new ArrayList<>();
        Map<Key, Double> own = changed.remove(m);
        if (own != null) own.forEach((k, v) -> out.add(new Change(m, k, v, normal(m, k))));
        return out;
    }

    /** What differs from the defaults: mount id, then setting id, then the number. This is what the file holds. */
    public synchronized Map<String, Map<String, Double>> toMap() {
        Map<String, Map<String, Double>> out = new LinkedHashMap<>();
        changed.forEach((m, own) -> {
            Map<String, Double> o = new LinkedHashMap<>();
            own.forEach((k, v) -> o.put(k.id, v));
            out.put(m.id, o);
        });
        return out;
    }

    /** Reads {@link #toMap} back. Unknown names and bad numbers are left out and named in the answer, the rest still counts. */
    public synchronized List<String> load(Map<String, Map<String, Double>> in) {
        List<String> bad = new ArrayList<>();
        changed.clear();
        in.forEach((mount, own) -> {
            MountKind m = MountKind.of(mount);
            if (m == null) {
                bad.add(mount);
                return;
            }
            // boost before cruise: a file may raise both
            List<Map.Entry<String, Double>> list = new ArrayList<>(own.entrySet());
            list.sort((a, b) -> Boolean.compare(Key.of(b.getKey()) == Key.BOOST, Key.of(a.getKey()) == Key.BOOST));
            Map<String, Double> again = new LinkedHashMap<>();
            for (var e : list) if (!put(m, e.getKey(), e.getValue())) again.put(e.getKey(), e.getValue());
            again.forEach((k, v) -> {
                if (!put(m, k, v)) bad.add(mount + "." + k);
            });
        });
        return bad;
    }

    private boolean put(MountKind m, String key, Double v) {
        Key k = Key.of(key);
        if (k == null || v == null || why(m, k, v) != null) return false;
        set(m, k, v);
        return true;
    }
}
