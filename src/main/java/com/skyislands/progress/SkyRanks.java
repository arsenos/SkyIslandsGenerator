package com.skyislands.progress;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.protocol.GameMode;
import com.skyislands.grid.Tiers;
import com.skyislands.social.Fr;
import com.skyislands.social.Lang;
import com.skyislands.social.Notice;
import com.skyislands.social.SocialConfig;
import com.skyislands.social.SocialStore;
import com.skyislands.social.Tone;
import com.skyislands.ui.Sheet;
import com.skyislands.util.Bursts;

import javax.annotation.Nonnull;
import java.util.List;
import java.util.logging.Level;

/**
 * The ten ranks a player earns by playing (Pull #62; the numbers are in {@link RankRules}). A rank never goes down, opens bigger islands through the level it
 * stands for, and can't be bought. An admin can still give a higher level with /iadmin tier. Not the staff's ranks: those are in social/Ranks.
 */
public final class SkyRanks {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    public static final String MARKET = "market", SURVIVAL = "survival";

    private SkyRanks() {
    }

    /** The market and the survival world count as one island each, once. */
    public static void saw(@Nonnull PlayerRef player, @Nonnull String place) {
        if (SocialStore.player(player.getUuid().toString()).rankPlaces.add(place)) SocialStore.savePlayers();
    }

    private static RankRules.Player count(SocialStore.PlayerData d) {
        int islands = d.visitedIslands.size() + d.rankPlaces.size();   // never their own islands, never the lobby (social/Visits)
        return new RankRules.Player(d.playedMillis, islands, RankRules.fame(islands, d.votesReceived), d.achievements.size(), d.checklistDone);
    }

    /** Once a minute, and when they open the page. The very first time they get what they earned before, and only they hear of it. */
    public static void check(@Nonnull PlayerRef player) {
        if (!SocialConfig.get().ranks) return;
        SocialStore.PlayerData d = SocialStore.player(player.getUuid().toString());
        boolean first = d.rank == null;
        int before = first ? 0 : d.rank, now = RankRules.rank(count(d), before);
        if (!first && now == before) return;
        d.rank = now;
        SocialStore.savePlayers();
        if (now == before) return;
        RankRules.Rank r = RankRules.ALL.get(now);
        LOG.at(Level.INFO).log("[SkyIslands] " + player.getUsername() + " reached the rank " + r.en());
        Notice.TROPHY.show(player, Fr.text(player, "Your new rank: " + name(r, Lang.FR.equals(Lang.of(player)))), Fr.text(player, "Type /i rank to see what it gives you."));
        Bursts.on(player, Bursts.GOLD);
        chime(player);
        if (first) return;
        for (PlayerRef other : List.copyOf(Universe.get().getPlayers())) {
            if (!other.getUuid().equals(player.getUuid())) other.sendMessage(Fr.raw(other, SocialStore.PREFIX + player.getUsername() + " has a new rank: " + name(r, Lang.FR.equals(Lang.of(other)))).color(Tone.TEXT.hex));
        }
    }

    private static void chime(PlayerRef player) {
        try {
            int i = SoundEvent.getAssetMap().getIndexOrDefault(SocialConfig.get().psstSound, -1);
            if (i >= 0) SoundUtil.playSoundEvent2dToPlayer(player, i, SoundCategory.UI, 1f, 1f);
        } catch (RuntimeException | LinkageError e) {
            // no sound
        }
    }

    /** The level that counts: the one an admin gave, or the one of their rank when that is higher. */
    @Nonnull
    public static Tiers.Tier level(@Nonnull PlayerRef player, @Nonnull Tiers.Tier given) {
        SocialStore.PlayerData d = SocialConfig.get().ranks ? SocialStore.playerIfKnown(player.getUuid().toString()) : null;
        if (d == null || d.rank == null) return given;
        Tiers.Tier t = Tiers.byName(RankRules.tier(d.rank, given.name(), Tiers.all().stream().map(Tiers.Tier::name).toList()));
        return t == null ? given : t;
    }

    /** Their rank's name in the reader's language, or "" when the ranks are off. */
    @Nonnull
    public static String name(@Nonnull SocialStore.PlayerData d, boolean french) {
        if (!SocialConfig.get().ranks) return "";
        return name(RankRules.ALL.get(d.rank == null ? 0 : d.rank), french);
    }

    private static String name(RankRules.Rank r, boolean french) {
        return french ? r.fr() : r.en();
    }

    /** /i rank */
    public static final class Command extends AbstractPlayerCommand {
        public Command() {
            super("rank", "Your rank, and what the next one asks");
            setPermissionGroup(GameMode.Adventure);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef me, @Nonnull World world) {
            Sheet s = new Sheet("My rank").sign(Sheet.Sign.TROPHY);
            if (!SocialConfig.get().ranks) {
                s.empty(Sheet.Sign.TROPHY, "The ranks are off right now.").open(me);
                return;
            }
            check(me);
            SocialStore.PlayerData d = SocialStore.player(me.getUuid().toString());
            boolean fr = Lang.FR.equals(Lang.of(me));
            int at = d.rank == null ? 0 : d.rank, last = RankRules.ALL.size() - 1;
            RankRules.Player p = count(d);
            s.progress(at + 1, last + 1).hint(at == last ? "You have the highest rank there is. Thank you for playing with us!" : "You earn ranks by playing. Nobody can buy one, and you never lose yours.");
            s.fact(Sheet.Sign.TROPHY, "Your rank", name(RankRules.ALL.get(at), fr));
            if (at < last) {
                RankRules.Rank n = RankRules.ALL.get(at + 1);
                s.head("For the next rank");
                s.fact(Sheet.Sign.STAR, "Next rank", name(n, fr));
                if (!p.firstSteps()) s.fact(Sheet.Sign.CHECK, "Finish your first steps", "Not yet");
                if (n.hours() > 0) s.fact(Sheet.Sign.LOG, "Hours of play", p.playedMillis() / 3_600_000L + " / " + n.hours());
                if (n.islands() > 0) s.fact(Sheet.Sign.MAP, "Islands you visited", p.islandsVisited() + " / " + n.islands());
                if (n.titles() > 0) s.fact(Sheet.Sign.CHECK, "Titles you earned", p.titles() + " / " + n.titles());
                if (n.fame() > 0) {
                    s.fact(Sheet.Sign.STAR, "Fame", p.fame() + " / " + n.fame());
                    s.line("Fame: one for each island you visited and each vote your islands got.");
                }
            }
            Tiers.Tier t = Tiers.tierFor(me);
            s.head("What you can have now");
            s.fact(Sheet.Sign.HOME, "Widest island", String.valueOf(com.skyislands.IslandService.maxWidthFor(me)));
            s.fact(Sheet.Sign.HOME, "How many islands", String.valueOf(t.maxIslands() + Founders.moreIslands(me)));
            s.fact(Sheet.Sign.MARKET, "Market stalls", String.valueOf(t.maxStalls() + Founders.moreStalls(me)));
            s.head("The ten ranks");
            for (int i = 0; i <= last; i++) {
                RankRules.Rank r = RankRules.ALL.get(i);
                s.line(i == at ? Sheet.Gem.GOLD : i < at ? Sheet.Gem.TEAL : Sheet.Gem.OFF, name(r, fr), r.hours() == 0 ? "" : r.hours() + " h");
            }
            s.go("First steps", "checklist").open(me);
        }
    }
}
