package com.skyislands.worldgen;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.environment.config.Environment;

import java.util.logging.Level;

/**
 * Which Environment (= weather, sky, fog) each block of the sky world gets.
 * Above ABYSS_Y: our sky environment (the game's own Skylands weather). Below: the "abyss" one with
 * a coloured fog, so falling players see the bottom of the world coming.
 * Assets: Server/Environments/SkyIslands/*.json and Server/Weathers/SkyIslands/*.json in our pack.
 */
public final class SkyEnvironment {
    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    /** Fog zone: from the world bottom up to here. Islands never reach below Y 8, mostly ~40+. */
    public static final int ABYSS_Y = 40;
    private static volatile int sky = Integer.MIN_VALUE;
    private static volatile int abyss = Integer.MIN_VALUE;
    private static volatile boolean warned;

    private SkyEnvironment() {
    }

    /** -1 if unknown (then we leave the chunk's environment alone). */
    public static int sky() {
        if (sky == Integer.MIN_VALUE) sky = resolve("Env_SkyIslands", "Env_Default_Void", "Default");
        return sky;
    }

    public static int abyss() {
        if (abyss == Integer.MIN_VALUE) abyss = resolve("Env_SkyIslands_Abyss");
        return abyss;
    }

    private static int resolve(String... names) {
        var map = Environment.getAssetMap();
        if (map == null) return Integer.MIN_VALUE; // assets not loaded yet: try again next time
        for (String n : names) {
            int i = map.getIndexOrDefault(n, Integer.MIN_VALUE);
            if (i != Integer.MIN_VALUE && i >= 0) return i;
        }
        if (!warned) {
            warned = true;
            LOG.at(Level.WARNING).log("[SkyIslands] No environment found for " + String.join("/", names));
        }
        return -1;
    }
}
