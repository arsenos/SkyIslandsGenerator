package com.skyislands.hub;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.universe.world.World;
import com.skyislands.social.Fr;
import com.skyislands.ui.Ask;
import com.skyislands.ui.IslandMapPage;
import com.skyislands.ui.OpenPages;
import javax.annotation.Nonnull;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.skyislands.IslandService;
import com.skyislands.command.MultiWord;
import com.skyislands.grid.IslandPlot;
import com.skyislands.protect.IslandProtection;
import com.skyislands.util.Where;
import org.joml.Vector3d;

/** Pull #31: /iadmin set: an admin stands somewhere and makes that place the lobby, the market or the first landing. Pull #58: the island goes to the server. /iadmin landing is the landing alone, direct, no page: it saves the spot and builds nothing. /iadmin lobbyreturnpoint is the return-to-lobby point alone, direct, no page, on the lobby island only: the arrival point stays where it was. World thread only. */
final class SpotsPage extends InteractiveCustomUIPage<SpotsPage.Data> {
    private static final String[] NAMES = {"Lobby", "Market", "Landing of new players"};
    private static final String HINT = "Stand where you want it, look the way players should look, then press Set it here.";

    /** What the client sends back. */
    public static final class Data {
        static final String KEY_ACTION = "Action";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        /** "set0", "go0", "undo0", "yes", "no". */
        String action;
    }

    private final PlayerRef player;
    private final IslandService service;
    private boolean gone;
    /** The question on the screen: which spot, and whether it goes back to the usual one. */
    private Spots.Kind asked;
    private boolean undo;
    private String status = HINT;

    private SpotsPage(PlayerRef player, IslandService service, Spots.Kind asked) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.player = player;
        this.service = service;
        this.asked = asked;
    }

    /** /iadmin set [lobby|market|landing], /iadmin landing, /iadmin lobbyreturnpoint */
    static void addToAdmin(@Nonnull AbstractCommandCollection admin, @Nonnull IslandService service) {
        admin.addSubCommand(new Set(service));
        admin.addSubCommand(new Landing(service));
        admin.addSubCommand(new LobbyReturnPoint(service));
    }

    static final class Set extends AbstractPlayerCommand {
        private final IslandService service;

        Set(IslandService service) {
            super("set", "Pick where the lobby, the market and the first landing are");
            this.service = service;
            MultiWord.addTo(this, "The place where you stand becomes the lobby, the market or the landing: /iadmin set lobby", "spot", 1,
                    (ctx, store, ref, player, world, text) -> {
                        String word = com.skyislands.command.FrenchCommands.word(text.trim()).toLowerCase(java.util.Locale.ROOT);
                        for (Spots.Kind k : Spots.Kind.values()) if (k.id().equals(word)) {
                            open(player, ref, store, service, k);
                            return;
                        }
                        player.sendMessage(Fr.raw(player, "[Sky Islands] Say lobby, market or landing: /iadmin set lobby"));
                    });
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
                               @Nonnull PlayerRef player, @Nonnull World world) {
            open(player, ref, store, service, null);
        }
    }

    /** /iadmin landing: the landing point becomes where you stand. Saves coordinates only; no circle is built. */
    static final class Landing extends AbstractPlayerCommand {
        private final IslandService service;

        Landing(IslandService service) {
            super("landing", "Set the landing point where you stand");
            this.service = service;
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
                               @Nonnull PlayerRef player, @Nonnull World world) {
            if (!IslandProtection.isAdmin(player)) {
                player.sendMessage(Fr.raw(player, "[Sky Islands] Only admins can do that."));
                return;
            }
            String no = refused(service, player);
            if (no != null) {
                player.sendMessage(Fr.raw(player, "[Sky Islands] " + no));
                return;
            }
            Vector3d at = player.getTransform().getPosition();
            Rotation3f look = player.getHeadRotation();
            World w = com.hypixel.hytale.server.core.universe.Universe.get().getWorld(player.getWorldUuid());
            boolean saved = Spots.move(service.registry(), Spots.Kind.LANDING,
                    new Spots.Spot(under(service, player).id(), w.getName(), at.x, at.y, at.z, look.pitch(), look.yaw()));
            player.sendMessage(Fr.raw(player, saved
                    ? "[Sky Islands] Landing point set here: " + (int) Math.floor(at.x) + ", " + (int) Math.floor(at.y) + ", "
                            + (int) Math.floor(at.z) + ". Nothing was built."
                    : "[Sky Islands] It couldn't be saved. Nothing has changed."));
        }
    }

    /** /iadmin lobbyreturnpoint: the return-to-lobby point becomes where you stand, on the lobby island only. The arrival point does not move. */
    static final class LobbyReturnPoint extends AbstractPlayerCommand {
        private final IslandService service;

        LobbyReturnPoint(IslandService service) {
            super("lobbyreturnpoint", "Set the return-to-lobby point where you stand");
            this.service = service;
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
                               @Nonnull PlayerRef player, @Nonnull World world) {
            if (!IslandProtection.isAdmin(player)) {
                player.sendMessage(Fr.raw(player, "[Sky Islands] Only admins can do that."));
                return;
            }
            String no = refused(service, player);
            if (no != null) {
                player.sendMessage(Fr.raw(player, "[Sky Islands] " + no));
                return;
            }
            IslandPlot plot = under(service, player);
            if (!Spots.isOn(Spots.Kind.LOBBY, plot)) {
                player.sendMessage(Fr.raw(player, "[Sky Islands] This island isn't the lobby. To make it the lobby, use /iadmin set lobby."));
                return;
            }
            Vector3d at = player.getTransform().getPosition();
            Rotation3f look = player.getHeadRotation();
            World w = com.hypixel.hytale.server.core.universe.Universe.get().getWorld(player.getWorldUuid());
            boolean saved = Spots.move(service.registry(), Spots.Kind.LOBBY,
                    new Spots.Spot(plot.id(), w.getName(), at.x, at.y, at.z, look.pitch(), look.yaw()));
            player.sendMessage(Fr.raw(player, saved
                    ? "[Sky Islands] Return-to-lobby point set here: " + (int) Math.floor(at.x) + ", " + (int) Math.floor(at.y) + ", "
                            + (int) Math.floor(at.z) + ". The arrival point did not move."
                    : "[Sky Islands] It couldn't be saved. Nothing has changed."));
        }
    }

    private static void open(PlayerRef player, Ref<EntityStore> ref, Store<EntityStore> store, IslandService service, Spots.Kind asked) {
        if (!IslandProtection.isAdmin(player)) {
            player.sendMessage(Fr.raw(player, "[Sky Islands] Only admins can do that."));
            return;
        }
        IslandMapPage.show(store, ref, new SpotsPage(player, service, asked));
    }

    private String t(String english) {
        return Fr.text(player, english);
    }

    private static void bind(UIEventBuilder events, String selector, String action) {
        events.addEventBinding(CustomUIEventBindingType.Activating, selector, new EventData().append(Data.KEY_ACTION, action), false);
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                      @Nonnull Store<EntityStore> store) {
        gone = false;
        cmd.append("Pages/SkyIslands/SpotsPage.ui");
        Fr.ui(cmd, player, "#PageTitle.Text", "Lobby, market and landing", "#Yes.Text", "Yes, do it", "#No.Text", "No");
        for (int i = 0; i < 3; i++) {
            cmd.set("#Name" + i + ".Text", t(NAMES[i]));
            cmd.set("#Set" + i + ".Text", t("Set it here"));
            cmd.set("#Go" + i + ".Text", t("Go there"));
            cmd.set("#Undo" + i + ".Text", t("Undo"));
            bind(events, "#Set" + i, "set" + i);
            bind(events, "#Go" + i, "go" + i);
            bind(events, "#Undo" + i, "undo" + i);
        }
        bind(events, "#Yes", "yes");
        bind(events, "#No", "no");
        OpenPages.keys(cmd, events, player);
        if (asked != null) ask(asked, false);
        fill(cmd, events);
    }

    /** Pull #58: the red window: the island under the admin becomes the server's. The landing and Undo keep the plain question. */
    private boolean red() {
        return asked != null && !undo && asked != Spots.Kind.LANDING;
    }

    private void fill(UICommandBuilder cmd, UIEventBuilder events) {
        boolean ask = asked != null && !red();
        Ask.hide(cmd);
        if (red()) {
            Ask.show(cmd, events, player, true, asked == Spots.Kind.LOBBY ? "Make this island the lobby?" : "Make this island the market?", "", "Yes, do it", null, "No");
            Ask.text(cmd, question());   // a player's name is in it
        }
        cmd.set("#Rows.Visible", !ask);
        cmd.set("#Ask.Visible", ask);
        cmd.set("#AskKeys.Visible", ask);
        cmd.set("#Hint.Text", ask ? "" : t(status));
        if (ask) {
            cmd.set("#Ask.Text", question());
            return;
        }
        for (Spots.Kind k : Spots.Kind.values()) {
            Spots.Spot s = Spots.get(k);
            cmd.set("#Undo" + k.ordinal() + ".Visible", s != null);
            cmd.set("#Where" + k.ordinal() + ".Text", s == null ? t("The usual spot") : t(IslandProtection.whose(Spots.island(s))) + ", "
                    + t(Where.of(here().x, here().z, s.x(), s.z())));
        }
    }

    private Vector3d here() {
        return player.getTransform().getPosition();
    }

    private String question() {
        String what = switch (asked) {
            case LOBBY -> undo ? "Return to lobby brings players to the first lobby again. Are you sure?"
                    : "Return to lobby brings every player right here from now on. New players keep their arrival point on this island. The lobby you have now stays and stays protected.";
            case MARKET -> undo ? "The Sky Market button brings players to the first market again. Are you sure?"
                    : "The Sky Market button will bring every player right here, where you stand. Are you sure?";
            case LANDING -> undo ? "New players land in the first lobby again. Are you sure?"
                    : "New players will land right here, where you stand, on their first visit and after the arrival scene. Nobody else. Are you sure?";
        };
        int rented = com.skyislands.market.MarketService.rented();
        String stalls = asked != Spots.Kind.MARKET || undo || rented == 0 ? "" : "\n" + t(rented == 1 ? "1 stall is rented. It stays on the market you have now, and so do its goods."
                : rented + " stalls are rented. They stay on the market you have now, and so do their goods.");
        String who = "";
        if (undo) {
            Spots.Was back = Spots.returnsTo(asked);
            if (back != null) who = "\n" + t(back.name() + " gets this island back.");
        } else if (asked != Spots.Kind.LANDING) {
            IslandPlot plot = under();
            if (plot != null && !plot.isStarter()) return t(plot.ownerName() + " loses this island. It becomes the server's, and only admins can build on it. Its animals are removed.")
                    + "\n\n" + t(what) + stalls + "\n\n" + t("Undo gives the island back, but not the animals.");
        }
        return t(what) + who + stalls;
    }

    /** Asks "are you sure", or says why it can't be here. */
    private void ask(Spots.Kind kind, boolean back) {
        asked = null;
        undo = back;
        if (!back) {
            String no = refused();
            if (no != null) {
                status = no;
                return;
            }
        }
        asked = kind;
    }

    private IslandPlot under() {
        return under(service, player);
    }

    private static IslandPlot under(IslandService service, PlayerRef player) {
        Vector3d at = player.getTransform().getPosition();
        return new IslandProtection(service.registry()).plotAt((int) Math.floor(at.x), (int) Math.floor(at.z));
    }

    private String refused() {
        return refused(service, player);
    }

    private static String refused(IslandService service, PlayerRef player) {
        World w = com.hypixel.hytale.server.core.universe.Universe.get().getWorld(player.getWorldUuid());
        IslandPlot plot = IslandService.isSkyWorld(w) ? under(service, player) : null;
        if (plot == null) return "Stand on an island of the sky world first.";
        if (com.skyislands.portals.PortalService.isPortalIsland(plot)) return "Not on a gate's island: it changes place every week.";
        if (com.skyislands.grid.IslandRegistry.DELETING.contains(plot.id())) return "This island is being deleted.";
        return plot.built() || plot.isStarter() ? null : "This island is still being built. Try again when it's ready.";
    }

    private void answer() {
        Spots.Kind kind = asked;
        asked = null;
        if (undo) {
            status = Spots.undo(service.registry(), kind) ? "Done: it's at the usual spot again." : "It couldn't be saved. Nothing has changed.";
            return;
        }
        String no = refused();   // they can't have moved with the page open, but the island can be gone
        if (no != null) {
            status = no;
            return;
        }
        Vector3d at = here();
        Rotation3f look = player.getHeadRotation();
        World w = com.hypixel.hytale.server.core.universe.Universe.get().getWorld(player.getWorldUuid());
        status = Spots.move(service.registry(), kind, new Spots.Spot(under().id(), w.getName(), at.x, at.y, at.z, look.pitch(), look.yaw()))
                ? "Done: it's right here now." : "It couldn't be saved. Nothing has changed.";
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        if (gone || data.action == null) return;
        if (red()) {   // the window is up: only its keys and X count
            boolean yes = data.action.equals(Ask.YES);
            if (data.action.equals("close")) gone = OpenPages.nav(player, this, data.action);
            if (!yes && !data.action.equals(Ask.NO)) return;
            if (yes && IslandProtection.isAdmin(player)) answer();
            asked = null;
            if (!yes) status = HINT;
            redraw();
            return;
        }
        if (OpenPages.nav(player, this, data.action)) {
            gone = true;
            return;
        }
        if (!IslandProtection.isAdmin(player)) return;   // the rank can be taken away while the page is open
        String a = data.action;
        if (a.equals("yes") && asked != null) answer();
        else if (a.equals("no")) {
            asked = null;
            status = HINT;
        } else if (a.matches("(set|undo|go)[0-2]")) {
            Spots.Kind kind = Spots.Kind.values()[a.charAt(a.length() - 1) - '0'];
            if (a.startsWith("go")) {
                gone = true;
                if (kind == Spots.Kind.LANDING) {
                    OpenPages.close(player, this);
                    if (!Spots.send(kind, player)) service.teleportToIsland(player, service.registry().starter());
                } else {
                    OpenPages.run(player, player, this, kind == Spots.Kind.LOBBY ? "island lobby" : "island market");
                }
                return;
            }
            ask(kind, a.startsWith("undo"));
        } else {
            return;
        }
        redraw();
    }

    private void redraw() {
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        fill(cmd, events);
        sendUpdate(cmd, events, false);
    }
}
