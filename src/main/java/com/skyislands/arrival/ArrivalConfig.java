package com.skyislands.arrival;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.hypixel.hytale.logger.HytaleLogger;

import javax.annotation.Nonnull;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.logging.Level;

/**
 * arrival.json in the plugin data folder: the first-join flying-boat arrival. Missing keys keep their
 * defaults and are written back, so the file always lists every setting.
 */
public final class ArrivalConfig {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();

    /** false = new players go straight to the plaza and the Welcome page (no boat ride). */
    public boolean enabled = true;
    /** Pull #28: a Skip key on the screen during the ride (false = only /skip and the dismount key). */
    public boolean skipButton = true;
    /** Pull #49: the ride is one long film shot with black bars (film/BoatShot). false = the camera stays behind the player, as before. */
    public boolean film = true;
    /** Length of the boat ride, in seconds (clamped 6-60). */
    public double durationSeconds = 24;
    /** How high above the Starter Lobby plaza the boat stops before the player jumps, in blocks (5-60). */
    public double height = 20;

    /** Pull #50: the boat with wings and lanterns, and the one from before it (/iadmin arrival oldboat). */
    static final String NEW_BOAT = "Sky_Ship", OLD_BOAT = "Sky_Boat";
    /** NPC role of the boat. If it's missing on the server the old boat comes; without that one too, plaza + Welcome page. */
    public String boatRole = NEW_BOAT;
    /** Absolute entity scale of the boat (Pull #14: back to 6; at 24 the model came apart in the sky). */
    public double boatScale = 6;
    /** Batch of the last default change applied to this file (13 = the 4x boat, 14 = back to normal size). */
    public int version;
    /** How far out the ride starts, in blocks from the plaza (40-400). */
    public double startDistance = 380;
    /** How much higher than the stop point the ride starts, in blocks. */
    public double startExtraHeight = 30;
    /** How wide the ride swings sideways (0 = straight line, 0.35 = a gentle curve). */
    public double sweep = 0.35;

    /** Pull #62: after the jump the empty boat goes to the sky dock and rests there for three minutes, when the dock stands (/iadmin piece dock). */
    public boolean moorAtDock = true;

    /** Push when jumping off: up and forward, in blocks per second. */
    public double jumpUp = 6;
    public double jumpForward = 1.5;
    /** Fall damage is cancelled until the player lands or this many seconds pass after the jump. */
    public double noFallSeconds = 15;

    /** Particle and sound at the landing ("bam"). Ids already used by the mod; "" = none. */
    public String landingParticle = "Wind";
    public double landingParticleScale = 1.5;
    public String landingSound = "SFX_Global_Weather_Thunder";
    public double landingSoundVolume = 0.5;

    /** Delay before the Welcome page opens after landing (or after a fallback teleport), in ms. */
    public long pageDelayMs = 900;

    long durationMs() {
        return (long) (Math.clamp(durationSeconds, 6.0, 60.0) * 1000.0);
    }

    double heightClamped() {
        return Math.clamp(height, 5.0, 60.0);
    }

    double startDistanceClamped() {
        return Math.clamp(startDistance, 40.0, 400.0);
    }

    float scaleClamped() {
        return (float) Math.clamp(boatScale, 0.5, 40.0);
    }

    long noFallMs() {
        return (long) (Math.clamp(noFallSeconds, 2.0, 60.0) * 1000.0);
    }

    /** Reads the file (or the defaults) and writes it back with every key. Call off the world thread. */
    @Nonnull
    static ArrivalConfig load(@Nonnull Path file) {
        ArrivalConfig c = null;
        try {
            if (Files.exists(file)) {
                c = new Gson().fromJson(Files.readString(file, StandardCharsets.UTF_8), ArrivalConfig.class);
            }
        } catch (Exception e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read " + file.getFileName() + "; using the defaults.");
        }
        if (c == null) {
            c = new ArrivalConfig();
            c.version = 50;
        }
        if (c.version < 13) {
            // batch 13 (item 16): the arrival boat is four times bigger (Sam); a scale set by hand is kept
            if (c.boatScale == 6) c.boatScale = 24;
            c.version = 13;
        }
        if (c.version < 14) {
            // Pull #14 (item 5): back to the normal-size boat (Sam: the 4x model broke apart and the ride ended early)
            if (c.boatScale == 24) c.boatScale = 6;
            c.version = 14;
        }
        if (c.version < 49) {
            // Pull #49 (Sam's storyboard): 24 seconds, from 380 blocks out; numbers set by hand are kept
            if (c.durationSeconds == 18) c.durationSeconds = 24;
            if (c.startDistance == 170) c.startDistance = 380;
            c.version = 49;
        }
        if (c.version < 50) {
            // Pull #50 (Sam's new boat); another boat set by hand is kept
            if (OLD_BOAT.equals(c.boatRole)) c.boatRole = NEW_BOAT;
            c.version = 50;
        }
        if (c.boatRole == null) c.boatRole = NEW_BOAT;
        if (c.landingParticle == null) c.landingParticle = "";
        if (c.landingSound == null) c.landingSound = "";
        c.save(file);
        return c;
    }

    /** Writes every key. */
    void save(@Nonnull Path file) {
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, new GsonBuilder().setPrettyPrinting().create().toJson(this), StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not write " + file.getFileName());
        }
    }
}
