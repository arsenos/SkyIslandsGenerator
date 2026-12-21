package com.skyislands.welcome;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.EventTitleUtil;
import com.skyislands.protect.StarterChest;

import javax.annotation.Nonnull;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.logging.Level;

/**
 * First-join welcome (title + chat), a one-line reminder on every join, the one-time starter kit and
 * the /rules command. State is kept in welcome.json; rules text in rules.txt (both in the plugin data folder).
 */
public final class WelcomeService {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();

    /** Item id, amount. Ids missing on this server are skipped. Verified in Assets.zip. */
    private static final Object[][] KIT = {
            {StarterChest.GLIDER_ID, 1},
            {"Tool_Grappling_Hook", 1},   // skipped (and logged) if the server has no item with this id
            {"Food_Bread", 6},
            {"Plant_Fruit_Apple", 6},
            {"Furniture_Crude_Torch", 8},
    };

    static final String[] DEFAULT_RULES = {
            "# Sky Islands server rules. Edit this file; lines starting with # are ignored.",
            "# Changes are picked up the next time someone runs /rules.",
            "1. No griefing: don't break, take or change anything on islands you weren't trusted on.",
            "2. No cheating: no hacked clients, exploits, duplication glitches or automation mods.",
            "3. Be respectful: no harassment, hate speech or personal attacks.",
            "4. No spam: no flooding chat, caps spam or repeated messages.",
            "5. No advertising other servers, sites or services.",
            "6. Staff decisions are final. If you disagree, talk to staff calmly in private.",
    };

    private static Path stateFile;
    private static Path rulesFile;
    private static final Set<String> WELCOMED = new LinkedHashSet<>();
    private static final Set<String> KIT_GIVEN = new LinkedHashSet<>();

    private static final class FileData {
        List<String> welcomed = new ArrayList<>();
        List<String> kitGiven = new ArrayList<>();
    }

    private WelcomeService() {
    }

    /** Loads state, creates rules.txt if missing and registers /rules. Call from plugin setup. */
    public static synchronized void install(@Nonnull JavaPlugin plugin) {
        Path dir = plugin.getDataDirectory();
        stateFile = dir.resolve("welcome.json");
        rulesFile = dir.resolve("rules.txt");
        load();
        ensureRulesFile();
        try {
            plugin.getCommandRegistry().registerCommand(new RulesCommand());
        } catch (RuntimeException e) {
            // another plugin (e.g. EssentialsPlus) may already own /rules: keep theirs
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not register /rules (another plugin may have it).");
        }
    }

    // ------------------------------------------------------------------ join

    /**
     * Shows the welcome (first join) or the reminder (later joins) and hands out the starter kit once.
     * Returns true if this was the player's first join.
     */
    public static boolean onJoin(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, World world,
                                 boolean kitEligible) {
        return onJoin(player, ref, world, kitEligible, false);
    }

    /** True if this player has never joined before (not in welcome.json yet). */
    public static synchronized boolean isFirstJoin(@Nonnull PlayerRef player) {
        return !WELCOMED.contains(player.getUuid().toString());
    }

    /**
     * Same; with arrivalTakesOver the first-join title and the long chat welcome are left out, because the
     * arrival ride (com.skyislands.arrival) shows its own titles and then the Welcome page.
     */
    public static boolean onJoin(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, World world,
                                 boolean kitEligible, boolean arrivalTakesOver) {
        String uuid = player.getUuid().toString();
        boolean first;
        synchronized (WelcomeService.class) {
            first = WELCOMED.add(uuid);
            if (first) save();
        }
        boolean needKit;

        synchronized (WelcomeService.class) {
            needKit = !KIT_GIVEN.contains(uuid);
            if (needKit && !kitEligible) {
                // veteran player (already has an island from before the kit existed): no kit
                KIT_GIVEN.add(uuid);
                save();
                needKit = false;
            }
        }
        if (first && arrivalTakesOver) {
            player.sendMessage(Message.raw("[Sky Islands] Welcome! Your boat to the Starter Lobby is on its way."
                    + (needKit ? " A glider, food and torches are in your inventory." : "")).color("#ffd84a"));
        } else if (first) {
            sendWelcome(player, needKit);
        } else {
            player.sendMessage(Message.raw("[Sky Islands] Welcome back! /island create, /island list, /island map, /rules")
                    .color("#7fd4ff"));
        }
        if (needKit) {
            if (world != null) {
                world.execute(() -> giveKit(player, ref));
            } else {
                giveKit(player, ref);
            }
        }
        return first;
    }

    private static void sendWelcome(PlayerRef player, boolean kit) {
        try {
            EventTitleUtil.showEventTitleToPlayer(player, Message.raw("Welcome to Sky Islands"),
                    Message.raw("Type /island create to make your island"), true);
        } catch (RuntimeException e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Welcome title failed");
        }
        String[] lines = {
                "=== Welcome to Sky Islands! ===",
                "You're in the Starter Lobby, floating high above the clouds.",
                "/island create - design and build your own floating island",
                "/island list - your islands (teleport home)",
                "/island map - map of all islands in the sky",
                "/island visit <player> - visit someone's island",
                "/island trust <player> - let a friend build on your island (or /island invite)",
                "/island permissions - choose what visitors can do on your island",
                "/island bounties - weekly goals with rewards",
                "Tip: /i is short for /island (e.g. /i home)",
                "/rules - server rules. Please read them!",
                kit ? "A glider, food and torches were put in your inventory. Have fun!" : "Have fun!",
        };
        for (int i = 0; i < lines.length; i++) {
            Message m = Message.raw(lines[i]);
            player.sendMessage(i == 0 ? m.color("#ffd84a").bold(true) : m.color(i == lines.length - 1 ? "#9cff9c" : "#ffffff"));
        }
    }

    /** World thread. Gives every kit item that exists; records the kit as given once anything went in. */
    private static void giveKit(PlayerRef player, Ref<EntityStore> ref) {
        if (ref == null || !ref.isValid()) return;
        String uuid = player.getUuid().toString();
        var itemMap = Item.getAssetMap();
        int given = 0;
        for (Object[] row : KIT) {
            String id = (String) row[0];
            int amount = (Integer) row[1];
            if (itemMap != null && itemMap.getAsset(id) == null) {
                LOG.at(Level.INFO).log("[SkyIslands] Starter kit: item " + id + " doesn't exist on this server; left out.");
                continue;
            }
            try {
                var tx = Player.giveItem(new ItemStack(id, amount), ref, ref.getStore());
                if (tx != null && tx.succeeded()) given++;
            } catch (RuntimeException e) {
                LOG.at(Level.INFO).withCause(e).log("[SkyIslands] Starter kit: couldn't give " + id);
            }
        }
        if (given > 0) {
            synchronized (WelcomeService.class) {
                KIT_GIVEN.add(uuid);
                save();
            }
        }
    }

    // ------------------------------------------------------------------ rules

    /** Rule lines from rules.txt (comments and blank lines dropped); defaults if unreadable. */
    public static List<String> rules() {
        return rules("en");
    }

    /**
     * Batch 11: rules in a language. French reads rules-fr.txt (same folder, same format) when it
     * exists and has rules, otherwise the English rules.txt.
     */
    public static List<String> rules(String lang) {
        if ("fr".equals(lang) && rulesFile != null) {
            Path fr = rulesFile.resolveSibling("rules-fr.txt");
            List<String> out = new ArrayList<>();
            try {
                if (Files.exists(fr)) {
                    for (String l : Files.readAllLines(fr, StandardCharsets.UTF_8)) {
                        String s = l.strip();
                        if (!s.isEmpty() && !s.startsWith("#")) out.add(s);
                    }
                }
            } catch (IOException e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read rules-fr.txt; showing the English rules.");
            }
            if (!out.isEmpty()) return out;
        }
        List<String> out = new ArrayList<>();
        try {
            if (rulesFile != null && Files.exists(rulesFile)) {
                for (String l : Files.readAllLines(rulesFile, StandardCharsets.UTF_8)) {
                    String s = l.strip();
                    if (s.isEmpty() || s.startsWith("#")) continue;
                    out.add(s);
                }
            }
        } catch (IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read rules.txt; showing default rules.");
        }
        if (out.isEmpty()) {
            for (String s : DEFAULT_RULES) if (!s.startsWith("#")) out.add(s);
        }
        return out;
    }

    private static void ensureRulesFile() {
        try {
            if (!Files.exists(rulesFile)) {
                Files.createDirectories(rulesFile.getParent());
                Files.write(rulesFile, List.of(DEFAULT_RULES), StandardCharsets.UTF_8);
            }
        } catch (IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not create rules.txt");
        }
    }

    // ------------------------------------------------------------------ persistence

    private static void load() {
        WELCOMED.clear();
        KIT_GIVEN.clear();
        try {
            if (Files.exists(stateFile)) {
                FileData d = new Gson().fromJson(Files.readString(stateFile, StandardCharsets.UTF_8), FileData.class);
                if (d != null) {
                    if (d.welcomed != null) WELCOMED.addAll(d.welcomed);
                    if (d.kitGiven != null) KIT_GIVEN.addAll(d.kitGiven);
                }
            }
        } catch (Exception e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read welcome.json; starting fresh.");
        }
    }

    private static void save() {
        if (stateFile == null) return;
        try {
            FileData d = new FileData();
            d.welcomed.addAll(WELCOMED);
            d.kitGiven.addAll(KIT_GIVEN);
            Files.createDirectories(stateFile.getParent());
            Path tmp = stateFile.resolveSibling(stateFile.getFileName() + ".tmp");
            Files.writeString(tmp, new GsonBuilder().setPrettyPrinting().create().toJson(d), StandardCharsets.UTF_8);
            Files.move(tmp, stateFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save welcome.json");
        }
    }
}
