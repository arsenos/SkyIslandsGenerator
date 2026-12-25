package com.skyislands.cards;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.cards.CardStore.Card;
import com.skyislands.cards.CardStore.Picture;
import com.skyislands.grid.IslandPlot;
import com.skyislands.protect.IslandProtection;
import com.skyislands.social.Fr;

import javax.annotation.Nonnull;
import java.util.List;

/**
 * Pull #22: the menu for a player's Character Cards, and the same menu for an island's Island Cards. First the list (use,
 * change, delete, new, no card), then the four lines of one card; an Island Card also has its picture there.
 */
public final class CardsPage extends InteractiveCustomUIPage<CardsPage.Data> {

    static final String PAGE_UI = "Pages/SkyIslands/CardsPage.ui";
    static final String ROW_UI = "Pages/SkyIslands/CardRow.ui";
    private static final String[] PICTURE_NAMES = {"Top", "North side", "East side", "South side", "West side", "My picture"};

    public static final class Data {
        static final String KEY_ACTION = "Action";
        static final String[] KEY_LINES = {"@L0", "@L1", "@L2", "@L3"};
        static final String KEY_LINK = "@Link";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .append(new KeyedCodec<>(KEY_LINES[0], Codec.STRING), (d, v) -> d.l0 = v, d -> d.l0).add()
                .append(new KeyedCodec<>(KEY_LINES[1], Codec.STRING), (d, v) -> d.l1 = v, d -> d.l1).add()
                .append(new KeyedCodec<>(KEY_LINES[2], Codec.STRING), (d, v) -> d.l2 = v, d -> d.l2).add()
                .append(new KeyedCodec<>(KEY_LINES[3], Codec.STRING), (d, v) -> d.l3 = v, d -> d.l3).add()
                .append(new KeyedCodec<>(KEY_LINK, Codec.STRING), (d, v) -> d.link = v, d -> d.link).add()
                .build();
        /** "close", "new", "none", "use:id", "edit:id", "delete:id", "back", "save", "pic:N", "load". */
        String action;
        /** What is typed in the four boxes, sent with every button of the card itself. */
        String l0, l1, l2, l3;
        String link;

        public Data() {
        }
    }

    private final IslandService service;
    private final PlayerRef player;
    private final boolean island;
    /** Player uuid, or the island's plot id. */
    private final String owner;

    /** The card being changed: null = the list; "" = a new one. */
    private String editing;
    private String[] lines = {"", "", "", ""};
    private Picture picture = Picture.TOP;
    private boolean loading;
    /** Id of the card whose Delete was pressed once. */
    private String sure;
    private String status = "";

    private CardsPage(IslandService service, PlayerRef player, boolean island, String owner) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.service = service;
        this.player = player;
        this.island = island;
        this.owner = owner;
    }

    /** World thread. */
    public static void openCharacters(@Nonnull IslandService service, @Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref,
                                      @Nonnull Store<EntityStore> store) {
        com.skyislands.ui.IslandMapPage.show(store, ref, new CardsPage(service, player, false, player.getUuid().toString()));
    }

    /** World thread. The caller has checked that this player may change this island. */
    public static void openIsland(@Nonnull IslandService service, @Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref,
                                  @Nonnull Store<EntityStore> store, @Nonnull IslandPlot plot) {
        com.skyislands.ui.IslandMapPage.show(store, ref, new CardsPage(service, player, true, plot.id()));
        // the views show the island as it is now; only from the world it's in
        World world = store.getExternalData().getWorld();
        if (IslandService.isSkyWorld(world)) CardPictures.drawViews(world, plot, () -> { });
    }

    private String t(String en) {
        return Fr.text(player, en);
    }

    private static void bind(UIEventBuilder events, String selector, String action) {
        events.addEventBinding(CustomUIEventBindingType.Activating, selector, new EventData().append(Data.KEY_ACTION, action), false);
    }

    /** A button of the card itself: what's typed comes along, so nothing is lost when the picture changes. */
    private static void bindTyped(UIEventBuilder events, String selector, String action) {
        EventData e = new EventData().append(Data.KEY_ACTION, action);
        for (int i = 0; i < 4; i++) e = e.append(Data.KEY_LINES[i], "#Box" + i + ".Value");
        events.addEventBinding(CustomUIEventBindingType.Activating, selector, e.append(Data.KEY_LINK, "#Link.Value"), false);
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                      @Nonnull Store<EntityStore> store) {
        cmd.append(PAGE_UI);
        cmd.set("#PageTitle.Text", t(island ? "Island Cards" : "Character Cards"));
        Fr.ui(cmd, player, "#Close.Text", "Close", "#New.Text", "New card", "#None.Text", "Use no card", "#Back.Text", "Back", "#Save.Text", "Save",
                "#PictureLabel.Text", "Picture", "#LinkLabel.Text", "Or your own", "#Load.Text", "Load");
        String[] labels = island ? new String[]{"Title", "Mood", "Story", "Roles wanted"} : new String[]{"Name", "Role", "Homeland", "Story"};
        String[] hints = island
                ? new String[]{"Needed. Like: The Lantern Tavern", "Like: cozy, spooky, busy", "What is going on here?", "Like: cook, guard, stranger"}
                : new String[]{"Needed. Like: Mira Windborne", "Like: sky sailor", "Where do they come from?", "Who are they, and what do they want?"};
        for (int i = 0; i < 4; i++) {
            cmd.set("#Label" + i + ".Text", t(labels[i]));
            cmd.set("#Hint" + i + ".Text", t(hints[i]));
        }
        cmd.set("#PictureBox.Visible", island);
        for (int i = 0; i < PICTURE_NAMES.length; i++) bindTyped(events, "#Pic" + i, "pic:" + i);
        bindTyped(events, "#Save", "save");
        bindTyped(events, "#Load", "load");
        bind(events, "#Back", "back");
        bind(events, "#Close", "close");
        bind(events, "#New", "new");
        bind(events, "#None", "none");
        fill(cmd, events);
    }

    private void fill(UICommandBuilder cmd, UIEventBuilder events) {
        cmd.set("#ListBox.Visible", editing == null);
        cmd.set("#EditBox.Visible", editing != null);
        cmd.set("#StatusText.Text", t(status));
        if (editing != null) {
            cmd.set("#Hint.Text", t(editing.isEmpty() ? "A new card. Only the first line is needed." : "Only the first line is needed."));
            fillPictures(cmd);
            return;
        }
        List<Card> cards = Cards.store().cards(island, owner);
        Card active = Cards.store().active(island, owner);
        cmd.set("#Hint.Text", t(cards.isEmpty()
                ? island ? "Give your island a story. Visitors see the card when they arrive. Nobody has to play along."
                : "Make a character to play. You never have to, and you can change any time."
                : active == null ? "No card is in use right now." : island ? "Visitors see the card that is in use." : "Players see the card that is in use when they click you."));
        cmd.set("#New.Visible", cards.size() < (island ? CardStore.MAX_ISLAND_CARDS : CardStore.MAX_CHARACTERS));
        cmd.set("#None.Visible", active != null);
        cmd.clear("#Rows");
        for (int i = 0; i < cards.size(); i++) {
            Card c = cards.get(i);
            boolean on = active != null && active.id.equals(c.id);
            String row = "#Rows[" + i + "]";
            cmd.append("#Rows", ROW_UI);
            cmd.set(row + " #Name.Text", c.title());
            cmd.set(row + " #Info.Text", c.lines[1]);
            cmd.set(row + " #InUse.Text", on ? t("In use") : "");
            cmd.set(row + " #Use.Visible", !on);
            cmd.set(row + " #Use.Text", t("Use"));
            cmd.set(row + " #Edit.Text", t("Change"));
            cmd.set(row + " #Delete.Text", t(c.id.equals(sure) ? "Sure?" : "Delete"));
            bind(events, row + " #Use", "use:" + c.id);
            bind(events, row + " #Edit", "edit:" + c.id);
            bind(events, row + " #Delete", "delete:" + c.id);
        }
    }

    private void fillPictures(UICommandBuilder cmd) {
        if (!island) return;
        Card saved = editing.isEmpty() ? null : Cards.store().card(true, owner, editing);
        for (int i = 0; i < PICTURE_NAMES.length; i++) cmd.set("#Pic" + i + ".Text", (picture.ordinal() == i ? "> " : "") + t(PICTURE_NAMES[i]));
        cmd.set("#Pic5.Visible", saved != null && !saved.pictureFrom.isEmpty());
        cmd.set("#LinkHint.Text", t(editing.isEmpty() ? "Save the card first, then you can load your own picture."
                : "Post it on our Discord, copy its link and paste it here."));
        cmd.set("#Load.Visible", !editing.isEmpty() && !loading);
    }

    /** Opens the four boxes with this card's lines (or empty). */
    private void edit(UICommandBuilder cmd, Card c) {
        editing = c == null ? "" : c.id;
        lines = c == null ? new String[]{"", "", "", ""} : c.lines.clone();
        picture = c == null || c.picture == null ? Picture.TOP : c.picture;
        for (int i = 0; i < 4; i++) cmd.set("#Box" + i + ".Value", lines[i]);
        cmd.set("#Link.Value", "");
    }

    private boolean mayChange() {
        if (!island) return true;
        IslandPlot plot = service.registry().findById(owner).orElse(null);
        return plot != null && (plot.ownerUuid().equals(player.getUuid().toString()) || IslandProtection.isAdmin(player));
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String a = data.action == null ? "" : data.action;
        if (a.equals("close") || !mayChange()) {
            close();
            return;
        }
        CardStore cards = Cards.store();
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        String was = sure;
        sure = null;
        status = "";
        if (editing != null && data.l0 != null) {
            lines = new String[]{data.l0, nz(data.l1), nz(data.l2), nz(data.l3)};
        }
        if (a.equals("new")) {
            edit(cmd, null);
        } else if (a.startsWith("edit:")) {
            Card c = cards.card(island, owner, a.substring(5));
            if (c != null) edit(cmd, c);
        } else if (a.equals("none")) {
            cards.use(island, owner, null);
            Cards.changed();
        } else if (a.startsWith("use:")) {
            if (cards.use(island, owner, a.substring(4))) Cards.changed();
        } else if (a.startsWith("delete:")) {
            String id = a.substring(7);
            if (!id.equals(was)) {
                sure = id;
                status = "Press Sure? to delete that card for good.";
            } else if (cards.delete(island, owner, id)) {
                if (island) CardPictures.forgetOwn(owner, id);
                Cards.changed();
            }
        } else if (a.equals("back")) {
            editing = null;
        } else if (a.equals("save") && editing != null) {
            String no = cards.save(island, owner, editing.isEmpty() ? null : editing, lines, island ? picture : null);
            if (no == null) {
                Cards.changed();
                editing = null;
                status = "Saved.";
            } else {
                status = no;
            }
        } else if (a.startsWith("pic:") && editing != null && a.length() == 5) {
            int n = a.charAt(4) - '0';
            if (n >= 0 && n < PICTURE_NAMES.length) picture = Picture.values()[n];
        } else if (a.equals("load") && island && editing != null && !editing.isEmpty() && !loading) {
            loading = true;
            status = "Loading your picture...";
            World home = store.getExternalData().getWorld();
            String card = editing;
            CardPictures.loadOwn(owner, card, nz(data.link), player.getUuid().toString(), player.getUsername(),
                    no -> home.execute(() -> loaded(card, no)));
        } else {
            return;
        }
        fill(cmd, events);
        sendUpdate(cmd, events, false);
    }

    /** World thread: the Discord picture came in, or didn't. */
    private void loaded(String card, String problem) {
        loading = false;
        if (!stillOpen()) return;
        if (problem == null && card.equals(editing)) picture = Picture.OWN;
        status = problem == null ? "Your picture is on the card now." : problem;
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        fill(cmd, events);
        try {
            sendUpdate(cmd, events, false);
        } catch (RuntimeException e) {
            // closed meanwhile
        }
    }

    /** False when the player closed the menu or opened another one (the same check as the chest menu). */
    private boolean stillOpen() {
        try {
            Ref<EntityStore> ref = player.getReference();
            if (ref == null || !ref.isValid()) return false;
            Player p = ref.getStore().getComponent(ref, Player.getComponentType());
            if (p == null) return false;
            return p.getPageManager().getClass().getMethod("getCustomPage").invoke(p.getPageManager()) == this;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return true;   // can't tell on this server version
        }
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
