package com.skyislands.progress;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.entity.nameplate.Nameplate;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.protect.IslandProtection;
import com.skyislands.social.Lang;
import com.skyislands.ui.Sheet;
import com.skyislands.util.Names;

import javax.annotation.Nonnull;
import java.nio.file.Path;
import java.util.logging.Level;

/** Job 102: the donator keys on the server: a tag in the chat and a colored name. The rules are in {@link DonatorBook}. */
public final class Donators {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static volatile DonatorBook book;

    private Donators() {
    }

    public static void install(@Nonnull Path folder) {
        try {
            book = DonatorBook.load(folder.resolve("donators.json"));
        } catch (java.io.IOException e) {
            book = null;
            LOG.at(Level.SEVERE).withCause(e).log("[SkyIslands] donators.json can't be read. Nobody shows a key until it is repaired.");
        }
    }

    private static DonatorBook.Key key(PlayerRef p) {
        DonatorBook b = book;
        return b == null ? null : b.key(p.getUuid().toString());
    }

    /** In front of their chat lines, in the reader's language. */
    @Nonnull
    public static String tag(@Nonnull PlayerRef player, @Nonnull String lang) {
        DonatorBook.Key k = key(player);
        return k == null ? "" : Lang.FR.equals(lang) ? k.tagFrench : k.tag;
    }

    /** Their name in the color of their key. A Founder keeps the gold one. Also when they join. */
    public static void color(@Nonnull PlayerRef p) {
        DonatorBook.Key k = key(p);
        if (k != null && !Founders.is(p)) paint(p, k.color);
    }

    private static void paint(PlayerRef p, int color) {
        World w = p.getWorldUuid() == null ? null : Universe.get().getWorld(p.getWorldUuid());
        if (w == null) return;
        w.execute(() -> {
            Ref<EntityStore> ref = p.getReference();
            if (ref != null && ref.isValid()) ref.getStore().putComponent(ref, Nameplate.getComponentType(), Names.plate(p.getUsername(), color));
        });
    }

    /** /iadmin donator: the list. /iadmin donator <player> <brass|silver|gilded|none>: gives or takes a key. It takes no money. */
    public static final class Admin extends AbstractPlayerCommand {
        public Admin() {
            super("donator", "See who has a donator key, or give and take one");
            com.skyislands.moderation.CommandText.allowExtraWords(this);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef me, @Nonnull World world) {
            if (!IslandProtection.isAdmin(me)) return;
            DonatorBook b = book;
            Sheet s = new Sheet("Donator keys").sign(Sheet.Sign.STAR);
            if (b == null) {
                s.hint("donators.json can't be read. Repair it, then restart the server.").open(me);
                return;
            }
            String[] typed = com.skyislands.moderation.CommandText.rest(ctx, getName(), 0, "").strip().split("\\s+");
            String said = "A key is only for show: a tag and a colored name.";
            if (!typed[0].isEmpty()) {
                PlayerRef p = null;
                for (PlayerRef one : Universe.get().getPlayers()) if (one.getUsername().equalsIgnoreCase(typed[0])) p = one;
                DonatorBook.Key k = typed.length > 1 ? DonatorBook.Key.of(typed[1]) : null;
                boolean none = typed.length > 1 && typed[1].equalsIgnoreCase("none");
                if (p == null) said = "This player must be online.";
                else if (k == null && !none) said = "Which key? Type brass, silver, gilded or none after the name.";
                else {
                    DonatorBook.Answer a = none ? b.take(p.getUuid().toString()) : b.give(p.getUuid().toString(), p.getUsername(), k, System.currentTimeMillis());
                    said = switch (a) {
                        case DONE -> none ? "The key is gone." : "This player has the key now.";
                        case SAME -> "This player has this key already.";
                        case FULL -> "All 20 places are taken.";
                        case NOBODY -> "This player has no key.";
                        case NOT_SAVED -> "It could not be saved. Try again.";
                    };
                    if (a == DonatorBook.Answer.DONE) {
                        LOG.at(Level.INFO).log("[SkyIslands] " + me.getUsername() + " set the donator key of " + p.getUsername() + " to " + (none ? "none" : k.name()));
                        if (!Founders.is(p)) paint(p, none ? 0xFFFFFF : k.color);
                    }
                }
            }
            s.hint(said).fact(Sheet.Sign.STAR, "Places taken", b.all().size() + " / " + DonatorBook.PLACES).head("Donator keys");
            if (b.all().isEmpty()) s.line("Nobody yet.");
            for (DonatorBook.Donator d : b.all()) s.person(d.id(), d.name(), d.key().english, "");
            s.open(me);
        }
    }
}
