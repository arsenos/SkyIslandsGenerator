package com.skyislands.market;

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

/** market-config.json in the plugin folder. Written with these defaults the first time. */
final class MarketConfig {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** The island the stalls are on (the trading island; players see it as "the market island"). */
    String islandId = "hub-trading";
    /** Stall side in blocks (stalls are square, all heights). */
    int stallSize = 12;
    /** Open path between neighbouring stalls, in blocks. */
    int stallGap = 2;
    /** Most stalls laid out on the island (closest to the plaza first). */
    int maxStalls = 32;
    /** No stall within this many blocks (square) of the plaza centre: keeps the built market and its trees clear. */
    int plazaClearance = 18;
    /** Stall corners must be this far inside the island's edge (circle of width/2). */
    int edgeMargin = 10;
    /** Stalls every player may hold, whatever their rank. How many each rank gets is maxStalls in config.json's "tiers" (Pull #36). */
    int stallsPerPlayer = 1;
    /** Pull #36: stalls a moderator or an admin may hold. */
    int stallsForStaff = 4;
    /** Put 2-high wooden posts on a stall's corners when it is claimed (so the owner sees its edges). */
    boolean cornerPosts = true;
    /** Release a stall whose owner hasn't been online for this many days (0 = never). */
    int releaseAfterDaysOffline = 0;
    /** Stall keeper NPC role, first one that exists on the server. "Merchant" roles are kept by the no-mob rule. */
    List<String> npcRoles = new ArrayList<>(List.of("Klops_Merchant", "Kweebec_Merchant", "Empty_Role"));
    /** The keeper appears when a player is this close (blocks). */
    int npcRange = 64;
    /** /market shop (no number) opens the stall you're in or within this many blocks of. */
    int shopRange = 8;

    /** "none" (buying off: "Buying opens soon"), "orbis" (Orbis Horizon balance, see OrbisHorizonCurrency) or
     *  "essentialsplus" (EssentialsPlus balance, see EssentialsPlusCurrency). Default none: Sam switches it on. */
    String currency = "none";
    /** TODO Thursday: Orbis Horizon's balance class and methods (see OrbisHorizonCurrency). */
    String orbisClass = "";
    String orbisInstance = "";
    String orbisBalance = "";
    String orbisWithdraw = "";
    String orbisDeposit = "";
    String orbisName = "coins";

    @Nonnull
    static MarketConfig load(@Nonnull Path file) {
        MarketConfig c = null;
        boolean old = false;
        try {
            if (Files.exists(file)) {
                String text = Files.readString(file, StandardCharsets.UTF_8);
                c = GSON.fromJson(text, MarketConfig.class);
                old = !text.contains("\"stallsForStaff\"");   // so the new setting can be found in the file
            }
        } catch (Exception e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read market-config.json; using the defaults.");
            return new MarketConfig().clamp();
        }
        boolean write = c == null || old;
        if (c == null) c = new MarketConfig();
        c.clamp();
        if (write) {
            try {
                Files.createDirectories(file.getParent());
                Files.writeString(file, GSON.toJson(c), StandardCharsets.UTF_8);
            } catch (Exception e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not write market-config.json");
            }
        }
        return c;
    }

    private MarketConfig clamp() {
        if (islandId == null || islandId.isBlank()) islandId = "hub-trading";
        stallSize = Math.clamp(stallSize, 4, 48);
        stallGap = Math.clamp(stallGap, 0, 16);
        maxStalls = Math.clamp(maxStalls, 1, 400);
        plazaClearance = Math.clamp(plazaClearance, 0, 200);
        edgeMargin = Math.clamp(edgeMargin, 0, 100);
        stallsPerPlayer = Math.clamp(stallsPerPlayer, 1, 50);
        stallsForStaff = Math.clamp(stallsForStaff, 1, 50);
        releaseAfterDaysOffline = Math.clamp(releaseAfterDaysOffline, 0, 3650);
        if (npcRoles == null) npcRoles = new ArrayList<>();
        npcRange = Math.clamp(npcRange, 8, 256);
        shopRange = Math.clamp(shopRange, 0, 64);
        if (currency == null) currency = "none";
        return this;
    }

    @Nonnull
    Currency makeCurrency() {
        String c = currency.trim().toLowerCase(java.util.Locale.ROOT);
        if (c.equals("orbis") || c.equals("orbishorizon") || c.equals("orbis_horizon")) return new OrbisHorizonCurrency(this);
        if (c.equals("essentialsplus") || c.equals("essentials")) return new EssentialsPlusCurrency();   // Pull #22, item 3
        return new Currency.None();
    }
}
