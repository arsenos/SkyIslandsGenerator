package com.skyislands.portals;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Cryptic shrine hints about this week's portals: a rough compass direction from the lobby island
 * (one of 8) and a phrase for the portal island's biome. Never coordinates. The wording is chosen
 * deterministically from the week and the shrine index, so a shrine says the same thing all week
 * and something different the next week.
 */
public final class PortalHints {

    private PortalHints() {
    }

    private static final String[] DIRECTIONS = {
            "north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west"};

    private static final String[] TEMPLATES = {
            "The wind that passes this shrine carries word of a gate to the %s, %s. It rests on %s.",
            "Look to the %s, %s. A gate stands there this week, on %s.",
            "The wardens marked a passage to the %s, %s. They wrote that it lies on %s.",
            "Something has opened to the %s, %s. Whoever finds it will stand on %s.",
            "The stones here lean toward the %s. A gate waits there, %s, on %s.",
            "Read the old marks: a door to the lost lands lies to the %s, %s, upon %s."};

    private static final String[] FOUND_TEMPLATES = {
            "The %s has been opened this week. Its path now begins on this island.",
            "The %s no longer hides. One who walked the sky found it, and a way to it now stands on this island.",
            "Word has come that the %s was found. The lobby keeps a passage to it until the week turns."};

    /**
     * A cryptic hint for one shrine, or null when no portal is active. lobbyWorld may be null; when
     * given, portals hosted in that world are preferred.
     */
    @Nullable
    public static String hintFor(int shrineIndex, @Nullable String lobbyWorld, double lobbyX, double lobbyZ) {
        List<PortalService.ActivePortal> all;
        try {
            all = PortalService.active();
        } catch (RuntimeException | LinkageError e) {
            return null;
        }
        if (all == null || all.isEmpty()) return null;
        List<PortalService.ActivePortal> list = new ArrayList<>();
        if (lobbyWorld != null) {
            for (PortalService.ActivePortal p : all) if (lobbyWorld.equals(p.hostWorld())) list.add(p);
        }
        if (list.isEmpty()) list = new ArrayList<>(all);
        list.sort((a, b) -> String.valueOf(a.key()).compareTo(String.valueOf(b.key())));

        long week;
        try {
            week = PortalService.weekIndex();
        } catch (RuntimeException | LinkageError e) {
            week = 0;
        }
        int idx = Math.floorMod(shrineIndex, 1_000_000);
        // shrines alternate between the portals; which shrine speaks of which gate shifts each week
        PortalService.ActivePortal p = list.get((int) Math.floorMod(idx + week, (long) list.size()));
        Random rnd = new Random(week * 1_000_003L + idx * 7_919L + 17L);

        if (p.found()) {
            String gate = p.gateName() == null || p.gateName().isBlank() ? "gate" : p.gateName();
            return String.format(FOUND_TEMPLATES[rnd.nextInt(FOUND_TEMPLATES.length)], gate);
        }
        double dx = p.x() - lobbyX, dz = p.z() - lobbyZ;
        String dir = direction(dx, dz);
        String far = distancePhrase(Math.hypot(dx, dz), rnd);
        String biome = biomePhrase(p.biome(), rnd);
        return String.format(TEMPLATES[rnd.nextInt(TEMPLATES.length)], dir, far, biome);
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
