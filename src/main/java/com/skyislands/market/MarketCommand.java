package com.skyislands.market;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.OptionalArg;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import javax.annotation.Nonnull;
import java.util.List;
import java.util.Locale;

/**
 * /market claim | unclaim | where | list | chest | stock | price | unprice | shop | npc | earnings, and the
 * admin part (/iadmin market status | release | reload) via {@link #adminCommand()}.
 */
public final class MarketCommand extends AbstractCommandCollection {

    public MarketCommand() {
        super("market", "Player market stalls at the Sky Market");
        setPermissionGroup(GameMode.Adventure);
        addSubCommand(new Claim());
        addSubCommand(new Unclaim());
        addSubCommand(new Where());
        addSubCommand(new ListCmd());
        addSubCommand(new Chest());
        addSubCommand(new Stock());
        addSubCommand(new Price());
        addSubCommand(new Unprice());
        addSubCommand(new Shop());
        addSubCommand(new Npc());
        addSubCommand(new Earnings());
        addSubCommand(new Help());   // Pull #21
        addSubCommand(new Eggs());   // Pull #38
        addSubCommand(new Shops());   // job 98
    }

    /** For /iadmin: market status | release <stall number> | reload. */
    @Nonnull
    public static CommandBase adminCommand() {
        return new Admin();
    }

    static void say(CommandContext ctx, String text) {
        ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, MarketService.PREFIX + text));
    }

    static void sayAll(CommandContext ctx, List<String> lines) {
        for (int i = 0; i < lines.size(); i++) {
            ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, i == 0 ? MarketService.PREFIX + lines.get(i) : lines.get(i)));
        }
    }

    /** Base: players only; world-thread work happens in run(). */
    abstract static class Sub extends AbstractPlayerCommand {
        Sub(String name, String description) {
            super(name, description);
            setPermissionGroup(GameMode.Adventure);
        }
    }

    /** Pull #21: the guide, three short pages. */
    static final class Help extends Sub {
        Help() {
            super("help", "How to rent a stall, sell and buy / Louer un kiosque, vendre et acheter");
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            MarketGuidePage.open(player, ref, store, -1);
        }
    }

    /** Pull #38: the egg shop. */
    static final class Eggs extends Sub {
        Eggs() {
            super("eggs", "Buy animal eggs for your island / Acheter des œufs d'animaux");
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            EggShopPage.open(player, ref, store);
        }
    }

    /** Job 98: the ten shops. */
    static final class Shops extends Sub {
        Shops() {
            super("shops", "The ten shops: what they sell and buy / Les dix boutiques : ce qu'elles vendent et achètent");
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            ShopsPage.open(player, ref, store);
        }
    }

    static final class Claim extends Sub {
        Claim() {
            super("claim", "Claim the nearest free market stall (12 x 12, only you build there)");
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            say(ctx, MarketService.claim(player, world));
        }
    }

    static final class Unclaim extends Sub {
        Unclaim() {
            super("unclaim", "Give up your market stall (empty its chest first)");
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            say(ctx, MarketService.unclaim(player, world));
        }
    }

    static final class Where extends Sub {
        Where() {
            super("where", "Where your market stall is");
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            sayAll(ctx, MarketService.whereText(player));
        }
    }

    static final class ListCmd extends Sub {
        ListCmd() {
            super("list", "Every claimed stall at the Sky Market");
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            StallGrid g = MarketService.ensureGrid();
            if (g == null) {
                say(ctx, "The " + MarketService.ISLAND + " isn't ready yet. Try again in a minute.");
                return;
            }
            StallsPage.open(player, ref, store);   // Pull #31: every stall as a small stall
        }
    }

    static final class Chest extends Sub {
        Chest() {
            super("chest", "Use the chest next to you (in your stall) as your stall chest");
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            say(ctx, MarketService.setChest(player, world));
        }
    }

    static final class Stock extends Sub {
        Stock() {
            super("stock", "What's in your stall chest and its prices");
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            sayAll(ctx, MarketService.stockText(player, world));
        }
    }

    static final class Price extends Sub {
        private final RequiredArg<String> item;
        private final RequiredArg<Integer> price;

        Price() {
            super("price", "Sell an item at your stall: /market price <number from /market stock, or item id> <price each>");
            item = withRequiredArg("item", "A number from /market stock, or the item's id", ArgTypes.STRING);
            price = withRequiredArg("price", "Price per item", ArgTypes.INTEGER);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            say(ctx, MarketService.setPrice(player, world, ctx.get(item), ctx.get(price)));
        }
    }

    static final class Unprice extends Sub {
        private final RequiredArg<String> item;

        Unprice() {
            super("unprice", "Stop selling an item at your stall");
            item = withRequiredArg("item", "A number from /market stock, or the item's id", ArgTypes.STRING);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            say(ctx, MarketService.removePrice(player, world, ctx.get(item)));
        }
    }

    static final class Shop extends Sub {
        Shop() {
            super("shop", "Browse a stall: the one you stand at, or /market shop <number>");
            com.skyislands.command.MultiWord.addTo(this, "Browse a stall by its number (see /market list)", "number", 1,
                    (ctx, store, ref, player, world, text) -> shop(ctx, player, world, text));
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            shop(ctx, player, world, "");
        }

        /** {@code number}: a stall's number, or "" for the one the player stands at. */
        private static void shop(CommandContext ctx, PlayerRef player, World world, String number) {
            StallGrid g = MarketService.ensureGrid();
            if (g == null) {
                say(ctx, "The " + MarketService.ISLAND + " isn't ready yet. Try again in a minute.");
                return;
            }
            int idx;
            if (!number.isEmpty()) {
                idx = com.skyislands.command.MultiWord.number(number) - 1;
                if (idx < 0 || idx >= g.count()) {
                    say(ctx, "Stall numbers go from 1 to " + g.count() + ".");
                    return;
                }
            } else {
                idx = MarketService.stallNear(player);
                if (idx < 0) {
                    say(ctx, "Stand at a stall at the " + MarketService.ISLAND + ", or use /market shop <number> (see /market list).");
                    return;
                }
            }
            MarketShopPage.open(player, world, idx);
        }
    }

    static final class Npc extends Sub {
        Npc() {
            super("npc", "Your stall keeper stands where you stand (in your stall)");
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            say(ctx, MarketService.setNpcSpot(player));
        }
    }

    static final class Earnings extends Sub {
        Earnings() {
            super("earnings", "Money your stall made while you were away");
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            say(ctx, MarketService.earnings(player));
        }
    }

    /** /iadmin market release <stall number> */
    static final class AdminNumber extends CommandBase {
        private final RequiredArg<String> action;
        private final RequiredArg<Integer> number;

        AdminNumber() {
            super("Take a stall back from its owner: release <stall number>");
            action = withRequiredArg("action", "release", ArgTypes.STRING);
            number = withRequiredArg("number", "Stall number", ArgTypes.INTEGER);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            if (com.skyislands.command.FrenchCommands.word(ctx.get(action)).trim().equalsIgnoreCase("release")) say(ctx, MarketService.release(ctx.get(number)));
            else say(ctx, "Usage: /iadmin market release <stall number>");
        }
    }

    /** /iadmin market <status|release|reload> [stall number] */
    static final class Admin extends CommandBase {
        private final RequiredArg<String> action;
        private final OptionalArg<Integer> number;

        Admin() {
            super("market", "Player market: status | release <stall number> | reload (market-config.json)");
            action = withRequiredArg("action", "status, release or reload", ArgTypes.STRING);
            number = withOptionalArg("number", "Stall number for release", ArgTypes.INTEGER);
            addUsageVariant(new AdminNumber());   // "release 3" without --number=
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            String a = com.skyislands.command.FrenchCommands.word(ctx.get(action)).trim().toLowerCase(Locale.ROOT);
            switch (a) {
                case "release" -> {
                    if (!ctx.provided(number)) {
                        say(ctx, "Usage: /iadmin market release <stall number>");
                        return;
                    }
                    say(ctx, MarketService.release(ctx.get(number)));
                }
                case "reload" -> {
                    MarketService.reload();
                    say(ctx, "market-config.json reloaded. Currency: " + MarketService.currency().id()
                            + (MarketService.currency().enabled() ? " (buying on)." : " (buying off)."));
                }
                default -> sayAll(ctx, MarketService.status());
            }
        }
    }
}
