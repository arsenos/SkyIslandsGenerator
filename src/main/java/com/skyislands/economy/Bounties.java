package com.skyislands.economy;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.logging.Level;

/**
 * Sky Bounties: the "something to do after building" loop. Every week three delivery bounties are
 * posted (one easy, one medium, one hard), mostly metal bars smelted from the ores of the weekly
 * portal worlds. Players hand the items in with /island turnin and get a reward item plus Sky Renown
 * points; /island bountytop shows the renown ranking. Each bounty can be claimed once per player per week.
 *
 * <p>Files in the plugin data folder: bounty-pool.json (the list bounties are drawn from: edit it to
 * change items, amounts, points and rewards; items that don't exist on the server are skipped) and
 * bounties.json (this week's bounties, claims and everyone's renown).
 */
public final class Bounties {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String PREFIX = "[Sky Islands] ";
    private static final int PER_WEEK = 3;

    /** One entry of the pool. */
    static final class Entry {
        String item;
        int amount;
        int points;
        String reward;
        int rewardAmount;

        Entry() {
        }

        Entry(String item, int amount, int points, String reward, int rewardAmount) {
            this.item = item;
            this.amount = amount;
            this.points = points;
            this.reward = reward;
            this.rewardAmount = rewardAmount;
        }
    }

    private static final class State {
        String week = "";
        List<Entry> current = new ArrayList<>();
        /** uuid -> indices of this week's bounties they claimed. */
        Map<String, List<Integer>> claims = new HashMap<>();
        /** uuid -> Sky Renown (all time). */
        Map<String, Integer> renown = new HashMap<>();
        Map<String, String> names = new HashMap<>();
    }

    private static final Entry[] DEFAULT_POOL = {
            new Entry("Food_Bread", 32, 5, "Plant_Sapling_Apple", 4),
            new Entry("Ingredient_Bar_Copper", 32, 10, "Ingredient_Bar_Silver", 4),
            new Entry("Ingredient_Bar_Iron", 32, 10, "Ingredient_Bar_Gold", 4),
            new Entry("Ingredient_Bar_Silver", 16, 20, "Ingredient_Bar_Cobalt", 4),
            new Entry("Ingredient_Bar_Gold", 16, 20, "Ingredient_Bar_Cobalt", 6),
            new Entry("Ingredient_Bar_Cobalt", 12, 30, "Ingredient_Bar_Mithril", 3),
            new Entry("Ingredient_Bar_Thorium", 12, 30, "Ingredient_Bar_Mithril", 3),
            new Entry("Ingredient_Bar_Mithril", 8, 50, "Ingredient_Bar_Adamantite", 3),
            new Entry("Ingredient_Bar_Adamantite", 6, 60, "Ingredient_Bar_Onyxium", 2),
            new Entry("Ingredient_Bar_Onyxium", 4, 80, "Tool_Pickaxe_Onyxium", 1),
    };

    private static Path stateFile;
    private static Path poolFile;
    private static List<Entry> pool = List.of(DEFAULT_POOL);
    private static State state = new State();

    private Bounties() {
    }

    /** Loads the files. Call from plugin setup, before the commands are built. */
    public static synchronized void install(@Nonnull JavaPlugin plugin) {
        Path dir = plugin.getDataDirectory();
        stateFile = dir.resolve("bounties.json");
        poolFile = dir.resolve("bounty-pool.json");
        try {
            if (Files.exists(poolFile)) {
                Entry[] arr = GSON.fromJson(Files.readString(poolFile, StandardCharsets.UTF_8), Entry[].class);
                List<Entry> list = new ArrayList<>();
                if (arr != null) {
                    for (Entry e : arr) {
                        if (e != null && e.item != null && !e.item.isBlank() && e.amount > 0) list.add(e);
                    }
                }
                if (!list.isEmpty()) pool = List.copyOf(list);
            } else {
                Files.createDirectories(dir);
                Files.writeString(poolFile, GSON.toJson(DEFAULT_POOL), StandardCharsets.UTF_8);
            }
        } catch (Exception e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read bounty-pool.json; using the default bounties.");
        }
        try {
            if (Files.exists(stateFile)) {
                State s = GSON.fromJson(Files.readString(stateFile, StandardCharsets.UTF_8), State.class);
                if (s != null) {
                    if (s.current == null) s.current = new ArrayList<>();
                    if (s.claims == null) s.claims = new HashMap<>();
                    if (s.renown == null) s.renown = new HashMap<>();
                    if (s.names == null) s.names = new HashMap<>();
                    if (s.week == null) s.week = "";
                    state = s;
                }
            }
        } catch (Exception e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read bounties.json; starting a fresh bounty board.");
        }
        LOG.at(Level.INFO).log("[SkyIslands] Sky Bounties: " + pool.size() + " possible bounties, " + PER_WEEK + " posted each week.");
    }

    /** Draft 21: Sky Renown for something other than a bounty. Returns the player's new total. Any thread. */
    public static int give(@Nonnull PlayerRef player, int points) {
        String uuid = player.getUuid().toString();
        synchronized (Bounties.class) {
            int total = state.renown.merge(uuid, Math.max(0, points), Integer::sum);
            state.names.put(uuid, player.getUsername());
            save();
            return total;
        }
    }

    /** /island bounties | turnin | bountytop. Call from IslandCommand's constructor. */
    public static void addTo(@Nonnull AbstractCommand island) {
        island.addSubCommand(new ListCmd());
        island.addSubCommand(new com.skyislands.social.NoticeBoard.Cmd());   // job 100
        island.addSubCommand(new TurnIn());
        island.addSubCommand(new Top());
    }

    /** /iadmin bountyreset : posts a fresh set of bounties now (claims cleared, renown kept). */
    public static void addToAdmin(@Nonnull AbstractCommandCollection admin) {
        admin.addSubCommand(new Reset());
    }

    // ------------------------------------------------------------------ week

    static String weekId() {
        LocalDate d = LocalDate.now(ZoneOffset.UTC);
        return d.get(IsoFields.WEEK_BASED_YEAR) + "-W" + d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
    }

    /** Posts new bounties when the week changed (or forced). Caller holds the lock. */
    private static void rollIfNeeded(boolean force) {
        String week = weekId();
        if (!force && week.equals(state.week) && !state.current.isEmpty()) return;
        List<Entry> usable = new ArrayList<>();
        var items = Item.getAssetMap();
        for (Entry e : pool) {
            if (items == null || items.getAsset(e.item) != null) usable.add(e);
        }
        usable.sort(Comparator.comparingInt(e -> e.points));
        List<Entry> picked = new ArrayList<>();
        SplittableRandom rnd = new SplittableRandom(week.hashCode() * 31L + (force ? System.nanoTime() : 0));
        if (!usable.isEmpty()) {
            int n = usable.size();
            for (int k = 0; k < PER_WEEK && picked.size() < n; k++) {
                // one from each third of the list (sorted by points): easy, medium, hard
                int lo = n * k / PER_WEEK, hi = Math.max(lo + 1, n * (k + 1) / PER_WEEK);
                Entry e = usable.get(Math.min(n - 1, lo + rnd.nextInt(hi - lo)));
                if (!picked.contains(e)) picked.add(e);
            }
        }
        state.week = week;
        state.current = picked;
        state.claims = new HashMap<>();
        save();
        LOG.at(Level.INFO).log("[SkyIslands] New Sky Bounties for " + week + ": " + describe(picked));
    }

    private static String describe(List<Entry> list) {
        StringBuilder sb = new StringBuilder();
        for (Entry e : list) {
            if (!sb.isEmpty()) sb.append("; ");
            sb.append(e.amount).append(" x ").append(e.item);
        }
        return sb.toString();
    }

    /** "Ingredient_Bar_Mithril" -> "Mithril Bar"-ish readable text. */
    static String pretty(String id) {
        String s = id;
        for (String pre : new String[]{"Ingredient_", "Plant_", "Food_", "Tool_", "Weapon_", "Armor_"}) {
            if (s.startsWith(pre)) {
                s = s.substring(pre.length());
                break;
            }
        }
        String[] parts = s.split("_");
        if (parts.length == 2 && parts[0].equals("Bar")) return parts[1] + " Bar";
        return String.join(" ", parts);
    }

    private static void save() {
        if (stateFile == null) return;
        try {
            Files.createDirectories(stateFile.getParent());
            Path tmp = stateFile.resolveSibling(stateFile.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(state), StandardCharsets.UTF_8);
            Files.move(tmp, stateFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save bounties.json");
        }
    }

    // ------------------------------------------------------------------ inventory (reflection-safe)

    /**
     * Takes exactly {@code amount} of {@code item} from the container, or nothing. Uses the container's
     * canRemoveItemStack / removeItemStack when the server has them (looked up at runtime, so a
     * renamed method can't stop the plugin from loading). Returns false if not possible.
     */
    /** Takes exactly this many out of a bag; false when they aren't all there. World thread. */
    public static boolean take(Object container, String item, int amount) {
        try {
            ItemStack stack = new ItemStack(item, amount);
            Method can = method(container, "canRemoveItemStack");
            Method remove = method(container, "removeItemStack");
            if (remove == null) return false;
            if (can != null && Boolean.FALSE.equals(can.invoke(container, stack))) return false;
            Object tx = remove.invoke(container, stack);
            if (tx == null) return false;
            Method ok = tx.getClass().getMethod("succeeded");
            ok.trySetAccessible();
            return Boolean.TRUE.equals(ok.invoke(tx));
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Bounty turn-in: could not take " + item);
            return false;
        }
    }

    @Nullable
    private static Method method(Object target, String name) {
        for (Method m : target.getClass().getMethods()) {
            if (m.getName().equals(name) && m.getParameterCount() == 1
                    && m.getParameterTypes()[0].isAssignableFrom(ItemStack.class)) {
                m.trySetAccessible();
                return m;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ commands

    /** Pull #25: the list page, with what the player already carries. Any thread. */
    private static void show(@Nonnull PlayerRef player, @Nonnull String news) {
        World world = player.getWorldUuid() == null ? null : Universe.get().getWorld(player.getWorldUuid());
        if (world == null) return;
        Runnable open = () -> {
            Ref<EntityStore> ref = player.getReference();
            if (!player.isValid() || ref == null || !ref.isValid()) return;
            Player p = ref.getStore().getComponent(ref, Player.getComponentType());
            sheet(player, p == null ? null : p.getInventory(), news).open(player);
        };
        if (world.isInThread()) open.run();
        else world.execute(open);
    }

    @Nonnull
    private static com.skyislands.ui.Sheet sheet(@Nullable PlayerRef player, @Nullable com.hypixel.hytale.server.core.inventory.Inventory bag,
                                                 @Nonnull String news) {
        List<Entry> list;
        List<Integer> mine;
        synchronized (Bounties.class) {
            rollIfNeeded(false);
            list = new ArrayList<>(state.current);
            mine = player == null ? List.of() : List.copyOf(state.claims.getOrDefault(player.getUuid().toString(), List.of()));
        }
        com.skyislands.ui.Sheet sheet = new com.skyislands.ui.Sheet("Sky Bounties").sign(com.skyislands.ui.Sheet.Sign.BOUNTY);
        int done = 0;
        var items = Item.getAssetMap();
        for (int i = 0; i < list.size(); i++) {
            Entry e = list.get(i);
            boolean ok = mine.contains(i);
            if (ok) done++;
            boolean reward = e.reward != null && !e.reward.isBlank() && e.rewardAmount > 0 && (items == null || items.getAsset(e.reward) != null);
            sheet.goal(new com.skyislands.ui.Sheet.Goal(e.item, pretty(e.item), have(bag, e.item), e.amount, ok, e.points,
                    reward ? e.reward : null, reward ? pretty(e.reward) : "", e.rewardAmount, "island turnin " + (i + 1),
                    com.skyislands.market.MarketService.coins(com.skyislands.market.MarketService.bountyCoins(e.points))));
        }
        if (list.isEmpty()) return sheet.hint("No bounties are posted right now.");
        sheet.hint(!news.isEmpty() ? news : done == list.size() ? "You've done every bounty this week. New ones come on Sunday evening, Québec time."
                : "New ones every Sunday evening, Québec time. Carry the items in your hotbar or bag, then press Hand in.").progress(done, list.size());
        return done == list.size() ? sheet.go("Bounty ranking", "island bountytop") : sheet.go("Hand in items", "island turnin");
    }

    /** How many of this item are in the bag, or -1 when that can't be read. */
    private static int have(@Nullable com.hypixel.hytale.server.core.inventory.Inventory bag, String item) {
        try {
            return bag == null ? -1 : bag.getCombinedHotbarFirst().countItemStacks(s -> item.equals(s.getItemId()));
        } catch (RuntimeException | LinkageError e) {
            LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Bounties: could not count " + item);
            return -1;
        }
    }

    /** /island bounties */
    static final class ListCmd extends CommandBase {
        ListCmd() {
            super("bounties", "This week's Sky Bounties: deliver items for rewards and Sky Renown");
            setPermissionGroup(GameMode.Adventure);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            PlayerRef player = null;
            if (ctx.isPlayer()) player = Universe.get().getPlayer(ctx.sender().getUuid());
            if (player == null) sheet(null, null, "").open(ctx);
            else show(player, "");
        }
    }

    /** /island turnin : hands in every bounty the player has the items for; /island turnin 2 : only the second one. */
    static final class TurnIn extends AbstractPlayerCommand {
        TurnIn() {
            super("turnin", "Hand in items for this week's Sky Bounties");
            setPermissionGroup(GameMode.Adventure);
            com.skyislands.moderation.CommandText.allowExtraWords(this);
        }

        /** The prize fits in the bag, or there is none to give. */
        private static boolean room(Player p, Entry e) {
            if (e.reward == null || e.reward.isBlank() || e.rewardAmount <= 0) return true;
            var items = Item.getAssetMap();
            if (items != null && items.getAsset(e.reward) == null) return true;   // no such item here: nothing to give
            return p.getInventory().getCombinedHotbarFirst().canAddItemStack(new ItemStack(e.reward, e.rewardAmount));
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            Player p = store.getComponent(ref, Player.getComponentType());
            if (p == null || p.getInventory() == null) {
                ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, PREFIX + "Your inventory isn't available right now."));
                return;
            }
            int only = -1;   // the Hand in key beside one item (Pull #31)
            String word = com.skyislands.moderation.CommandText.rest(ctx, getName(), 0, "").strip();
            if (word.matches("\\d{1,3}")) only = Integer.parseInt(word) - 1;
            Object container = p.getInventory().getCombinedHotbarFirst();
            String uuid = player.getUuid().toString();
            int handed = 0, gained = 0;
            List<String> missing = new ArrayList<>();
            boolean full = false;
            synchronized (Bounties.class) {
                rollIfNeeded(false);
                List<Integer> mine = new ArrayList<>(state.claims.getOrDefault(uuid, List.of()));
                for (int i = 0; i < state.current.size(); i++) {
                    if (mine.contains(i) || only >= 0 && i != only) continue;
                    Entry e = state.current.get(i);
                    if (!room(p, e)) {   // before the items are taken: a full bag used to cost the player the prize
                        full = true;
                        continue;
                    }
                    if (!take(container, e.item, e.amount)) {
                        missing.add(e.amount + " " + pretty(e.item));
                        continue;
                    }
                    mine.add(i);
                    handed++;
                    gained += e.points;
                    if (e.reward != null && !e.reward.isBlank() && e.rewardAmount > 0) {
                        var items = Item.getAssetMap();
                        if (items == null || items.getAsset(e.reward) != null) {
                            try {
                                var tx = Player.giveItem(new ItemStack(e.reward, e.rewardAmount), ref, store);
                                if (tx == null || !tx.succeeded()) {
                                    ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, PREFIX + "Your inventory was full: the reward ("
                                            + e.rewardAmount + " " + pretty(e.reward) + ") could not be given. Tell an admin."));
                                    LOG.at(Level.INFO).log("[SkyIslands] Bounty reward not given (inventory full): "
                                            + player.getUsername() + " " + e.rewardAmount + " x " + e.reward);
                                }
                            } catch (RuntimeException ex) {
                                LOG.at(Level.WARNING).withCause(ex).log("[SkyIslands] Bounty reward failed for " + player.getUsername());
                            }
                        }
                    }
                }
                if (handed > 0) {
                    state.claims.put(uuid, mine);
                    state.renown.merge(uuid, gained, Integer::sum);
                    state.names.put(uuid, player.getUsername());
                    save();
                }
            }
            if (full) {
                ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, PREFIX + "Make room in your bag first. Your bounty is still open."));
                if (handed == 0) return;
            }
            if (handed > 0) {
                int total;
                synchronized (Bounties.class) {
                    total = state.renown.getOrDefault(uuid, 0);
                }
                long coins = com.skyislands.market.MarketService.bountyCoins(gained);   // Pull #38: there has to be a way to earn some
                com.skyislands.market.MarketService.earn(player, coins, "a Sky Bounty");
                show(player, coins > 0 ? "Bounty complete! +" + gained + " Sky Renown (total " + total + ") and " + com.skyislands.market.MarketService.coins(coins) + "."
                        : "Bounty complete! +" + gained + " Sky Renown (total " + total + ").");
                if (handed >= 1) announce(player.getUsername() + " completed " + (handed == 1 ? "a Sky Bounty" : handed + " Sky Bounties") + "!");
            } else if (missing.isEmpty()) {
                show(player, "");
            } else {
                show(player, "You don't have the items yet. They must be in your hotbar or bag.");
            }
        }

        private static void announce(String text) {
            try {
                for (PlayerRef pr : Universe.get().getPlayers()) {
                    com.skyislands.social.Notice.BOUNTY.show(pr, text);
                }
            } catch (RuntimeException ignored) {
                // announcement is cosmetic
            }
        }
    }

    /** /island bountytop */
    static final class Top extends CommandBase {
        Top() {
            super("bountytop", "The Sky Renown ranking (points from Sky Bounties and votes)");
            setPermissionGroup(GameMode.Adventure);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            Map<String, Integer> copy;
            Map<String, String> names;
            synchronized (Bounties.class) {
                copy = new LinkedHashMap<>(state.renown);
                names = new HashMap<>(state.names);
            }
            if (copy.isEmpty()) {
                ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, PREFIX + "Nobody has finished a bounty yet. See /i bounties."));
                return;
            }
            List<Map.Entry<String, Integer>> sorted = new ArrayList<>(copy.entrySet());
            sorted.sort(Map.Entry.<String, Integer>comparingByValue().reversed());
            String me = ctx.isPlayer() ? ctx.sender().getUuid().toString() : "";
            com.skyislands.ui.Sheet sheet = new com.skyislands.ui.Sheet("Bounty ranking").sign(com.skyislands.ui.Sheet.Sign.BOUNTY).hint("Sky Renown: points from Sky Bounties and from your weekly vote.").go("Sky Bounties", "island bounties");
            for (int i = 0; i < sorted.size(); i++) {
                var e = sorted.get(i);
                if (i >= 20 && !e.getKey().equals(me)) continue;   // the first 20, and yourself
                sheet.person(e.getKey(), (i + 1) + ". " + names.getOrDefault(e.getKey(), "?"), e.getKey().equals(me) ? "That's you" : "",
                        String.valueOf(e.getValue()));   // Pull #31: with their picture
            }
            sheet.open(ctx);
        }
    }

    /** /iadmin bountyreset */
    static final class Reset extends CommandBase {
        Reset() {
            super("bountyreset", "Post a fresh set of Sky Bounties now (this week's claims are cleared, renown is kept)");
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            String text;
            synchronized (Bounties.class) {
                rollIfNeeded(true);
                text = describe(state.current);
            }
            ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, PREFIX + "New bounties: " + (text.isEmpty() ? "none (no pool item exists on this server)" : text)));
        }
    }
}
