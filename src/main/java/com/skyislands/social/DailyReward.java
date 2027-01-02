package com.skyislands.social;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import javax.annotation.Nonnull;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

/**
 * Batch 11, item 10: once a day at login, a small item reward; logging in on consecutive days grows
 * a streak, and the reward for day N of the streak is row N of daily-rewards.json (the last row
 * repeats). Missing a day starts the streak over. Day = the server's local day.
 */
public final class DailyReward {

    private record Reward(String item, int amount) {
    }

    private static final String[][] DEFAULTS = {
            // ids known to exist (the starter kit uses them); swap in better items in daily-rewards.json
            {"Food_Bread", "3"},
            {"Plant_Fruit_Apple", "5"},
            {"Furniture_Crude_Torch", "8"},
            {"Food_Bread", "8"},
            {"Plant_Fruit_Apple", "10"},
            {"Furniture_Crude_Torch", "16"},
            {"Food_Bread", "16"},
    };

    private static volatile List<Reward> rewards = List.of();

    private DailyReward() {
    }

    /** How many days in a row the reward keeps changing. */
    static int days() {
        return rewards.size();
    }

    public static void load(@Nonnull Path dataDir) {
        Path file = dataDir.resolve("daily-rewards.json");
        List<Reward> out = new ArrayList<>();
        try {
            if (!Files.exists(file)) {
                JsonObject o = new JsonObject();
                o.addProperty("_help", "Row 1 is day 1 of a login streak, row 2 day 2, ...; the last row repeats. "
                        + "Item ids are Hytale item names; an unknown id is skipped (logged).");
                JsonArray arr = new JsonArray();
                for (String[] r : DEFAULTS) {
                    JsonObject j = new JsonObject();
                    j.addProperty("item", r[0]);
                    j.addProperty("amount", Integer.parseInt(r[1]));
                    arr.add(j);
                }
                o.add("rewards", arr);
                Files.writeString(file, SocialStore.GSON.toJson(o), StandardCharsets.UTF_8);
            }
            JsonObject o = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            for (var e : o.getAsJsonArray("rewards")) {
                JsonObject j = e.getAsJsonObject();
                out.add(new Reward(j.get("item").getAsString(), Math.max(1, j.get("amount").getAsInt())));
            }
        } catch (Exception e) {
            SocialStore.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read daily-rewards.json; using the defaults.");
            out.clear();
            for (String[] r : DEFAULTS) out.add(new Reward(r[0], Integer.parseInt(r[1])));
        }
        rewards = List.copyOf(out);
    }

    /** Pull #33: the Daily reward button. Gives today's reward when it wasn't given yet (a full bag at the join, or a new day since), then shows the days. World thread. */
    public static void open(@Nonnull PlayerRef player) {
        onJoin(player);
        SocialStore.PlayerData d = SocialStore.player(player.getUuid().toString());
        com.skyislands.ui.Sheet sheet = new com.skyislands.ui.Sheet("Daily reward").sign(com.skyislands.ui.Sheet.Sign.CHECK);
        int top = rewards.size();
        if (top == 0) {
            sheet.empty(com.skyislands.ui.Sheet.Sign.CHECK, "There are no daily rewards on this server right now.").open(player);
            return;
        }
        boolean today = d.lastRewardDay == SocialStore.today();
        int streak = today ? d.streak : run(d, SocialStore.today()).days() - 1;
        sheet.hint(today ? "You got today's reward. Come back tomorrow for the next one; one missed day a week is forgiven."
                : "Your bag is full. Make room, then press Daily reward again.").progress(Math.min(streak, top), top);
        sheet.fact(com.skyislands.ui.Sheet.Sign.LOG, "Days in a row", String.valueOf(streak));
        long coins = com.skyislands.market.MarketService.dayCoins();
        if (coins > 0) sheet.fact(com.skyislands.ui.Sheet.Sign.MARKET, "Coins with each day's reward", com.skyislands.market.MarketService.coins(coins));
        for (int i = 0; i < top; i++) {
            Reward r = rewards.get(i);
            boolean got = i < streak, now = today && i == Math.min(streak, top) - 1;
            sheet.line(now ? com.skyislands.ui.Sheet.Gem.GOLD : got ? com.skyislands.ui.Sheet.Gem.TEAL : com.skyislands.ui.Sheet.Gem.OFF,
                    Fr.text(player, i == top - 1 ? "Day " + (i + 1) + " and after" : "Day " + (i + 1)) + (now ? " - " + Fr.text(player, "today") : ""),
                    r.amount() + " x " + com.skyislands.ui.Clock.name(player, r.item(), r.item().replace('_', ' ')));
        }
        sheet.open(player);
    }

    /** Pull #62: one missed day is forgiven, once every seven days. */
    private static com.skyislands.progress.FairRules.Run run(SocialStore.PlayerData d, long today) {
        return com.skyislands.progress.FairRules.login(new com.skyislands.progress.FairRules.Run(d.streak, d.forgivenOn), d.lastRewardDay, today);
    }

    /** World thread, at login. Gives today's reward if not given yet today. */
    public static void onJoin(@Nonnull PlayerRef player) {
        SocialStore.PlayerData d = SocialStore.player(player.getUuid().toString());
        long today = SocialStore.today();
        if (d.lastRewardDay == today || rewards.isEmpty()) return;
        com.skyislands.progress.FairRules.Run run = run(d, today);
        int streak = run.days();
        Reward r = rewards.get(Math.min(streak, rewards.size()) - 1);
        Ref<EntityStore> ref = player.getReference();
        if (ref == null || !ref.isValid()) return;
        var map = Item.getAssetMap();
        if (map != null && map.getAsset(r.item()) == null) {
            SocialStore.LOG.at(Level.INFO).log("[SkyIslands] Daily reward item " + r.item() + " doesn't exist; check daily-rewards.json.");
            return;
        }
        boolean ok;
        try {
            var tx = Player.giveItem(new ItemStack(r.item(), r.amount()), ref, ref.getStore());
            ok = tx != null && tx.succeeded();
        } catch (RuntimeException e) {
            ok = false;
        }
        if (!ok) {
            Lang.say(player, "reward.full");
            return;
        }
        d.lastRewardDay = today;
        d.streak = streak;
        d.forgivenOn = run.forgivenOn();
        SocialStore.savePlayers();
        long coins = com.skyislands.market.MarketService.dayCoins();   // Pull #38: something to spend at the market
        com.skyislands.market.MarketService.earn(player, coins, "a daily reward");
        Notice.GIFT.show(player, Lang.t(player, "reward.daily", streak, r.amount() + " x " + com.skyislands.ui.Clock.name(player, r.item(), r.item().replace('_', ' '))
                + (coins > 0 ? " + " + Fr.text(player, com.skyislands.market.MarketService.coins(coins)) : "")));
        Achievements.check(player);
    }
}
