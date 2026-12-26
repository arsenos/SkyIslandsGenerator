package com.skyislands.social;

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
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.cards.Cards;
import com.skyislands.grid.IslandPlot;
import com.skyislands.moderation.ChatFilter;
import com.skyislands.protect.IslandProtection;
import com.skyislands.ui.Ask;
import com.skyislands.ui.OpenPages;

import javax.annotation.Nonnull;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.logging.Level;

/** Pull #39: the guest book of an island as a page (Island info, /i guestbook). One note per visitor; the owner and the staff can delete any. World thread. */
public final class GuestBookPage extends InteractiveCustomUIPage<GuestBookPage.Data> {

    private static final String UI = "Pages/SkyIslands/";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneId.systemDefault());

    public static final class Data {
        static final String KEY_ACTION = "Action", KEY_NOTE = "@Note";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .append(new KeyedCodec<>(KEY_NOTE, Codec.STRING), (d, v) -> d.note = v, d -> d.note).add()
                .build();
        /** "save" or "delete:<uuid of the writer>". */
        String action;
        String note;

        public Data() {
        }
    }

    private final PlayerRef player;
    private final IslandPlot plot;
    private final String me;
    /** Whose note the red window asks about, or null. */
    private String asking;

    private GuestBookPage(PlayerRef player, IslandPlot plot) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.player = player;
        this.plot = plot;
        this.me = player.getUuid().toString();
    }

    public static void open(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull IslandPlot plot) {
        OpenPages.show(store, ref, new GuestBookPage(player, plot));
    }

    private String t(String english) {
        return Fr.text(player, english);
    }

    private boolean owner() {
        return plot.ownerUuid().equals(me);
    }

    private boolean visited() {
        return SocialStore.player(me).visitedIslands.contains(plot.id()) || IslandProtection.isMember(plot, me);
    }

    private boolean mayDelete(GuestBook.Note n) {
        return n.by().equals(me) || owner() || IslandProtection.isAdmin(player);
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store) {
        asking = null;
        cmd.append(UI + "GuestBookPage.ui");
        String island = Visits.nameOf(plot);
        cmd.set("#PageTitle.Text", t("Guest book") + ": " + (island == null ? plot.ownerName() : island));
        Fr.ui(cmd, player, "#NoteLabel.Text", "Your note");
        OpenPages.keys(cmd, events, player);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Save",
                new EventData().append(Data.KEY_ACTION, "save").append(Data.KEY_NOTE, "#NoteInput.Value"), false);
        GuestBook.Note mine = GuestBook.by(plot.id(), me);
        if (mine != null) cmd.set("#NoteInput.Value", mine.text());
        notes(cmd, events);
        faces(store.getExternalData().getWorld());
    }

    /** The notes and everything that depends on them. */
    private void notes(UICommandBuilder cmd, UIEventBuilder events) {
        List<GuestBook.Note> all = GuestBook.of(plot.id());
        boolean mine = GuestBook.by(plot.id(), me) != null, write = !owner() && visited();
        cmd.set("#Hint.Text", t(owner() ? "Your visitors write here. You can delete a note you don't like."
                : write ? "One note each, up to 140 letters. You can change yours any time." : "Visit this island first, then you can sign its guest book."));
        cmd.set("#Write.Visible", write);
        cmd.set("#Save.Visible", write);
        cmd.set("#Save.Text", t(mine ? "Change my note" : "Sign the guest book"));
        cmd.clear("#Notes");
        if (all.isEmpty()) {
            cmd.append("#Notes", UI + "GuestBookNote.ui");
            cmd.set("#Notes[0] #Name.Text", t("No notes yet"));
            cmd.set("#Notes[0] #Text.Text", t(write ? "Be the first to write one!" : "The first visitor who writes one shows here."));
        }
        for (int i = 0; i < all.size(); i++) {
            GuestBook.Note n = all.get(i);
            String at = "#Notes[" + i + "]";
            cmd.append("#Notes", UI + "GuestBookNote.ui");
            cmd.set(at + " #Name.Text", n.name() + "  |  " + DAY.format(Instant.ofEpochMilli(n.at())));
            cmd.set(at + " #Text.Text", n.text());
            if (!mayDelete(n)) continue;
            cmd.set(at + " #Delete.Visible", true);
            cmd.set(at + " #Delete.Text", t("Delete"));
            events.addEventBinding(CustomUIEventBindingType.Activating, at + " #Delete", new EventData().append(Data.KEY_ACTION, "delete:" + n.by()), false);
        }
    }

    /** Each writer's picture, when it's there. A late one only goes on the row that still is that writer's. */
    private void faces(World world) {
        for (GuestBook.Note n : GuestBook.of(plot.id())) {
            Cards.showFace(player, n.by(), picture -> world.execute(() -> {
                if (!player.isValid() || !OpenPages.isOpen(player, this)) return;
                List<GuestBook.Note> now = GuestBook.of(plot.id());
                for (int i = 0; i < now.size(); i++) {
                    if (!now.get(i).by().equals(n.by())) continue;
                    UICommandBuilder up = new UICommandBuilder();
                    up.set("#Notes[" + i + "] #Face.Background", picture);
                    up.set("#Notes[" + i + "] #Nobody.Visible", false);
                    sendUpdate(up, new UIEventBuilder(), false);
                }
            }));
        }
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String a = data.action == null ? "" : data.action;
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        if (asking != null) {   // the red window is up: only its keys and the X
            if (a.equals("close")) {
                OpenPages.nav(player, this, a);
                return;
            }
            if (!a.equals(Ask.YES) && !a.equals(Ask.NO)) return;
            String who = asking;
            asking = null;
            Ask.hide(cmd);
            if (a.equals(Ask.YES)) delete(who, cmd, events, store);
            sendUpdate(cmd, events, false);
            return;
        }
        if (OpenPages.nav(player, this, a)) return;
        if (a.equals("save")) {
            String said = save(data.note);
            if (said == null) {
                notes(cmd, events);
                said = "Your note is in the guest book. Thank you!";
                faces(store.getExternalData().getWorld());
            }
            cmd.set("#StatusText.Text", t(said));
        } else if (a.startsWith("delete:")) {
            asking = a.substring(7);
            Ask.show(cmd, events, player, false, "Delete this note?", "It's gone for good.", "Delete", null, "Keep it");
        } else {
            return;
        }
        sendUpdate(cmd, events, false);
    }

    /** Null when the note is saved, else why not. The rules are asked again here: the page may be open since long. */
    private String save(String typed) {
        if (owner() || !visited()) return "Visit this island first, then you can sign its guest book.";
        String text = GuestBook.clean(typed);
        if (text.length() < 2) return "Write a few words first.";
        text = ChatFilter.checkedLine(player, text);   // the same rules as the chat: muted, too fast, bad words
        if (text == null) return "This note can't be saved now. The chat says why.";
        try {
            boolean first = GuestBook.write(plot.id(), new GuestBook.Note(me, player.getUsername(), GuestBook.clean(text), System.currentTimeMillis()));
            PlayerRef owner = first ? IslandService.onlinePlayer(plot.ownerUuid()) : null;
            if (owner != null) Notice.VISITOR.show(owner, player.getUsername() + " signed your guest book.");
            return null;
        } catch (IOException e) {
            SocialStore.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save guestbook.json");
            return "This didn't work. Try again in a moment.";
        }
    }

    private void delete(String who, UICommandBuilder cmd, UIEventBuilder events, Store<EntityStore> store) {
        GuestBook.Note n = GuestBook.by(plot.id(), who);
        if (n == null || !mayDelete(n)) return;
        try {
            GuestBook.remove(plot.id(), who);
            notes(cmd, events);
            if (who.equals(me)) cmd.set("#NoteInput.Value", "");
            cmd.set("#StatusText.Text", t("The note is deleted."));
            faces(store.getExternalData().getWorld());
        } catch (IOException e) {
            SocialStore.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save guestbook.json");
        }
    }

    /** /i guestbook: the book of the island you stand on. */
    public static final class Command extends AbstractPlayerCommand {
        public Command() {
            super("guestbook", "Read and sign the guest book of the island you stand on");
            setPermissionGroup(GameMode.Adventure);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            IslandPlot under = Chat.islandUnder(player);
            if (under == null || under.isStarter()) Notice.VISITOR.show(player, "Stand on somebody's island to see its guest book.");
            else open(player, ref, store, under);
        }
    }
}
