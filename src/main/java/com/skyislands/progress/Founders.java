package com.skyislands.progress;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.entity.nameplate.Nameplate;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.protect.IslandProtection;
import com.skyislands.social.Fr;
import com.skyislands.social.Lang;
import com.skyislands.social.SocialStore;
import com.skyislands.social.Tone;
import com.skyislands.ui.Sheet;
import com.skyislands.util.Names;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;

/** DRAFT 18 (Sam, job 83): Founders on the server: counts active minutes, gives the free places, and adds what a Founder gets. The rules are in {@link FounderBook}. */
public final class Founders {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final ActiveTime TIME = new ActiveTime();
    /** Null when founders.json can't be read: then nobody new becomes a Founder and nothing is overwritten. */
    private static volatile FounderBook book;

    private Founders() {
    }

    public static void install(@Nonnull Path folder) {
        try {
            book = FounderBook.load(folder.resolve("founders.json"));
        } catch (java.io.IOException e) {
            book = null;
            LOG.at(Level.SEVERE).withCause(e).log("[SkyIslands] founders.json can't be read. Nobody new becomes a Founder until it is repaired.");
        }
    }

    public static boolean is(@Nonnull PlayerRef player) {
        FounderBook b = book;
        return b != null && b.is(player.getUuid().toString());
    }

    public static int moreWidth(@Nonnull PlayerRef player) {
        return is(player) ? FounderBook.MORE_WIDTH : 0;
    }

    public static int moreIslands(@Nonnull PlayerRef player) {
        return is(player) ? FounderBook.MORE_ISLANDS : 0;
    }

    public static int moreStalls(@Nonnull PlayerRef player) {
        return is(player) ? FounderBook.MORE_STALLS : 0;
    }

    /** In front of their chat lines, in the reader's language. */
    @Nonnull
    public static String tag(@Nonnull PlayerRef player, @Nonnull String lang) {
        return !is(player) ? "" : Lang.FR.equals(lang) ? "[FONDATEUR] " : "[FOUNDER] ";
    }

    /** Chat, a block or a menu. */
    public static void acted(@Nonnull UUID player) {
        TIME.acted(player);
    }

    /** Every 2 seconds, with everybody online. */
    public static void tick(@Nonnull List<PlayerRef> online) {
        Set<UUID> here = new HashSet<>();
        for (PlayerRef p : online) {
            here.add(p.getUuid());
            try {
                Vector3d at = p.getTransform().getPosition();
                if (TIME.look(p.getUuid(), System.currentTimeMillis(), at.x, at.y, at.z, Math.toDegrees(p.getHeadRotation().yaw()))) minute(p);
            } catch (RuntimeException e) {
                // between two worlds: the next look has it
            }
        }
        for (UUID id : TIME.watched()) if (!here.contains(id)) TIME.left(id);
    }

    private static void minute(PlayerRef p) {
        SocialStore.PlayerData d = SocialStore.player(p.getUuid().toString());
        d.activeMinutes++;   // saved with the play time, once a minute
        FounderBook b = book;
        if (b == null || d.activeMinutes < FounderBook.MINUTES || b.earn(p.getUuid().toString(), p.getUsername(), d.activeMinutes, System.currentTimeMillis()) != FounderBook.Answer.DONE) return;
        welcome(p);
    }

    private static void welcome(PlayerRef p) {
        p.sendMessage(Fr.raw(p, SocialStore.PREFIX + "You are a Founder now. Thank you for your first hours here! Type /i founder to see what you get.").color(Tone.NEWS.hex));
        gold(p);
    }

    /** Their name in gold over their head. Also when they join. */
    public static void gold(@Nonnull PlayerRef p) {
        if (!is(p) || p.getWorldUuid() == null) return;
        World w = Universe.get().getWorld(p.getWorldUuid());
        if (w == null) return;
        w.execute(() -> {
            Ref<EntityStore> ref = p.getReference();
            if (ref != null && ref.isValid()) ref.getStore().putComponent(ref, Nameplate.getComponentType(), Names.plate(p.getUsername(), Names.GOLD));
        });
    }

    /** /i founder: how far this player is, and what a Founder gets. */
    public static final class Command extends AbstractPlayerCommand {
        public Command() {
            super("founder", "What a Founder gets, and how to become one");
            setPermissionGroup(GameMode.Adventure);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef me, @Nonnull World world) {
            FounderBook b = book;
            int minutes = SocialStore.player(me.getUuid().toString()).activeMinutes, left = b == null ? 0 : b.freeLeft();
            Sheet s = new Sheet("Founder").sign(Sheet.Sign.STAR);
            if (is(me)) s.hint("You are a Founder. Thank you!");
            else {
                s.hint(left > 0 ? "The first 50 players with 20 active hours get it free." : "The 50 free places are gone.");
                if (left > 0) {
                    s.fact(Sheet.Sign.CHECK, "Your active hours", String.format(java.util.Locale.ROOT, "%d:%02d / 20:00", minutes / 60, minutes % 60)).progress(Math.min(minutes, FounderBook.MINUTES), FounderBook.MINUTES);
                    s.fact(Sheet.Sign.STAR, "Free places left", left + " / " + FounderBook.FREE);
                    s.line("A minute counts when you play in it: walk, fly, build, chat or use a menu.");
                    s.line("Standing still or flying straight ahead does not count.");
                }
            }
            s.head("What a Founder gets");
            s.line("Your name in gold, and the Founder tag in the chat.");
            s.line("Soon: a Founder lantern and a Founder sign for your island.");
            if (FounderBook.MORE_WIDTH > 0) s.fact(Sheet.Sign.HOME, "Wider islands", "+" + FounderBook.MORE_WIDTH + ", up to " + (com.skyislands.grid.SkyGrid.MAX_NEW_ISLAND_WIDTH + FounderBook.MORE_WIDTH));
            s.fact(Sheet.Sign.HOME, "More islands", "+" + FounderBook.MORE_ISLANDS);
            s.fact(Sheet.Sign.MARKET, "More market stalls", "+" + FounderBook.MORE_STALLS);
            s.open(me);
        }
    }

    /** /iadmin founder: the list. /iadmin founder <player>: one who paid, once the free places are gone. It takes no money. */
    public static final class Admin extends AbstractPlayerCommand {
        public Admin() {
            super("founder", "See the Founders, or add a player who paid");
            com.skyislands.moderation.CommandText.allowExtraWords(this);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef me, @Nonnull World world) {
            if (!IslandProtection.isAdmin(me)) return;
            FounderBook b = book;
            String who = com.skyislands.moderation.CommandText.rest(ctx, getName(), 0, "").strip();
            Sheet s = new Sheet("Founders").sign(Sheet.Sign.STAR);
            if (b == null) {
                s.hint("founders.json can't be read. Repair it, then restart the server.").open(me);
                return;
            }
            String said = "The first 50 players with 20 active hours get it free.";
            if (!who.isEmpty()) {
                PlayerRef p = null;
                for (PlayerRef one : Universe.get().getPlayers()) if (one.getUsername().equalsIgnoreCase(who)) p = one;
                if (p == null) said = "This player must be online.";
                else said = switch (b.bought(p.getUuid().toString(), p.getUsername(), System.currentTimeMillis())) {
                    case DONE -> {
                        LOG.at(Level.INFO).log("[SkyIslands] " + me.getUsername() + " made " + who + " a Founder (bought).");
                        welcome(p);
                        yield "This player is a Founder now.";
                    }
                    case ALREADY -> "This player is a Founder already.";
                    case FREE_PLACES_LEFT -> "Not yet: the 50 free places must be gone first.";
                    default -> "It could not be saved. Try again.";
                };
            }
            s.hint(said).fact(Sheet.Sign.STAR, "Free places left", b.freeLeft() + " / " + FounderBook.FREE).head("Founders");
            if (b.all().isEmpty()) s.line("Nobody yet.");
            for (FounderBook.Founder f : b.all()) s.person(f.id(), f.name(), f.free() ? "Free place" : "Bought", "");
            s.open(me);
        }
    }
}
