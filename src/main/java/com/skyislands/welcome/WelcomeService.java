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

    /** Batch 12: the full rules from "The Floating Isles: server rules and player agreement". Nothing to accept. */
    static final String[] DEFAULT_RULES = {
            "# The Floating Isles rules, shown by /rules. Edit this file; lines starting with # are ignored,",
            "# lines starting with ## are shown as headings. Changes show the next time someone runs /rules.",
            "## Server rules",
            "1. Be respectful: no harassment, hate speech, slurs, threats or bullying, in game or on Discord.",
            "2. No griefing: don't break, change or build on someone else's island or claim without their trust.",
            "3. No stealing: don't take items from chests, stalls or drops that aren't yours.",
            "4. No cheating: no hacked clients, x-ray, fly, auto-clickers or macros.",
            "5. No exploiting bugs: report bugs and dupes with /report instead of using them.",
            "6. No spam: no flooding chat, repeated requests or caps spam.",
            "7. No advertising: don't promote other servers, sites or Discords.",
            "8. Keep it family friendly: no NSFW names, builds, skins or chat.",
            "9. No scamming: trades and market sales must be honest.",
            "10. No real-money trading: don't sell items, islands or accounts for real money.",
            "11. Respect staff: follow staff instructions; disagree through an appeal, not in public chat.",
            "12. Use /report: report problems in game or on Discord; false reports are punished too.",
            "13. Appropriate names: no offensive, impersonating or staff-like names.",
            "14. Picture frames: no nudity, sexual content, gore or graphic violence, hate symbols, private photos of real people, ads or junk images. The image is removed with a warning; after that, upload rights are taken away or it's a ban.",
            "## Rules for our server's features",
            "Allies: building in the gap between two islands needs both owners to agree with /i ally.",
            "Trust levels: only give visit, build or chest trust to people you trust. If someone abuses it, staff can step in case by case.",
            "Island kick and ban: owners can kick or ban visitors from their own island; don't use it to trap or bait players.",
            "Market stalls: price honestly and stock what you list; no bait listings or scam stalls.",
            "Survival world: it resets every week, so anything left there is lost; bosses and loot are first come, first served.",
            "Survival fair play: no blocking the portal, camping boss spawns, or stealing someone's kill.",
            "Flying machines: fly over islands freely; parking on someone else's island is fine if the owner doesn't mind, but don't ram or block it.",
            "/unstuck: only for when you are really stuck, not to escape a fight or a trap you set.",
            "Creator tools: staff only; don't try to get or use them as a player.",
            "Ranks: player, moderator and admin; don't pretend to be staff or ask staff for ranks.",
            "Rollbacks: staff can roll back griefing; rollbacks may not restore every item or block rotation.",
            "Voice chat: the same rules count when you talk. No shouting, loud music or sounds to annoy people.",
            "## If rules are broken",
            "Staff go step by step: warning, mute, kick, temporary ban, permanent ban. Serious offences like cheating, hate speech or heavy griefing can skip steps.",
    };

    /** French version, written to rules-fr.txt the first time. */
    static final String[] DEFAULT_RULES_FR = {
            "# Règles de The Floating Isles, montrées par /rules aux joueurs en français. Lignes avec # ignorées,",
            "# lignes avec ## montrées comme titres.",
            "## Règles du serveur",
            "1. Sois respectueux : pas de harcèlement, de propos haineux, d'insultes, de menaces ni d'intimidation, en jeu ou sur Discord.",
            "2. Pas de grief : ne casse, ne change et ne construis rien sur l'île ou la zone d'un autre sans sa confiance.",
            "3. Pas de vol : ne prends rien dans les coffres, kiosques ou objets au sol qui ne sont pas à toi.",
            "4. Pas de triche : pas de client modifié, x-ray, vol, auto-clic ou macro.",
            "5. Pas d'abus de bugs : signale les bugs et duplications avec /report au lieu de t'en servir.",
            "6. Pas de spam : pas d'inondation du chat, de demandes répétées ni de majuscules à répétition.",
            "7. Pas de publicité : ne fais pas la promotion d'autres serveurs, sites ou Discord.",
            "8. Reste convenable pour tous : pas de noms, constructions, apparences ou messages déplacés.",
            "9. Pas d'arnaque : les échanges et les ventes au marché doivent être honnêtes.",
            "10. Pas d'argent réel : ne vends pas d'objets, d'îles ou de comptes contre de l'argent réel.",
            "11. Respecte l'équipe : suis les consignes de l'équipe; pour contester, fais un appel, pas dans le chat public.",
            "12. Utilise /report : signale les problèmes en jeu ou sur Discord; les faux signalements sont punis aussi.",
            "13. Noms convenables : pas de noms offensants, d'usurpation ou qui imitent l'équipe.",
            "14. Cadres photo : pas de nudité, de contenu sexuel, de gore ou de violence graphique, de symboles haineux, de photos privées de vraies personnes, de pubs ni d'images inutiles. L'image est retirée avec un avertissement; ensuite, le droit d'envoyer des images est retiré, ou c'est le bannissement.",
            "## Règles des fonctions du serveur",
            "Alliés : construire dans l'espace entre deux îles demande l'accord des deux propriétaires avec /i ally.",
            "Niveaux de confiance : donne la confiance visite, construction ou coffre seulement à des gens de confiance. En cas d'abus, l'équipe peut intervenir au cas par cas.",
            "Expulser et bannir d'une île : les propriétaires peuvent expulser ou bannir des visiteurs de leur île; ne t'en sers pas pour piéger des joueurs.",
            "Kiosques du marché : prix honnêtes et stock réel; pas d'annonces trompeuses ni de kiosques arnaques.",
            "Monde de survie : il est remis à zéro chaque semaine, ce qui y reste est perdu; boss et butin au premier arrivé.",
            "Survie fair-play : ne bloque pas le portail, ne campe pas les boss et ne vole pas la victoire d'un autre.",
            "Machines volantes : survole les îles librement; stationner sur l'île d'un autre est correct s'il est d'accord, mais ne la percute pas et ne la bloque pas.",
            "/unstuck : seulement si tu es vraiment coincé, pas pour fuir un combat ou un piège que tu as posé.",
            "Outils de création : réservés à l'équipe; n'essaie pas de les obtenir comme joueur.",
            "Rangs : joueur, modérateur et admin; ne te fais pas passer pour l'équipe et ne demande pas de rang.",
            "Retours en arrière : l'équipe peut annuler un grief; tous les objets ou l'orientation des blocs ne reviennent pas toujours.",
            "Chat vocal : les mêmes règles comptent quand tu parles. Pas de cris, de musique forte ni de sons pour déranger.",
            "## Si une règle n'est pas respectée",
            "L'équipe y va par étapes : avertissement, mise en sourdine, expulsion, bannissement temporaire, bannissement permanent. Les fautes graves comme la triche, les propos haineux ou un gros grief peuvent sauter des étapes.",
    };

    /** The rules.txt that versions before batch 12 wrote; replaced by the full rules if left unedited. */
    private static final String[] OLD_DEFAULT_RULES = {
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
        com.skyislands.command.OwnCommands.register(plugin, RulesCommand::new);   // Pull #31: ours, also when EssentialsPlus has one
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
            player.sendMessage(com.skyislands.social.Fr.raw(player, "[Sky Islands] Welcome! Your boat to the Starter Lobby is on its way."
                    + (needKit ? " A glider, food and torches are in your inventory." : "")).color(com.skyislands.social.Tone.NEWS.hex));
        } else if (first) {
            sendWelcome(player, needKit);
        } else {
            player.sendMessage(com.skyislands.social.Fr.raw(player, "[Sky Islands] Welcome back! /i create, /i list, /i map, /i rules")
                    .color(com.skyislands.social.Tone.HELP.hex));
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
        com.skyislands.social.BigTitle.show(player, "Welcome to The Floating Isles",
                "Take your Island licence in your hand and right click to make your island");
        String[] lines = {
                "=== Welcome to The Floating Isles! ===",
                "You're in the Starter Lobby, floating high above the clouds.",
                "Island licence - take it in your hand and right click to design and build your own floating island",
                "/i list - your islands (teleport home)",
                "/i map - map of all islands in the sky",
                "/i visit - pick an island to visit, or /i visit <player>",
                "/i trust <player> - let a friend build on your island (or /i invite)",
                "/i permissions - choose what visitors can do on your island",
                "/i bounties - weekly goals with rewards",
                "Tip: /i is short for /island (e.g. /i home)",
                "/i rules - server rules. Please read them!",
                kit ? "A glider, food and torches were put in your inventory. Have fun!" : "Have fun!",
        };
        for (int i = 0; i < lines.length; i++) {
            Message m = com.skyislands.social.Fr.raw(player, lines[i]);
            player.sendMessage(i == 0 ? m.color(com.skyislands.social.Tone.NEWS.hex).bold(true) : m.color(i == lines.length - 1 ? com.skyislands.social.Tone.GOOD.hex : com.skyislands.social.Tone.TEXT.hex));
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

    /** True for a "## Heading" line from rules.txt. */
    public static boolean isHeading(@Nonnull String line) {
        return line.startsWith("##");
    }

    /** The heading text without the leading #s. */
    @Nonnull
    public static String headingText(@Nonnull String line) {
        return line.replaceFirst("^#+\\s*", "");
    }

    /** The first section only (the general server rules, no headings): for the Welcome page. */
    @Nonnull
    public static List<String> mainRules(String lang) {
        List<String> out = new ArrayList<>();
        int headings = 0;
        for (String l : rules(lang)) {
            if (isHeading(l)) {
                if (++headings > 1) break;
                continue;
            }
            out.add(l);
        }
        return out;
    }

    /** Rule lines from rules.txt (comments and blank lines dropped, "## " headings kept); defaults if unreadable. */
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
                        if (!s.isEmpty() && (!s.startsWith("#") || s.startsWith("##"))) out.add(s);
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
                    if (s.isEmpty() || (s.startsWith("#") && !s.startsWith("##"))) continue;
                    out.add(s);
                }
            }
        } catch (IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read rules.txt; showing default rules.");
        }
        if (out.isEmpty()) {
            for (String s : DEFAULT_RULES) if (!s.startsWith("#") || s.startsWith("##")) out.add(s);
        }
        return out;
    }

    private static void ensureRulesFile() {
        try {
            Files.createDirectories(rulesFile.getParent());
            if (!Files.exists(rulesFile)) {
                Files.write(rulesFile, List.of(DEFAULT_RULES), StandardCharsets.UTF_8);
            } else {
                List<String> cur = new ArrayList<>();
                for (String l : Files.readAllLines(rulesFile, StandardCharsets.UTF_8)) if (!l.isBlank()) cur.add(l.strip());
                if (cur.equals(List.of(OLD_DEFAULT_RULES))) {
                    // never edited: bring in the full rules (batch 12)
                    Files.write(rulesFile, List.of(DEFAULT_RULES), StandardCharsets.UTF_8);
                    LOG.at(Level.INFO).log("[SkyIslands] rules.txt updated to the full server rules.");
                }
            }
            Path fr = rulesFile.resolveSibling("rules-fr.txt");
            if (!Files.exists(fr)) Files.write(fr, List.of(DEFAULT_RULES_FR), StandardCharsets.UTF_8);
            // Pull #15 (item 13): the picture frame rule goes into files written by older versions too
            addRuleLine(rulesFile, "14. Picture frames", "picture frames", "13.", DEFAULT_RULES);
            addRuleLine(fr, "14. Cadres photo", "cadres photo", "13.", DEFAULT_RULES_FR);
            // Pull #38: the voice chat rule (Sam picked the words), and Partner is called Ally since Pull #31
            addRuleLine(rulesFile, "Voice chat:", "voice chat", "Rollbacks:", DEFAULT_RULES);
            addRuleLine(fr, "Chat vocal :", "chat vocal", "Retours en arrière :", DEFAULT_RULES_FR);
            swapRuleLine(rulesFile, "Partners: building in the gap between two islands needs both owners to agree with /i partner.", "Allies:", DEFAULT_RULES);
            swapRuleLine(fr, "Partenaires : construire dans l'espace entre deux îles demande l'accord des deux propriétaires avec /i partner.", "Alliés :", DEFAULT_RULES_FR);
            // Pull #46: "bug" in French too
            swapRuleLine(fr, "5. Pas d'abus de bogues : signale les bogues et duplications avec /report au lieu de t'en servir.", "5. Pas d'abus de bugs", DEFAULT_RULES_FR);
        } catch (IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not create rules.txt / rules-fr.txt");
        }
    }

    /**
     * Pull #15 (item 13): adds the default line starting with {@code key} after the line starting with
     * {@code after} (or after the last numbered server rule) when no line of the file has {@code word} in it yet.
     */
    static void addRuleLine(Path file, String key, String word, String after, String[] defaults) throws IOException {
        if (!Files.exists(file)) return;
        String line = null;
        for (String d : defaults) if (d.startsWith(key)) line = d;
        if (line == null) return;
        List<String> cur = new ArrayList<>(Files.readAllLines(file, StandardCharsets.UTF_8));
        for (String l : cur) if (l.toLowerCase(java.util.Locale.ROOT).contains(word)) return;
        int at = -1;
        for (int i = 0; i < cur.size(); i++) if (cur.get(i).strip().startsWith(after)) at = i;
        if (at < 0) {
            for (int i = 0; i < cur.size(); i++) {
                String s = cur.get(i).strip();
                if (s.startsWith("##") && at >= 0) break;
                if (!s.isEmpty() && Character.isDigit(s.charAt(0))) at = i;
            }
        }
        if (at < 0) cur.add(line);
        else cur.add(at + 1, line);
        Files.write(file, cur, StandardCharsets.UTF_8);
        LOG.at(Level.INFO).log("[SkyIslands] Added the rule about " + word + " to " + file.getFileName());
    }

    /** Pull #38: puts the default line starting with {@code key} in the place of an old default line, if nobody changed that one. */
    static void swapRuleLine(Path file, String old, String key, String[] defaults) throws IOException {
        List<String> cur = new ArrayList<>(Files.readAllLines(file, StandardCharsets.UTF_8));
        for (String d : defaults) {
            if (!d.startsWith(key)) continue;
            boolean[] hit = {false};
            cur.replaceAll(l -> {
                if (!l.strip().equals(old)) return l;
                hit[0] = true;
                return d;
            });
            if (hit[0]) Files.write(file, cur, StandardCharsets.UTF_8);
            return;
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
