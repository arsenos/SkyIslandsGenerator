package com.skyislands.social;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.cards.TextFit;
import com.skyislands.ui.OpenPages;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Pull #49 (Sam's drawing): the chat window at the bottom left. The mouse is free while it's open: click a tab, write, press Enter or Send. FR and EN show everything
 * with a tag in front, the other tabs only their own lines. Drag the gear under it to make it bigger; the size is remembered. Opened by Right Alt, the tab keys or
 * /chatbox ({@link ChatKeys}).
 */
public final class ChatWindow extends InteractiveCustomUIPage<ChatWindow.Data> {

    private static final String UI = "Pages/SkyIslands/";
    /** The window, compact and at its biggest. */
    static final int WIDTH = 660, HEIGHT = 300, WIDER = 440, HIGHER = 420;
    /** What stands around the messages: borders, tabs, the line of help and the box to write in. */
    private static final int AROUND = 12 + 24 + 40 + 22 + 48, TAG = 66 + 4, TEXT = 15;

    public static final class Data {
        static final String KEY_ACTION = "Action", KEY_LINE = "@Line", KEY_NUM = "@Num";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .append(new KeyedCodec<>(KEY_LINE, Codec.STRING), (d, v) -> d.line = v, d -> d.line).add()
                .append(new KeyedCodec<>(KEY_NUM, Codec.FLOAT), (d, v) -> d.num = v, d -> d.num).add()
                .build();
        String action, line;
        Float num;

        public Data() {
        }
    }

    private static final Map<UUID, ChatWindow> OPEN = new ConcurrentHashMap<>();

    private final PlayerRef player;
    private ChatTab view;
    private String said = "";
    private float size;
    /** An update is on its way already: many lines at once are one update. */
    private volatile boolean waiting;

    private ChatWindow(@Nonnull PlayerRef player, @Nonnull ChatTab view) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.player = player;
        this.view = view;
    }

    /** World thread. Opens it over whatever is open; {@code tab} null: the one they talk in. */
    public static void open(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nullable ChatTab tab) {
        ChatWindow w = new ChatWindow(player, tab == null ? ChatTabs.talks(player) : tab);
        if (tab != null) w.said = w.help(ChatTabs.pick(player, tab));
        OPEN.put(player.getUuid(), w);
        OpenPages.show(store, ref, w);
    }

    /** True while this player has it open, for the tabs on screen: they step aside. */
    static boolean isOpen(@Nonnull UUID id) {
        return OPEN.containsKey(id);
    }

    @Override
    public void onDismiss(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        OPEN.remove(player.getUuid(), this);
    }

    /** Who left is forgotten. */
    static void keep(@Nonnull java.util.Set<UUID> here) {
        OPEN.keySet().retainAll(here);
    }

    /** Any thread: this player got a line. */
    static void changed(@Nonnull PlayerRef p) {
        ChatWindow w = OPEN.get(p.getUuid());
        if (w == null || w.waiting) return;
        w.waiting = true;
        CompletableFuture.delayedExecutor(300, TimeUnit.MILLISECONDS).execute(() -> {
            w.waiting = false;
            try {
                World world = p.getWorldUuid() == null ? null : Universe.get().getWorld(p.getWorldUuid());
                if (world != null) world.execute(() -> {
                    if (!OpenPages.isOpen(p, w)) OPEN.remove(p.getUuid(), w);
                    else {
                        UICommandBuilder cmd = new UICommandBuilder();
                        w.fill(cmd);
                        w.sendUpdate(cmd, false);
                    }
                });
            } catch (RuntimeException | LinkageError e) {
                SocialStore.LOG.at(Level.FINE).withCause(e).log("[SkyIslands] The chat window wasn't updated");
            }
        });
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store) {
        OPEN.put(player.getUuid(), this);   // also when Back brings it on again
        cmd.append(UI + "ChatWindow.ui");
        Fr.ui(cmd, player, "#Send.Text", "Send", "#SizeText.Text", "Drag to resize", "#Esc.Text", "Esc closes the chat");
        for (ChatTab t : ChatTab.values()) {
            key(events, CustomUIEventBindingType.Activating, "#Off" + t.id(), "tab-" + t.name());
            key(events, CustomUIEventBindingType.Activating, "#Key" + t.id(), "tab-" + t.name());
        }
        key(events, CustomUIEventBindingType.Activating, "#Settings", "settings");
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Send", new EventData().append(Data.KEY_ACTION, "send").append(Data.KEY_LINE, "#Line.Value"), false);
        events.addEventBinding(CustomUIEventBindingType.Validating, "#Line", new EventData().append(Data.KEY_ACTION, "send").append(Data.KEY_LINE, "#Line.Value"), false);
        com.skyislands.music.MusicPage.slider(events, "#Size", Data.KEY_ACTION, Data.KEY_NUM);
        cmd.set("#TabAdmin.Visible", ChatTabs.staff(player));
        size = Math.clamp(SocialStore.player(player.getUuid().toString()).chatSize, 0, 100) / 100f;
        cmd.set("#Size.Value", size);
        grow(cmd);
        fill(cmd);
    }

    private static void key(UIEventBuilder events, CustomUIEventBindingType type, String id, String action) {
        events.addEventBinding(type, id, new EventData().append(Data.KEY_ACTION, action), false);
    }

    static int width(float size) {
        return WIDTH + Math.round(WIDER * size);
    }

    static int height(float size) {
        return HEIGHT + Math.round(HIGHER * size);
    }

    private void grow(UICommandBuilder cmd) {
        Anchor a = new Anchor();
        a.setLeft(Value.of(24));
        a.setBottom(Value.of(90));
        a.setWidth(Value.of(width(size)));
        a.setHeight(Value.of(height(size)));
        cmd.setObject("#ChatWindow.Anchor", a);
    }

    /** The tabs, the messages and the line of help. No keys are bound here, and what they are typing stays. */
    private void fill(UICommandBuilder cmd) {
        UUID id = player.getUuid();
        if (view == ChatTab.PSST) ChatLog.seen(id);
        for (ChatTab t : ChatTab.values()) {
            cmd.set("#On" + t.id() + ".Visible", t == view);
            cmd.set("#Off" + t.id() + ".Visible", t != view);
        }
        cmd.set("#OffPsst.Text", ChatLog.label(id, ChatTab.PSST));
        cmd.set("#Line.PlaceholderText", write());
        cmd.set("#Said.Text", said);
        cmd.clear("#Rows");
        List<Row> rows = rows(ChatLog.of(id, view), width(size) - 38, height(size) - AROUND);
        for (int i = 0; i < rows.size(); i++) {
            Row r = rows.get(i);
            String at = "#Rows[" + i + "]";
            cmd.append("#Rows", UI + "ChatWindowRow.ui");
            Anchor a = new Anchor();
            a.setHeight(Value.of(r.height));
            a.setBottom(Value.of(3));
            cmd.setObject(at + ".Anchor", a);
            if (r.line.tab() != null) cmd.set(at + " #Tag" + r.line.tab().id() + ".Visible", true);
            cmd.set(at + " #Who.Visible", !r.line.who().isEmpty());
            if (!r.line.who().isEmpty()) {
                cmd.set(at + " #Who.Text", r.line.who() + ":");
                Anchor w = new Anchor();
                w.setLeft(Value.of(8));
                w.setWidth(Value.of(r.who));
                w.setHeight(Value.of(26));
                cmd.setObject(at + " #Who.Anchor", w);
            }
            cmd.set(at + " #Words.Text", r.line.text());
        }
    }

    record Row(ChatLog.Line line, int who, int height) {
    }

    /** The newest messages that fit, the oldest of them first. {@code who}: the room for the name. */
    @Nonnull
    static List<Row> rows(@Nonnull List<ChatLog.Line> lines, int wide, int high) {
        List<Row> out = new ArrayList<>();
        for (int i = lines.size() - 1; i >= 0; i--) {
            ChatLog.Line l = lines.get(i);
            int who = l.who().isEmpty() ? 0 : Math.min(wide / 3, (int) Math.ceil(TextFit.wide(l.who() + ":", TEXT)) + 8);
            int room = wide - (l.tab() == null ? 0 : TAG) - (who == 0 ? 0 : who + 8) - 14;
            int h = 6 + 21 * Math.max(1, TextFit.lines(l.text(), TEXT, room));
            if (high < h + 3) {
                if (out.isEmpty()) out.add(new Row(l, who, high - 3));   // one very long message: its start
                break;
            }
            high -= h + 3;
            out.addFirst(new Row(l, who, h));
        }
        return out;
    }

    /** What the empty box says. */
    private String write() {
        PlayerRef to = view == ChatTab.PSST ? ChatTabs.partner(player) : null;
        return Fr.text(player, view == ChatTab.PSST ? to == null ? "Name, then your message..." : "Write to " + to.getUsername() + "..." : "Message " + view.label + "...");
    }

    private String help(@Nullable String english) {
        return english == null ? "" : Fr.text(player, english);
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String a = data.action == null ? "" : data.action;
        UICommandBuilder cmd = new UICommandBuilder();
        if (a.equals("slide") || a.equals("slid")) {
            if (data.num != null) size = Math.clamp(data.num, 0f, 1f);
            if (a.equals("slide")) return;   // no answer while it moves, or the last step would be lost
            SocialStore.player(player.getUuid().toString()).chatSize = Math.round(size * 100);
            SocialStore.savePlayers();
            grow(cmd);
        } else if (a.startsWith("tab-")) {
            ChatTab t = ChatTab.named(a.substring(4));
            if (t == null || t == ChatTab.ADMIN && !ChatTabs.staff(player)) return;
            view = t;
            said = help(ChatTabs.pick(player, t));
        } else if (a.equals("settings")) {
            MySettingsPage.open(player, ref, store);
            return;
        } else if (a.equals("send")) {
            String line = data.line == null ? "" : data.line.strip();
            if (line.isEmpty()) return;
            if (line.startsWith("/")) {   // a command works here too
                OpenPages.run(player, player, this, line.substring(1));
                return;
            }
            said = help(ChatTabs.written(player, view, line));
            if (said.isEmpty()) cmd.set("#Line.Value", "");
        } else return;
        fill(cmd);
        sendUpdate(cmd, false);
    }
}
