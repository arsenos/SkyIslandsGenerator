package com.skyislands.mounts;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The 3 mobs of the specs sheet and their numbers, changeable like the mounts. Plain Java. The two wild ones are ideas: off until Samuel's yes. */
public final class MobSettings {

    public enum Mob {
        PILOT_ZOMBIE("pilot_zombie", "Pilot Zombie", "Zombie pilote", 100, 0, 0, true),
        CLOCKSHEET_GHOST("clocksheet_ghost_mob", "Wild Clocksheet Ghost", "Fantôme drap-horloge sauvage", 40, 4, 0, false),
        GEAR_ZOMBIE("gear_zombie_wild", "Wild Gear Zombie", "Zombie engrenage sauvage", 60, 3, 2, false);

        public final String id, english, french;
        final double[] normal;
        /** Part of the launch set. */
        public final boolean launch;

        Mob(String id, String english, String french, double health, double speed, double damage, boolean launch) {
            this.id = id;
            this.english = english;
            this.french = french;
            this.normal = new double[]{health, speed, damage};
            this.launch = launch;
        }

        public static Mob of(String text) {
            for (Mob m : values()) if (m.id.equalsIgnoreCase(text == null ? "" : text.trim())) return m;
            return null;
        }
    }

    public enum Key {
        HEALTH("health", "Health", "Vie", 1, 1000, 5),
        SPEED("speed", "Walking speed", "Vitesse de marche", 0, 20, 0.5),
        DAMAGE("damage", "Damage", "Dégâts", 0, 100, 1);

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
            for (Key k : values()) if (k.id.equalsIgnoreCase(text == null ? "" : text.trim())) return k;
            return null;
        }
    }

    private final Map<String, Double> changed = new LinkedHashMap<>();

    public synchronized double get(Mob m, Key k) {
        return changed.getOrDefault(m.id + "." + k.id, m.normal[k.ordinal()]);
    }

    public String why(Mob m, Key k, double v) {
        if (!Double.isFinite(v)) return "That is not a number.";
        if (m == Mob.PILOT_ZOMBIE && k != Key.HEALTH && v != 0) return "The pilot sits at the wheel: no walking and no damage.";
        return v < k.min || v > k.max ? "Too low or too high." : null;
    }

    /** The old number. Throws when {@link #why} says no. */
    public synchronized double set(Mob m, Key k, double v) {
        String no = why(m, k, v);
        if (no != null) throw new IllegalArgumentException(no);
        double before = get(m, k);
        if (v == m.normal[k.ordinal()]) changed.remove(m.id + "." + k.id);
        else changed.put(m.id + "." + k.id, v);
        return before;
    }

    public synchronized void reset(Mob m) {
        changed.keySet().removeIf(s -> s.startsWith(m.id + "."));
    }

    public synchronized Map<String, Double> toMap() {
        return new LinkedHashMap<>(changed);
    }

    public synchronized List<String> load(Map<String, Double> in) {
        changed.clear();
        return in.entrySet().stream().filter(e -> {
            int dot = e.getKey().lastIndexOf('.');
            Mob m = dot < 0 ? null : Mob.of(e.getKey().substring(0, dot));
            Key k = dot < 0 ? null : Key.of(e.getKey().substring(dot + 1));
            if (m == null || k == null || e.getValue() == null || why(m, k, e.getValue()) != null) return true;
            set(m, k, e.getValue());
            return false;
        }).map(Map.Entry::getKey).toList();
    }
}
