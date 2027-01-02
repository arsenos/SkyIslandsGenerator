package com.skyislands.market;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.hypixel.hytale.logger.HytaleLogger;

import javax.annotation.Nonnull;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

/** market-config.json in the plugin folder. Written with these defaults the first time. */
final class MarketConfig {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static final Map<String, Integer> EGG_PRICES = new LinkedHashMap<>();

    static {
        EGG_PRICES.put("chicken", 40);
        EGG_PRICES.put("rabbit", 40);
        EGG_PRICES.put("pig", 80);
        EGG_PRICES.put("sheep", 80);
        EGG_PRICES.put("goat", 80);
        EGG_PRICES.put("cow", 100);
        EGG_PRICES.put("horse", 200);
    }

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
    /** Most animals on one island that eggs may still add to. */
    int animalsPerIsland = 40;

    /** Pull #38: version of the last default change applied to this file (38 = buying opens with EssentialsPlus's coins). */
    int version;
    /** "none" (buying off: "Buying opens soon"), "orbis" (Orbis Horizon balance, see OrbisHorizonCurrency) or
     *  "essentialsplus" (EssentialsPlus balance, see EssentialsPlusCurrency; the default since Pull #38). */
    String currency = "essentialsplus";
    /** Pull #38: coins that come with the daily reward (0 = none). Without a currency nobody gets any. */
    int coinsPerDay = 25;
    /** Pull #38: coins for each point of Sky Renown a bounty gives: a bounty of 10 points pays 50 (0 = none). */
    int coinsPerBountyPoint = 5;
    /** Draft 21: what the first vote of the week gives the one who votes. Sky Renown: as much as the smallest bounty. Coins: 0 until Sam has done the coin earn test. */
    int renownPerVote = 5;
    int coinsPerVote = 0;
    /** Pull #38: the egg shop, /market eggs: animal and price in coins. An animal that isn't in it, or costs 0, isn't sold. */
    Map<String, Integer> eggPrices = new LinkedHashMap<>(EGG_PRICES);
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
                old = !text.contains("\"stallsForStaff\"") || !text.contains("\"eggPrices\"") || !text.contains("\"animalsPerIsland\"") || !text.contains("\"coinsPerVote\"");   // so the new settings can be found in the file
                old |= c != null && c.open38();
            }
        } catch (Exception e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read market-config.json; using the defaults.");
            return new MarketConfig().clamp();
        }
        boolean write = c == null || old;
        if (c == null) {
            c = new MarketConfig();
            c.version = 38;
        }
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

    /** Pull #38: Sam opened buying. Once: a "none" he writes later stays. True when the file has to be written. */
    private boolean open38() {
        if (version >= 38) return false;
        version = 38;
        if (currency == null || currency.isBlank() || currency.strip().equalsIgnoreCase("none")) currency = "essentialsplus";
        return true;
    }

    private MarketConfig clamp() {
        coinsPerDay = Math.clamp(coinsPerDay, 0, 1_000_000);
        coinsPerBountyPoint = Math.clamp(coinsPerBountyPoint, 0, 100_000);
        renownPerVote = Math.clamp(renownPerVote, 0, 100);
        coinsPerVote = Math.clamp(coinsPerVote, 0, 10_000);
        if (eggPrices == null) eggPrices = new LinkedHashMap<>();
        eggPrices.values().removeIf(p -> p == null);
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
        animalsPerIsland = Math.clamp(animalsPerIsland, 1, 500);
        com.skyislands.eggs.AnimalEggs.mostPerIsland = animalsPerIsland;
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
