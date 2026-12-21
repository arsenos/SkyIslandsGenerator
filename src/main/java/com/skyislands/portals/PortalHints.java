package com.skyislands.portals;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Random;

/**
 * Shrine lines about the weekly survival portal, whose gate stands on the Starter Lobby. The wording is
 * chosen deterministically from the week and the shrine index, so a shrine says the same thing all week
 * and something different the next week. {@link #direction} is also used by BossLoot.
 */
public final class PortalHints {

    private PortalHints() {
    }

    private static final String[] DIRECTIONS = {
            "north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west"};

    private static final String[] OPEN_TEMPLATES = {
            "The gate on the %s side of this island opens onto wild lands that are remade every week.",
            "Walk to the %s side of this island. Its gate leads to lands no builder has touched, and they are new this week.",
            "The wardens say the lands beyond the %s gate change each week. Something old waits there, and its hoard goes to the first who fells it.",
            "Beyond the gate to the %s, the ground is real ground, deep with stone and ore. Bring back what you can before the week turns."};

    private static final String[] FOUND_TEMPLATES = {
            "%s was the first through the gate this week. The lands beyond still wait for the rest of you.",
            "Word has come that %s crossed first this week. The gate on this island stays open until the week turns.",
            "%s has already walked the lands beyond the gate this week. Whatever sleeps there may still be awake."};

    /** A shrine line, or null when the survival portal is not set up. lobbyWorld is unused (kept for callers). */
    @Nullable
    public static String hintFor(int shrineIndex, @Nullable String lobbyWorld, double lobbyX, double lobbyZ) {
        List<PortalService.ActivePortal> all;
        try {
            all = PortalService.active();
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
        if (all == null || all.isEmpty()) return null;
        PortalService.ActivePortal p = all.get(0);

        long week;
        try {
            week = PortalService.weekIndex();
        } catch (RuntimeException | LinkageError e) {
            week = 0;
        }
        int idx = Math.floorMod(shrineIndex, 1_000_000);
        Random rnd = new Random(week * 1_000_003L + idx * 7_919L + 17L);

        if (p.found() && p.finder() != null && !p.finder().isBlank() && rnd.nextBoolean()) {
            return String.format(FOUND_TEMPLATES[rnd.nextInt(FOUND_TEMPLATES.length)], p.finder());
        }
        double dx = p.x() - lobbyX, dz = p.z() - lobbyZ;
        String dir = Math.hypot(dx, dz) < 3 ? "east" : direction(dx, dz);   // not built yet: it goes on the east side
        return String.format(OPEN_TEMPLATES[rnd.nextInt(OPEN_TEMPLATES.length)], dir);
    }

    /** One of 8 compass names for an x/z offset (north = -Z, east = +X). */
    static String direction(double dx, double dz) {
        double bearing = Math.toDegrees(Math.atan2(dx, -dz));
        if (bearing < 0) bearing += 360;
        return DIRECTIONS[(int) Math.round(bearing / 45.0) % 8];
    }

    private static String distancePhrase(double dist, Random rnd) {
        String[] near = {"beyond the last claimed island", "past the edge of the settled sky"};
        String[] far = {"far beyond the settled sky", "out where the sky grows empty"};
        String[] pick = dist < 2200 ? near : far;
        return pick[rnd.nextInt(pick.length)];
    }

    static String biomePhrase(@Nullable String biome, Random rnd) {
        String b = biome == null ? "" : biome.toUpperCase(java.util.Locale.ROOT);
        String[] v = switch (b) {
            case "EMERALD_FOREST" -> new String[]{"an island of deep green woods", "ground shaded by old leaves"};
            case "TAIGA_HIGHLANDS" -> new String[]{"a highland of dark pines", "cold stone under tall needles"};
            case "DESERT_OASIS" -> new String[]{"sand gathered around still water", "a dry island that keeps one spring"};
            case "VOLCANIC_DEVASTATED" -> new String[]{"scorched stone where old fire sleeps", "ash and black rock"};
            case "FROZEN_TUNDRA" -> new String[]{"ice that has never thawed", "a white island where the wind bites"};
            case "TROPICAL_JUNGLE" -> new String[]{"a tangle of wet green", "ground lost under vines and heavy leaves"};
            case "SAVANNA_MESA" -> new String[]{"red stone and dry grass", "terraced earth the colour of rust"};
            case "CRYSTAL_MYSTIC" -> new String[]{"stone that glows with its own light", "an island of humming crystal"};
            default -> new String[]{"an island no one has claimed", "a small island that answers to no name"};
        };
        return v[rnd.nextInt(v.length)];
    }
}
