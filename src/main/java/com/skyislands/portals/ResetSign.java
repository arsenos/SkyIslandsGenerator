package com.skyislands.portals;

import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.util.FloatingText;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Pull #21: the sign beside the survival gate on the Starter Lobby. It shows when the survival world resets next, in
 * English and French, in Québec time with the time zone written out. The text is worked out from the real reset time on
 * every look, so it changes by itself after a reset and when the clocks change.
 */
public final class ResetSign {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final ZoneId ZONE = ZoneId.of("America/Toronto");
    /** The sign's middle stands this far east of the gate's middle (the gate is 5 wide). */
    private static final int BESIDE = 7;
    private static final int HALF = 2, HEIGHT = 4;
    private static final double SPACING = 0.32, SEEN = 80;

    private static final String[] POST = {"Wood_Oak_Trunk", "Wood_Hardwood_Planks"};
    private static final String[] PLANKS = {"Wood_Hardwood_Planks", "Wood_Lightwood_Planks"};
    private static final String[] LANTERN = {"Deco_Lantern", "Furniture_Human_Ruins_Lantern", "Furniture_Lumberjack_Lantern"};

    private static final String[] DAYS_EN = {"Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"};
    private static final String[] DAYS_FR = {"lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche"};
    private static final String[] MONTHS_EN = {"January", "February", "March", "April", "May", "June", "July", "August", "September",
            "October", "November", "December"};
    private static final String[] MONTHS_FR = {"janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août", "septembre",
            "octobre", "novembre", "décembre"};

    /** One per world: the text on both sides, and the floor the sign stands on. */
    private static final class Shown {
        final FloatingText south = new FloatingText(), north = new FloatingText();
        int floor;
    }

    private static final Map<String, Shown> SHOWN = new ConcurrentHashMap<>();

    private ResetSign() {
    }

    /** "Sunday, December 27, 7:00 PM", or in French "dimanche 27 décembre, 19 h 00". */
    @Nonnull
    public static String when(long millis, boolean french) {
        ZonedDateTime t = Instant.ofEpochMilli(millis).atZone(ZONE);
        int d = t.getDayOfWeek().getValue() - 1, m = t.getMonthValue() - 1, h = t.getHour();
        String min = String.format("%02d", t.getMinute());
        if (french) return DAYS_FR[d] + " " + (t.getDayOfMonth() == 1 ? "1er" : t.getDayOfMonth()) + " " + MONTHS_FR[m] + ", " + h + " h " + min;
        return DAYS_EN[d] + ", " + MONTHS_EN[m] + " " + t.getDayOfMonth() + ", " + (h % 12 == 0 ? 12 : h % 12) + ":" + min + (h < 12 ? " AM" : " PM");
    }

    /** "Québec time (EST)", "heure du Québec (HNE)"; EDT and HAE in summer. */
    @Nonnull
    public static String zone(long millis, boolean french) {
        boolean summer = ZONE.getRules().isDaylightSavings(Instant.ofEpochMilli(millis));
        return french ? "heure du Québec (" + (summer ? "HAE" : "HNE") + ")" : "Québec time (" + (summer ? "EDT" : "EST") + ")";
    }

    @Nonnull
    static List<String> lines(long reset) {
        if (reset <= 0) return List.of("~ Survival world ~", "The next reset isn't known yet.", "", "~ Monde de survie ~",
                "La prochaine remise à zéro", "n'est pas encore connue.");
        return List.of("~ Survival world: next reset ~", when(reset, false), zone(reset, false), "",
                "~ Monde de survie : prochaine remise à zéro ~", when(reset, true), zone(reset, true));
    }

    /** World thread. Puts the sign up beside the gate at (gx, gy, gz) if it isn't there, and keeps its text right. */
    static void update(@Nonnull World w, int gx, int gy, int gz, long reset) {
        int x = gx + BESIDE;
        if (!anyoneNear(w, x, gz)) return;
        ChunkStore cs = w.getChunkStore();
        Shown s = SHOWN.computeIfAbsent(w.getName(), k -> new Shown());
        if (s.floor == 0 || PortalFrames.blockAt(cs, x, s.floor + 2, gz) == 0) {
            int floor = build(cs, x, gy, gz);
            if (floor == PortalFrames.UNLOADED) return;
            s.floor = floor;
        }
        Store<EntityStore> store = w.getEntityStore().getStore();
        List<String> lines = lines(reset);
        double top = s.floor + HEIGHT + 0.6;
        s.south.update(store, x + 0.5, top, gz + 1.25, 0, 1, SPACING, lines);
        s.north.update(store, x + 0.5, top, gz - 0.25, 0, -1, SPACING, lines);
    }

    /** Server stop: the text entities go with their world (they are never saved). */
    static void stop() {
        SHOWN.clear();
    }

    private static boolean anyoneNear(World w, int x, int z) {
        for (PlayerRef p : new ArrayList<>(w.getPlayerRefs())) {
            try {
                Vector3d v = p.getTransform().getPosition();
                if (Math.hypot(v.x - x, v.z - z) < SEEN) return true;
            } catch (RuntimeException ignored) {
                // no position yet
            }
        }
        return false;
    }

    /** Two posts with a lantern on each and planks between them. Returns the floor y, or UNLOADED. */
    private static int build(ChunkStore cs, int x, int gy, int z) {
        if (!PortalFrames.ensureLoaded(cs, x - HALF - 1, gy - 12, z - 2, x + HALF + 1, gy + 14, z + 2)) return PortalFrames.UNLOADED;
        int floor = PortalFrames.NONE;
        for (int dx = -HALF; dx <= HALF; dx++) {
            int g = PortalFrames.groundY(cs, x + dx, z, gy + 6, gy - 8);
            if (g != PortalFrames.NONE && g != PortalFrames.UNLOADED) floor = Math.max(floor, g);
        }
        if (floor == PortalFrames.NONE) floor = gy;
        int post = PortalFrames.blockIdByName(POST), planks = PortalFrames.blockIdByName(PLANKS), lantern = PortalFrames.blockIdByName(LANTERN);
        if (post <= 0 || planks <= 0) return floor;   // text only
        for (int dx = -HALF; dx <= HALF; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int y = floor + 1; y <= floor + HEIGHT + 2; y++) {
                    if (PortalFrames.blockAt(cs, x + dx, y, z + dz) > 0) PortalFrames.setAt(cs, x + dx, y, z + dz, 0);
                }
            }
            for (int dy = 0; dy <= 4 && PortalFrames.blockAt(cs, x + dx, floor - dy, z) == 0; dy++) {
                PortalFrames.setAt(cs, x + dx, floor - dy, z, planks);
            }
            boolean end = Math.abs(dx) == HALF;
            for (int y = floor + 1; y <= floor + HEIGHT; y++) PortalFrames.setAt(cs, x + dx, y, z, end ? post : planks);
            if (end && lantern > 0) PortalFrames.setAt(cs, x + dx, floor + HEIGHT + 1, z, lantern);
        }
        LOG.at(Level.INFO).log("[SkyIslands] Reset sign built beside the survival gate at " + x + ", " + floor + ", " + z);
        return floor;
    }
}
