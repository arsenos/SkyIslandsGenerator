package com.skyislands.cards;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;

import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.DropdownEntryInfo;
import com.hypixel.hytale.server.core.ui.LocalizableString;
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
import com.skyislands.ui.Clock;
import com.skyislands.ui.OpenPages;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.List;

/**
 * Pull #22: the menu for a player's Character Cards, and the same menu for an island's Island Cards. First the list (use,
 * change, delete, new, no card), then the lines of one card and its look from a list: the frame of a character, the mood of an
 * Island Card. While pictures are on, an Island Card also has its picture there, and a character the player's avatar.
 */
public final class CardsPage extends InteractiveCustomUIPage<CardsPage.Data> implements OpenPages.Steps {

    static final String PAGE_UI = "Pages/SkyIslands/CardsPage.ui";
    static final String ROW_UI = "Pages/SkyIslands/CardRow.ui";
    private static final String[] PICTURE_NAMES = {"Top", "North side", "East side", "South side", "West side", "My picture"};

    public static final class Data {
        static final String KEY_ACTION = "Action";
        static final String[] KEY_LINES = {"@L0", "@L1", "@L2", "@L3"};
        /** Pull #36: an Island Card's four lines and its motto. */
        static final String[] KEY_FOUR = {"@F0", "@F1", "@F2", "@F3"};
        static final String KEY_MOTTO = "@Motto";
        static final String KEY_LINK = "@Link";
        static final String KEY_LOOK = "@Look";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .append(new KeyedCodec<>(KEY_LINES[0], Codec.STRING), (d, v) -> d.l0 = v, d -> d.l0).add()
                .append(new KeyedCodec<>(KEY_LINES[1], Codec.STRING), (d, v) -> d.l1 = v, d -> d.l1).add()
                .append(new KeyedCodec<>(KEY_LINES[2], Codec.STRING), (d, v) -> d.l2 = v, d -> d.l2).add()
                .append(new KeyedCodec<>(KEY_LINES[3], Codec.STRING), (d, v) -> d.l3 = v, d -> d.l3).add()
                .append(new KeyedCodec<>(KEY_FOUR[0], Codec.STRING), (d, v) -> d.f0 = v, d -> d.f0).add()
                .append(new KeyedCodec<>(KEY_FOUR[1], Codec.STRING), (d, v) -> d.f1 = v, d -> d.f1).add()
                .append(new KeyedCodec<>(KEY_FOUR[2], Codec.STRING), (d, v) -> d.f2 = v, d -> d.f2).add()
                .append(new KeyedCodec<>(KEY_FOUR[3], Codec.STRING), (d, v) -> d.f3 = v, d -> d.f3).add()
                .append(new KeyedCodec<>(KEY_MOTTO, Codec.STRING), (d, v) -> d.motto = v, d -> d.motto).add()
                .append(new KeyedCodec<>(KEY_LINK, Codec.STRING), (d, v) -> d.link = v, d -> d.link).add()
                .append(new KeyedCodec<>(KEY_LOOK, Codec.STRING), (d, v) -> d.look = v, d -> d.look).add()
                .build();
        /** "close", "new", "none", "show:id", "use:id", "edit:id", "delete:id", "back", "save", "pic:N", "load", "look", "avatar", "island:id". */
        String action;
        /** What is typed in the four boxes, sent with every button of the card itself. */
        String l0, l1, l2, l3, f0, f1, f2, f3, motto;
        String link;
        /** What is picked in the list of moods or frames. */
        String look;

        public Data() {
        }
    }

    private final IslandService service;
    private final PlayerRef player;
    private final boolean island;
    /** Player uuid, or the island's plot id. Pull #36: null = the page where a player with several islands picks one. */
    private final String owner;
    /** Pull #36: the word of the old mood in the motto box, and the border it belongs to; null once the owner has a motto. */
    private String oldWord, oldLook;

    /** The card being changed: null = the list; "" = a new one. */
    private String editing;
    private String[] lines = {"", "", "", ""};
    /** Name of the mood or frame picked. */
    private String look = "";
    private Picture picture = Picture.TOP;
    private boolean loading;
    /** The avatar's picture as this player's game knows it, or null while it isn't there. */
    private String avatar;
    private World world;
    /** Id of the card whose Delete was pressed once. */
    private String sure;
    private String status = "";
    /** Pull #29: the card shown on the left. null = the one in use, else the first. */
    private String selected;
    /** Id and revision of the card drawn there, its picture's name, whether it has its full size, and which drawing this is. */
    private String drawn, cardPicture;
    private boolean grown;
    private int drawing;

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
        if (Cards.pictures() && IslandService.isSkyWorld(world)) CardPictures.drawViews(world, plot, () -> { });
    }

    /** Pull #36: World thread. Not on an island of theirs and more than one of them: which island's cards? */
    public static void openChoice(@Nonnull IslandService service, @Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref,
                                  @Nonnull Store<EntityStore> store) {
        com.skyislands.ui.IslandMapPage.show(store, ref, new CardsPage(service, player, true, null));
    }

    private String t(String en) {
        return Fr.text(player, en);
    }

    private String title() {
        if (!island) return t("Character Cards");
        IslandPlot plot = owner == null ? null : service.registry().findById(owner).orElse(null);
        return t(plot == null ? "Island Cards" : "Cards of " + com.skyislands.command.IslandProtectCommands.label(service, plot));
    }

    private static void bind(UIEventBuilder events, String selector, String action) {
        events.addEventBinding(CustomUIEventBindingType.Activating, selector, new EventData().append(Data.KEY_ACTION, action), false);
    }

    /** The box of a line. An island's story is the second line, in its own big box; a character's is the fourth. */
    private String box(int line) {
        return island && line == 1 ? "#Story1" : "#Box" + line;
    }

    /** A button of the card itself: what's typed comes along, so nothing is lost when the picture changes. */
    private void bindTyped(UIEventBuilder events, String selector, String action) {
        EventData e = new EventData().append(Data.KEY_ACTION, action);
        for (int i = 0; i < 4; i++) e = e.append(Data.KEY_LINES[i], box(i) + ".Value");
        if (island) {
            for (int i = 0; i < 4; i++) e = e.append(Data.KEY_FOUR[i], "#Four" + i + ".Value");
            e = e.append(Data.KEY_MOTTO, "#Motto.Value");
        }
        events.addEventBinding(CustomUIEventBindingType.Activating, selector,
                e.append(Data.KEY_LINK, "#Link.Value").append(Data.KEY_LOOK, "#Look.Value"), false);
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                      @Nonnull Store<EntityStore> store) {
        cmd.append(PAGE_UI);
        cmd.set("#PageTitle.Text", title());
        Fr.ui(cmd, player, "#Leave.Text", "Back", "#New.Text", "New card", "#None.Text", "Use no card", "#Back.Text", "Back", "#Save.Text", "Save",
                "#PictureLabel.Text", "Picture", "#LinkLabel.Text", "Or your own", "#Load.Text", "Load",
                "#AvatarLabel.Text", "My picture", "#UpdatePicture.Text", "Update my picture",
                "#FourLabel0.Text", "Things to do", "#FourLabel1.Text", "Rumor", "#FourLabel2.Text", "House rules", "#FourLabel3.Text", "Who lives here",
                "#FourHint.Text", "All four are optional. An empty one does not show on the card.",
                "#MottoLabel.Text", "Motto", "#MottoHint.Text", "Your own words: a mood, a motto or a catchphrase. Up to 40 letters.");
        String[] labels = island ? new String[]{"Title", "Story"} : new String[]{"Name", "Role", "Homeland", "Story"};
        String[] hints = island
                ? new String[]{"Needed. Like: The Lantern Tavern", "What is going on here?"}
                : new String[]{"Needed. Like: Mira Windborne", "Like: sky sailor", "Where do they come from?", "Who are they, and what do they want?"};
        for (int i = 0; i < labels.length; i++) {
            cmd.set("#Label" + i + ".Text", t(labels[i]));
            cmd.set("#Hint" + i + ".Text", t(hints[i]));
        }
        cmd.set("#Box1.Visible", !island);
        cmd.set("#Story1.Visible", island);
        cmd.set("#Line2.Visible", !island);
        cmd.set("#Hint2.Visible", !island);
        cmd.set("#Line3.Visible", !island);
        cmd.set("#FourLines.Visible", island);
        cmd.set("#MottoLine.Visible", island);
        cmd.set("#LookLabel.Text", t(island ? "Border" : "Frame"));
        cmd.set("#Look.Entries", looks());
        events.addEventBinding(CustomUIEventBindingType.ValueChanged, "#Look",
                new EventData().append(Data.KEY_ACTION, "look").append(Data.KEY_LOOK, "#Look.Value"), false);
        cmd.set("#Ornaments.Visible", island);
        cmd.set("#PictureBox.Visible", island && Cards.pictures());
        cmd.set("#AvatarBox.Visible", !island && Cards.pictures());
        for (int i = 0; i < PICTURE_NAMES.length; i++) {   // gold (On) for the picked one, purple for the others
            bindTyped(events, "#Pic" + i, "pic:" + i);
            bindTyped(events, "#Pic" + i + "On", "pic:" + i);
        }
        bindTyped(events, "#Save", "save");
        bindTyped(events, "#Load", "load");
        bindTyped(events, "#UpdatePicture", "avatar");
        bind(events, "#Back", "back");
        bind(events, "#MenuToo", "menu");
        bind(events, "#Leave", "leave");   // Back on the list; #Back is the one of the form
        OpenPages.closeKey(events);
        bind(events, "#New", "new");
        bind(events, "#None", "none");
        world = store.getExternalData().getWorld();
        drawn = null;   // a new page: nothing is drawn yet
        fill(cmd, events);
        showAvatar();
    }

    /** Characters: puts the saved avatar in the menu once this player's game has the picture. */
    private void showAvatar() {
        if (island || !Cards.pictures()) return;
        // Pull #27: still on its way: put it in this menu when it's there
        if (Cards.avatar(player.getUuid()) == null) {
            Cards.whenAvatar(player.getUuid(), () -> world.execute(() -> {
                if (OpenPages.isOpen(player, this)) showAvatar();
            }));
            return;
        }
        PictureSender.show(player, Cards.avatar(player.getUuid()), AvatarSource.SIZE, true, name -> world.execute(() -> {
            avatar = name;
            if (!OpenPages.isOpen(player, this)) return;
            UICommandBuilder cmd = new UICommandBuilder();
            fillLook(cmd);
            if (editing == null && drawn != null && grown) CardArt.fill(cmd, player, SPOT, shown(), false, avatar);
            sendUpdate(cmd, new UIEventBuilder(), false);
        }));
    }

    /** Pull #36: whose cards these are. It never changes in one page; Back uses it to tell the choice of an island from its cards. */
    @Nonnull
    @Override
    public String step() {
        return island + ":" + owner;
    }

    @Override
    public void goTo(@Nonnull String step, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        // there is only one place in this page
    }

    /** Pull #36: the player's islands, one row each. */
    private void fillChoice(UICommandBuilder cmd, UIEventBuilder events) {
        cmd.set("#ListBox.Visible", true);
        cmd.set("#EditBox.Visible", false);
        cmd.set("#Hint.Text", t("Every island has its own cards. Which island do you want?"));
        cmd.set("#New.Visible", false);
        cmd.set("#None.Visible", false);
        cmd.set("#NoCard.Visible", true);
        cmd.set("#NoCard.Text", t("The cards of the island you choose show here."));
        cmd.clear("#Rows");
        int i = 0;
        for (IslandPlot plot : service.registry().findAllByOwner(player.getUuid().toString())) {
            if (plot.isStarter()) continue;
            Card active = Cards.store().active(true, plot.id());
            String row = "#Rows[" + i++ + "]";
            cmd.append("#Rows", ROW_UI);
            cmd.set(row + " #Name.Text", t(com.skyislands.command.IslandProtectCommands.label(service, plot)));
            cmd.set(row + " #Info.Text", active == null ? t("No card in use") : active.title());
            cmd.set(row + " #InUse.Text", "");
            cmd.set(row + " #Use.Visible", false);
            cmd.set(row + " #Delete.Visible", false);
            cmd.set(row + " #Edit.Text", t("Open"));
            Clock.gear(cmd, row, active != null);
            bind(events, row + " #Pick", "island:" + plot.id());
            bind(events, row + " #Edit", "island:" + plot.id());
        }
    }

    private void fill(UICommandBuilder cmd, UIEventBuilder events) {
        if (island && owner == null) {
            fillChoice(cmd, events);
            return;
        }
        cmd.set("#ListBox.Visible", editing == null);
        cmd.set("#EditBox.Visible", editing != null);
        cmd.set("#StatusText.Text", t(status));
        if (editing != null) {
            drawn = null;   // the card opens again when the list comes back
            cmd.set("#Hint.Text", t(editing.isEmpty() ? "A new card. Only the first line is needed." : "Only the first line is needed."));
            fillLook(cmd);
            fillPictures(cmd);
            return;
        }
        List<Card> cards = Cards.store().cards(island, owner);
        Card active = Cards.store().active(island, owner);
        cmd.set("#Hint.Text", t(cards.isEmpty()
                ? island ? "Give your island a story. Visitors see the card when they arrive. Nobody has to play along."
                : "Make a character to play. You never have to, and you can change any time."
                : island ? active == null ? "These cards are only for this island. No card is in use right now." : "These cards are only for this island. Visitors see the one in use."
                : active == null ? "No card is in use right now." : "Players see the card that is in use when they look at you and press the Use key (F)."));
        cmd.set("#New.Visible", cards.size() < (island ? CardStore.MAX_ISLAND_CARDS : CardStore.MAX_CHARACTERS));
        cmd.set("#None.Visible", active != null);
        if (cards.stream().noneMatch(c -> c.id.equals(selected))) selected = active != null ? active.id : cards.isEmpty() ? null : cards.get(0).id;
        fillCard(cmd);
        cmd.clear("#Rows");
        for (int i = 0; i < cards.size(); i++) {
            Card c = cards.get(i);
            boolean on = active != null && active.id.equals(c.id);
            String row = "#Rows[" + i + "]";
            cmd.append("#Rows", ROW_UI);
            cmd.set(row + " #Name.Text", c.title());
            cmd.set(row + " #Info.Text", island ? CardArt.plate(player, c) : c.lines[1]);
            cmd.set(row + " #InUse.Text", on ? t("In use") : "");
            cmd.set(row + " #Use.Visible", !on);
            cmd.set(row + " #Plain.Visible", !c.id.equals(selected));
            cmd.set(row + " #Bright.Visible", c.id.equals(selected));
            Clock.gear(cmd, row, on);
            cmd.set(row + " #Use.Text", t("Use"));
            cmd.set(row + " #Edit.Text", t("Change"));
            cmd.set(row + " #Delete.Text", t(c.id.equals(sure) ? "Sure?" : "Delete"));
            bind(events, row + " #Pick", "show:" + c.id);
            bind(events, row + " #Use", "use:" + c.id);
            bind(events, row + " #Edit", "edit:" + c.id);
            bind(events, row + " #Delete", "delete:" + c.id);
        }
    }

    private static final String SPOT = "#CardSpot ";

    private Card shown() {
        return selected == null ? null : Cards.store().card(island, owner, selected);
    }

    /** Pull #29: the picked card itself, left of the list, as other players see it. It grows out of its top left corner. */
    private void fillCard(UICommandBuilder cmd) {
        Card c = shown();
        cmd.set("#NoCard.Visible", c == null);
        cmd.set("#NoCard.Text", t("Your card shows here once you have made one."));
        String key = c == null ? null : c.id + ":" + c.revision;
        if (key != null && key.equals(drawn)) return;
        drawn = key;
        int run = ++drawing;
        grown = false;
        cardPicture = null;
        cmd.clear("#CardSpot");
        if (c == null) return;
        CardArt.place(cmd, "#CardSpot", island);
        CardArt.draw(cmd, player, SPOT, c, island);
        CardArt.size(cmd, player, SPOT, c, island, CardArt.STEPS[0]);
        CardArt.grow(part -> later(run, up -> {
            CardArt.size(up, player, SPOT, c, island, part);
            if (part < 1) return;
            grown = true;
            CardArt.fill(up, player, SPOT, c, island, island ? cardPicture : avatar);
        }));
        if (island && Cards.pictures()) {
            PictureSender.show(player, CardPictures.fileFor(owner, c), CardScreen.PICTURE_WIDTH, true, name -> later(run, up -> {
                cardPicture = name;
                if (grown) CardArt.fill(up, player, SPOT, c, true, name);
            }));
        }
    }

    /** Any thread: changes the drawn card, only while this menu is open on its list and still shows that very drawing. */
    private void later(int run, java.util.function.Consumer<UICommandBuilder> what) {
        world.execute(() -> {
            if (run != drawing || editing != null || !player.isValid() || !OpenPages.isOpen(player, this)) return;
            UICommandBuilder cmd = new UICommandBuilder();
            what.accept(cmd);
            sendUpdate(cmd, new UIEventBuilder(), false);
        });
    }

    /** The list of moods or frames, in the player's language. */
    private List<DropdownEntryInfo> looks() {
        List<DropdownEntryInfo> list = new ArrayList<>();
        if (island) {
            for (CardLook.Mood m : CardLook.Mood.values()) list.add(new DropdownEntryInfo(LocalizableString.fromString(t(m.label)), m.name()));
        } else {
            for (CardLook.Frame f : CardLook.Frame.values()) list.add(new DropdownEntryInfo(LocalizableString.fromString(t(f.label)), f.name()));
        }
        return list;
    }

    private void fillLook(UICommandBuilder cmd) {
        cmd.set("#LookHint.Text", t(island ? CardLook.mood(look).about : "What the edge of the card looks like"));
        if (island) {
            for (CardLook.Mood m : CardLook.Mood.values()) cmd.set("#Orn" + m.name() + ".Visible", m == CardLook.mood(look));
        } else {
            cmd.set("#AvatarHint.Text", t(Cards.avatar(player.getUuid()) == null ? "No picture of your avatar yet. It comes by itself; the button tries again now."
                    : "Your avatar is on your cards. After you change your look, join again and it follows."));
            if (avatar != null) {
                cmd.set("#AvatarPicture.Background", avatar);
                cmd.set("#AvatarPicture.Visible", true);
                cmd.set("#AvatarNobody.Visible", false);
            }
        }
    }

    private void fillPictures(UICommandBuilder cmd) {
        if (!island || !Cards.pictures()) return;
        Card saved = editing.isEmpty() ? null : Cards.store().card(true, owner, editing);
        for (int i = 0; i < PICTURE_NAMES.length; i++) Clock.tab(cmd, "#Pic" + i, t(PICTURE_NAMES[i]), picture.ordinal() == i);
        if (saved == null || saved.pictureFrom.isEmpty()) {   // no picture of their own yet
            cmd.set("#Pic5.Visible", false);
            cmd.set("#Pic5On.Visible", false);
        }
        cmd.set("#LinkHint.Text", t(editing.isEmpty() ? "Save the card first, then you can load your own picture."
                : "Post it on our Discord, copy its link and paste it here."));
        cmd.set("#Load.Visible", !editing.isEmpty() && !loading);
    }

    /** Opens the four boxes with this card's lines (or empty). */
    private void edit(UICommandBuilder cmd, Card c) {
        editing = c == null ? "" : c.id;
        lines = new String[island ? CardStore.ISLAND_MAX.length : 4];
        for (int i = 0; i < lines.length; i++) lines[i] = c == null || i >= c.lines.length ? "" : c.lines[i];
        look = island ? (c == null ? CardLook.Mood.NONE : c.mood).name() : (c == null ? CardLook.Frame.GOLDEN : c.frame).name();
        picture = c == null || c.picture == null ? Picture.TOP : c.picture;
        for (int i = 0; i < 4; i++) cmd.set(box(i) + ".Value", nz(lines[i]));
        if (island) {
            for (int i = 0; i < 4; i++) cmd.set("#Four" + i + ".Value", nz(lines[CardStore.FOUR + i]));
            // a card from before mottos: its old word stands in the box, so it can be changed or cleared
            boolean old = c != null && c.motto() == null;
            oldLook = old ? look : null;
            oldWord = !old ? null : c.mood == CardLook.Mood.NONE ? "" : t(c.mood.label);
            cmd.set("#Motto.Value", old ? oldWord : nz(lines[CardStore.MOTTO]));
        }
        cmd.set("#Look.Value", look);
        cmd.set("#Link.Value", "");
    }

    private boolean mayChange() {
        if (!island || owner == null) return true;   // no island picked yet: nothing to change
        IslandPlot plot = service.registry().findById(owner).orElse(null);
        return plot != null && (plot.ownerUuid().equals(player.getUuid().toString()) || IslandProtection.isAdmin(player));
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String a = data.action == null ? "" : data.action;
        if (a.equals("menu")) {
            OpenPages.menu(player, this);
            return;
        }
        if (a.equals("leave")) {
            OpenPages.back(player, this);
            return;
        }
        if (a.equals("close") || !mayChange()) {
            close();
            return;
        }
        if (owner == null) {   // Pull #36: only an island of their own, whatever is sent
            if (!a.startsWith("island:")) return;
            IslandPlot plot = service.registry().findById(a.substring(7)).orElse(null);
            if (plot != null && !plot.isStarter() && plot.ownerUuid().equals(player.getUuid().toString())) openIsland(service, player, ref, store, plot);
            return;
        }
        CardStore cards = Cards.store();
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        String was = sure;
        sure = null;
        status = "";
        if (editing != null && data.l0 != null) {
            if (!island) {
                lines = new String[]{data.l0, nz(data.l1), nz(data.l2), nz(data.l3)};
            } else {
                String[] four = {data.f0, data.f1, data.f2, data.f3};
                lines[0] = data.l0;
                lines[1] = nz(data.l1);
                for (int i = 0; i < 4; i++) lines[CardStore.FOUR + i] = nz(four[i]);
                lines[CardStore.MOTTO] = nz(data.motto);
            }
        }
        // through the list of known looks: whatever is sent, only one of those is kept
        if (editing != null && data.look != null) look = island ? CardLook.mood(data.look).name() : CardLook.frame(data.look).name();
        if (a.equals("look")) {   // picked in the list: only its line of text changes, nothing typed is touched
            fillLook(cmd);
            sendUpdate(cmd, events, false);
            return;
        }
        if (a.equals("new")) {
            edit(cmd, null);
        } else if (a.startsWith("edit:")) {
            Card c = cards.card(island, owner, a.substring(5));
            if (c != null) edit(cmd, c);
        } else if (a.equals("none")) {
            cards.use(island, owner, null);
            Cards.changed();
        } else if (a.startsWith("show:")) {
            selected = a.substring(5);
        } else if (a.startsWith("use:")) {
            selected = a.substring(4);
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
            // the old word, not touched: it stays the mood's word, unless the border is another one now
            if (island && oldWord != null && CardStore.tidy(lines[CardStore.MOTTO]).equals(oldWord)) lines[CardStore.MOTTO] = look.equals(oldLook) ? null : oldWord;
            String no = cards.save(island, owner, editing.isEmpty() ? null : editing, lines, look, island ? picture : null);
            if (no == null) {
                Cards.changed();
                List<Card> all = cards.cards(island, owner);
                selected = !editing.isEmpty() ? editing : all.get(all.size() - 1).id;
                editing = null;
                status = "Saved.";
                com.skyislands.util.Bursts.on(player, com.skyislands.util.Bursts.GOLD);
            } else {
                status = no;
            }
        } else if (a.startsWith("pic:") && editing != null && a.length() == 5) {
            int n = a.charAt(4) - '0';
            if (n >= 0 && n < PICTURE_NAMES.length) picture = Picture.values()[n];
        } else if (a.equals("avatar") && !island && editing != null && !loading) {
            loading = true;
            status = "Getting your new picture...";
            World home = store.getExternalData().getWorld();
            Cards.updateAvatar(player.getUuid(), answer -> home.execute(() -> {
                answered(answer);
                showAvatar();
            }));
        } else if (a.equals("load") && island && Cards.pictures() && editing != null && !editing.isEmpty() && !loading) {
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
        if (problem == null && card.equals(editing)) picture = Picture.OWN;
        answered(problem == null ? "Your picture is on the card now." : problem);
    }

    /** World thread: a late answer. In the menu while it's open, else in chat. */
    private void answered(String text) {
        loading = false;
        if (!OpenPages.isOpen(player, this)) {
            if (player.isValid()) player.sendMessage(Fr.raw(player, "[Sky Islands] " + text));
            return;
        }
        status = text;
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        fill(cmd, events);
        sendUpdate(cmd, events, false);
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
