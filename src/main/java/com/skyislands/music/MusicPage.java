package com.skyislands.music;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.grid.IslandPlot;
import com.skyislands.grid.IslandRegistry;
import com.skyislands.grid.IslandRegistryHolder;
import com.skyislands.grid.Realms;
import com.skyislands.hub.Spots;
import com.skyislands.protect.IslandProtection;
import com.skyislands.social.Chat;
import com.skyislands.social.Fr;
import com.skyislands.social.Visits;
import com.skyislands.ui.OpenPages;
import com.skyislands.ui.Wanted;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.List;
import java.util.Objects;

/**
 * /i music (Pull #39). Pull #57 (Sam): "My island's music": the first song and the playlist of the player's island, for everybody on it. Pull #59 (Sam): that is
 * all /i music and the menu's Island music open. What the player hears elsewhere opens from My settings: our songs and Hytale's in one menu, side by side ({@link #songs}, draft 16). World thread.
 */
public final class MusicPage extends InteractiveCustomUIPage<MusicPage.Data> {

    private static final String UI = "Pages/SkyIslands/";

    public static final class Data {
        static final String KEY_ACTION = "Action", KEY_NUM = "@Num";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .append(new KeyedCodec<>(KEY_NUM, Codec.FLOAT), (d, v) -> d.num = v, d -> d.num).add()
                .build();
        /** "first:<song>:on", "play:<song>", "song:<song>:on", "else:<song>:on", "allon:ISLES:on", "allelse:ISLES:on", "side:HYTALE:off", "mute:me:on", "slide" or "slid". */
        String action;
        /** Where the volume slider stands, 0 to 1. */
        Float num;

        public Data() {
        }
    }

    private final PlayerRef player;
    /** Whose music this menu sets: an island's, or null for the player's own ears. */
    private final IslandPlot plot;
    private final List<String> isles, hytale;
    /** The answer to the last press, in the player's language, or "". */
    private String said = "";
    /** The song that had the gear at the last look, or null. */
    private String shown;
    /** A press is being answered: that answer shows the song too. */
    private boolean answering;

    private MusicPage(PlayerRef player, @Nullable IslandPlot plot) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.player = player;
        this.plot = plot;
        this.isles = plot == null ? IslandMusic.songs(MusicChoice.Side.ISLES) : IslandMusic.songs(plot, MusicChoice.Side.ISLES);
        this.hytale = IslandMusic.songs(MusicChoice.Side.HYTALE);
    }

    /** From My settings: every song this player can hear, ours on the left and Hytale's on the right. */
    public static void songs(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        OpenPages.show(store, ref, new MusicPage(player, null));
    }

    /** The music of this island (the lobby or the market, from an admin's list of islands). Nothing when they may not set it. */
    public static void island(@Nonnull PlayerRef player, @Nonnull IslandPlot plot, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        MusicPage page = new MusicPage(player, plot);
        if (page.may()) OpenPages.show(store, ref, page);
    }

    /** They have an island whose music they may set: the menu shows its Island music key. */
    public static boolean hasIsland(@Nonnull PlayerRef player) {
        return mine(player) != null;
    }

    private String t(String english) {
        return Fr.text(player, english);
    }

    /** The island whose music this player may set: the one they stand on when it's theirs (or a server island, for an admin), else their first one, else null. */
    @Nullable
    private static IslandPlot mine(PlayerRef player) {
        IslandPlot under = Chat.islandUnder(player);
        if (under != null && (owns(player, under) || server(under) && IslandProtection.isAdmin(player))) return under;
        IslandRegistry islands = IslandRegistryHolder.get();
        if (islands != null) for (IslandPlot p : islands.findAllByOwner(player.getUuid().toString())) {
            if (p.built() && Realms.current(p) && !IslandRegistry.DELETING.contains(p.id())) return p;
        }
        return null;
    }

    private static boolean owns(PlayerRef player, IslandPlot plot) {
        return !plot.isStarter() && plot.ownerUuid().equals(player.getUuid().toString());
    }

    /** Asked at every press: an island can be deleted, or a rank taken away, while the menu is open. */
    private boolean may() {
        IslandRegistry islands = IslandRegistryHolder.get();
        return plot != null && islands != null && islands.findById(plot.id()).isPresent() && !IslandRegistry.DELETING.contains(plot.id())
                && (owns(player, plot) || server(plot) && IslandProtection.isAdmin(player));
    }

    /** The lobby and the market. */
    private static boolean server(IslandPlot plot) {
        return plot.isStarter() || Spots.isOn(Spots.Kind.LOBBY, plot) || Spots.isOn(Spots.Kind.MARKET, plot);
    }

    /** They stand on the island this menu is about. */
    private boolean there() {
        IslandPlot under = Chat.islandUnder(player);
        return plot != null && under != null && under.id().equals(plot.id());
    }

    private static void bind(UIEventBuilder events, String key, String action) {
        events.addEventBinding(CustomUIEventBindingType.Activating, key, new EventData().append(Data.KEY_ACTION, action), false);
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store) {
        said = "";
        cmd.append(UI + (plot == null ? "MusicPage.ui" : "IslandMusicPage.ui"));
        cmd.set("#PageTitle.Text", t(plot == null ? "Music" : server(plot) ? "This island's music" : "My island's music"));
        OpenPages.keys(cmd, events, player);
        // every key once: a key says what it wants, so a press that counts twice does no harm (Pulls #46 and #47)
        if (plot == null) {
            Fr.ui(cmd, player, "#VolumeLabel.Text", "Volume", "#Mute.Text", "MUTE", "#Muted.Text", "MUTED", "#IslesTitle.Text", "MUSIC OF THE ISLES", "#HytaleTitle.Text", "HYTALE MUSIC");
            Fr.ui(cmd, player, "#IslesActiveHead.Text", "ACTIVE", "#IslesElseHead.Text", "ELSEWHERE", "#HytaleActiveHead.Text", "ACTIVE", "#HytaleElseHead.Text", "ELSEWHERE");
            for (String s : List.of("Isles", "Hytale")) {
                Fr.ui(cmd, player, "#" + s + "ActiveOn.Text", "ALL ON", "#" + s + "ActiveOff.Text", "ALL OFF", "#" + s + "ElseOn.Text", "ALL ON", "#" + s + "ElseOff.Text", "ALL OFF");
                String side = s.toUpperCase(java.util.Locale.ROOT);
                bind(events, "#" + s + "ActiveOn", Wanted.key("allon", side, false));
                bind(events, "#" + s + "ActiveOff", Wanted.key("allon", side, true));
                bind(events, "#" + s + "ElseOn", Wanted.key("allelse", side, false));
                bind(events, "#" + s + "ElseOff", Wanted.key("allelse", side, true));
            }
            bind(events, "#Mute", Wanted.key("mute", "me", false));
            bind(events, "#Muted", Wanted.key("mute", "me", true));
            slider(events, "#Volume", Data.KEY_ACTION, Data.KEY_NUM);
            cmd.set("#Volume.Value", Loudness.slider(IslandMusic.level(player)));
            rows(cmd, events, "#Isles", isles);
            rows(cmd, events, "#Hytale", hytale);
            fill(cmd);
            return;
        }
        Fr.ui(cmd, player, "#IslesTitle.Text", "The Isles Music", "#HytaleTitle.Text", "Hytale Music", "#IslesOn.Text", "Enabled", "#IslesOff.Text", "Disabled",
                "#HytaleOn.Text", "Enabled", "#HytaleOff.Text", "Disabled");
        bind(events, "#IslesOn", Wanted.key("side", "ISLES", true));
        bind(events, "#IslesOff", Wanted.key("side", "ISLES", false));
        bind(events, "#HytaleOn", Wanted.key("side", "HYTALE", true));
        bind(events, "#HytaleOff", Wanted.key("side", "HYTALE", false));
        rows(cmd, events, "#Isles", isles);
        rows(cmd, events, "#Hytale", hytale);
        fill(cmd);
    }

    /**
     * The volume slider, here and in My settings: "slide" while it moves, "slid" when the mouse is let go. A page answers only "slid" with an update: the server
     * drops whatever comes while an update is on its way, and then the last step would be lost.
     */
    public static void slider(@Nonnull UIEventBuilder events, @Nonnull String id, @Nonnull String action, @Nonnull String num) {
        events.addEventBinding(CustomUIEventBindingType.ValueChanged, id, new EventData().append(action, "slide").append(num, id + ".Value"), false);
        events.addEventBinding(CustomUIEventBindingType.MouseButtonReleased, id, new EventData().append(action, "slid").append(num, id + ".Value"), false);
    }

    private void rows(UICommandBuilder cmd, UIEventBuilder events, String list, List<String> songs) {
        String play = t("PLAY"), make = t("Play first"), first = t("First song"), on = t(plot == null ? "YES" : "On"), off = t(plot == null ? "NO" : "Off");
        for (int i = 0; i < songs.size(); i++) {
            String row = list + "[" + i + "]", song = songs.get(i);
            cmd.append(list, UI + (plot == null ? "MusicSongRow.ui" : "IslandSongRow.ui"));
            cmd.set(row + " #Name.Text", String.valueOf(IslandMusic.nameOf(song)));
            cmd.set(row + " #On.Text", on);
            cmd.set(row + " #Off.Text", off);
            if (plot == null) {
                cmd.set(row + " #Play.Text", play);
                bind(events, row + " #Play", "play:" + song);
                cmd.set(row + " #ElseOn.Text", on);
                cmd.set(row + " #ElseOff.Text", off);
                bind(events, row + " #ElseOn", Wanted.key("else", song, true));
                bind(events, row + " #ElseOff", Wanted.key("else", song, false));
            } else {
                cmd.set(row + " #Make.Text", make);
                cmd.set(row + " #First.Text", first);
                bind(events, row + " #Make", Wanted.key("first", song, false));
                bind(events, row + " #First", Wanted.key("first", song, true));
            }
            bind(events, row + " #On", Wanted.key("song", song, true));
            bind(events, row + " #Off", Wanted.key("song", song, false));
        }
    }

    /** World thread, when this player's song changes (Pull #60, Sam): an open music menu moves its gear along. Nothing with another menu open. */
    static void changed(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        Player p = store.getComponent(ref, Player.getComponentType());
        if (p == null || !(p.getPageManager().getCustomPage() instanceof MusicPage page) || page.answering) return;
        String heard = IslandMusic.heard(player);
        if (Objects.equals(heard, page.shown)) return;
        if (heard != null) page.said = "";   // "It starts in a few seconds" has come true; in a pause the answer stays
        UICommandBuilder cmd = new UICommandBuilder();
        page.fill(cmd);
        page.sendUpdate(cmd, false);
    }

    /** How everything is now. No bindings here. */
    private void fill(UICommandBuilder cmd) {
        boolean muted = IslandMusic.muted(player);
        MusicChoice c = plot == null ? IslandMusic.choice(player) : IslandMusic.playlist(plot);
        String heard = IslandMusic.heard(player), name = heard == null ? null : IslandMusic.nameOf(heard);
        shown = heard;
        String now = name == null ? t("Quiet for a moment, then the next song") : t("Now playing:") + " " + name;
        if (plot != null && !there()) now = t("These are the settings of:") + " " + Visits.labelOr(plot, t("Your first island"));
        cmd.set("#Now.Text", said.isEmpty() ? now : said);
        cmd.set("#Hint.Text", t(muted ? "All music is muted for you. Other players still hear it."
                : plot == null ? "What you hear while you play. Only for your ears." : "First song: everyone who visits your island hears it once, when they arrive."));
        cmd.set("#Hint2.Text", t(plot == null ? "Elsewhere: the song takes turns away from islands. On an island you hear what its owner picked."
                : "Playlist: the songs that are On follow in random order, with a pause in between."));
        if (plot == null) {
            show(cmd, "#Muted", "#Mute", muted);
            cmd.set("#VolumeText.Text", IslandMusic.level(player) + "%");
            songs(cmd, "#Isles", isles, MusicChoice.Side.ISLES, c, heard);
            songs(cmd, "#Hytale", hytale, MusicChoice.Side.HYTALE, c, heard);
            show(cmd, "#IslesActiveOn", "#IslesActiveOff", c.nextOn(MusicChoice.Side.ISLES, isles));
            show(cmd, "#HytaleActiveOn", "#HytaleActiveOff", c.nextOn(MusicChoice.Side.HYTALE, hytale));
            show(cmd, "#IslesElseOn", "#IslesElseOff", c.nextElsewhere(isles));
            show(cmd, "#HytaleElseOn", "#HytaleElseOff", c.nextElsewhere(hytale));
            return;
        }
        show(cmd, "#IslesOn", "#IslesOff", c.on(MusicChoice.Side.ISLES));
        show(cmd, "#HytaleOn", "#HytaleOff", c.on(MusicChoice.Side.HYTALE));
        songs(cmd, "#Isles", isles, MusicChoice.Side.ISLES, c, heard);
        songs(cmd, "#Hytale", hytale, MusicChoice.Side.HYTALE, c, heard);
    }

    private void songs(UICommandBuilder cmd, String list, List<String> songs, MusicChoice.Side side, MusicChoice c, @Nullable String heard) {
        String first = plot == null ? "" : IslandMusic.songOf(plot);
        for (int i = 0; i < songs.size(); i++) {
            String row = list + "[" + i + "] ";
            show(cmd, row + "#On", row + "#Off", c.on(side, songs.get(i)));
            if (plot == null) show(cmd, row + "#ElseOn", row + "#ElseOff", c.elsewhere(songs.get(i)));
            if (plot != null) show(cmd, row + "#First", row + "#Make", songs.get(i).equals(first));
            boolean now = songs.get(i).equals(heard) && (plot == null || there());
            cmd.set(row + "#Now.Visible", now);
            cmd.set(row + "#Gear.Visible", now);
        }
    }

    private static void show(UICommandBuilder cmd, String yes, String no, boolean on) {
        cmd.set(yes + ".Visible", on);
        cmd.set(no + ".Visible", !on);
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String a = data.action == null ? "" : data.action;
        if (OpenPages.nav(player, this, a)) return;
        if (plot != null && !may()) return;
        said = "";
        answering = true;
        try {
            if (!press(a, data, store.getExternalData().getWorld())) return;
        } finally {
            answering = false;
        }
        UICommandBuilder cmd = new UICommandBuilder();
        fill(cmd);
        sendUpdate(cmd, false);
    }

    /** Does what a key says. False = nothing to show. */
    private boolean press(String a, Data data, World w) {
        if (a.equals("slide") || a.equals("slid")) {
            if (data.num != null) IslandMusic.loud(player, Loudness.slid(data.num), a.equals("slid"));
            if (a.equals("slide")) return false;
        } else if (plot == null && a.startsWith("play:")) {
            IslandMusic.playNow(player, w, a.substring("play:".length()));   // muted: the line on top says so
        } else if (plot == null && Wanted.read("else", a) instanceof Wanted s) {
            IslandMusic.elsewhere(player, w, s.what(), s.on());
        } else if (plot == null && Wanted.read("allon", a) instanceof Wanted s) {
            IslandMusic.all(player, w, s.what().equals("HYTALE") ? MusicChoice.Side.HYTALE : MusicChoice.Side.ISLES, false, s.on());
        } else if (plot == null && Wanted.read("allelse", a) instanceof Wanted s) {
            IslandMusic.all(player, w, s.what().equals("HYTALE") ? MusicChoice.Side.HYTALE : MusicChoice.Side.ISLES, true, s.on());
        } else if (Wanted.read("song", a) instanceof Wanted s) {
            MusicChoice.Side side = IslandMusic.side(s.what());
            if (side == null) return false;
            if (plot == null) IslandMusic.song(player, w, s.what(), s.on());
            else IslandMusic.playlist(plot, side, s.what(), s.on());
        } else if (Wanted.read("side", a) instanceof Wanted s) {
            MusicChoice.Side side = s.what().equals("HYTALE") ? MusicChoice.Side.HYTALE : MusicChoice.Side.ISLES;
            if (plot == null) IslandMusic.side(player, w, side, s.on());
            else IslandMusic.playlist(plot, side, null, s.on());
        } else if (Wanted.read("mute", a) instanceof Wanted m) {
            IslandMusic.mute(player, w, m.on());
        } else if (plot != null && Wanted.read("first", a) instanceof Wanted f && IslandMusic.side(f.what()) != null) {
            boolean was = IslandMusic.songOf(plot).equals(f.what()), here = there();
            if (f.on() != was) IslandMusic.play(plot, f.on() ? f.what() : "");   // the game may send one press twice
            String name = IslandMusic.nameOf(f.what());
            said = !f.on() ? t("Your island has no first song now. The playlist goes on.")
                    : t("First song:") + " " + name + ". " + t(here ? "It starts in a few seconds." : "Visitors hear it when they arrive.");
            IslandMusic.hear(player, w);
        } else {
            return false;
        }
        return true;
    }

    public static final class Command extends AbstractPlayerCommand {
        public Command() {
            super("music", "Pick your island's first song and playlist");
            setPermissionGroup(GameMode.Adventure);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            IslandPlot mine = mine(player);
            if (mine != null) OpenPages.show(store, ref, new MusicPage(player, mine));
            else com.skyislands.social.MySettingsPage.open(player, ref, store);   // no island: their own songs are there
        }
    }
}
