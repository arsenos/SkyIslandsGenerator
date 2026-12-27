package com.skyislands.social;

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
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.ui.OpenPages;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Pull #51 (Sam's drawing): the chat with the mouse free, opened by T ({@link ChatKeys}) and ready to type. It lies exactly over the chat on the screen
 * ({@link ChatLine}) and looks the same. The tabs turn on and off, as many as you like; the gold key picks the chat you talk in; the wheel and the bar on the right go
 * back in what was said; the two small arrows change the width and the height; the gear opens {@link ChatSettingsPage}.
 *
 * <p>Enter sends and closes, like Hytale's own chat; an empty Enter or Esc only closes; the Send key keeps it open.
 */
public final class ChatWindow extends InteractiveCustomUIPage<ChatWindow.Data> {

    public static final class Data {
        static final String KEY_ACTION = "Action", KEY_LINE = "@Line";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .append(new KeyedCodec<>(KEY_LINE, Codec.STRING), (d, v) -> d.line = v, d -> d.line).add()
                .build();
        String action, line;

        public Data() {
        }
    }

    /** At most this many messages are in the list, and how many more may come under them before it's made anew. */
    private static final int MANY = 60, MORE = 60;
    /** The Enter that opened or closed the chat must not count a second time. */
    static final long ENTER_MS = 400L;
    /** The game may send one press twice. */
    private static final long TWICE_MS = 120L;

    private static final Map<UUID, ChatWindow> OPEN = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> CLOSED = new ConcurrentHashMap<>();

    private final PlayerRef player;
    /** Only while they picked PSST! without anybody to write to: the first word is the name. */
    @Nullable
    private ChatTab talk;
    private String said = "", typed = "";
    private boolean list;
    private long opened;
    private String pressed = "";
    private long pressedAt;
    /** What stands in #Rows: how many, and the last of them. */
    private int rows;
    private ChatLog.Line last;
    private ChatRows.Look look;
    /** An update is on its way already: many lines at once are one update. */
    private volatile boolean waiting;

    private ChatWindow(@Nonnull PlayerRef player) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.player = player;
    }

    /** World thread. Opens it over whatever is open; {@code tab} null: they keep talking where they do. */
    public static void open(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nullable ChatTab tab) {
        ChatWindow w = new ChatWindow(player);
        if (tab != null) w.pick(tab);
        w.keptWords();
        OPEN.put(player.getUuid(), w);
        OpenPages.show(store, ref, w);
        ChatLine.look(player);   // the one on the screen steps aside
    }

    /** World thread: with the start of a command in the box, from All commands. False when Hytale's own box is the one to write in. */
    public static boolean write(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull String start) {
        if (ChatMode.now() != ChatMode.OURS) return false;
        ChatWindow w = new ChatWindow(player);
        w.typed = start;
        OPEN.put(player.getUuid(), w);
        OpenPages.show(store, ref, w);
        return true;
    }

    /** What they wrote in Hytale's box and haven't sent yet: it waits here when they leave the guide with Esc. */
    private static final Map<UUID, String> KEPT = new ConcurrentHashMap<>();

    /**
     * Any thread: Pull #52 (Sam): somebody wrote in Hytale's chat box. True: the line goes nowhere, the guide opens, and Back leads to our chat with their words in it.
     * False: it may go on like any line (Hytale's chat is the one to write in, a film runs, or they are between two worlds).
     */
    public static boolean wrongBox(@Nonnull PlayerRef player, @Nonnull String line) {
        if (ChatMode.now() != ChatMode.OURS || com.skyislands.film.Films.busy(player.getUuid())) return false;
        World world = player.getWorldUuid() == null ? null : Universe.get().getWorld(player.getWorldUuid());
        if (world == null) return false;
        KEPT.put(player.getUuid(), line);
        try {
            world.execute(() -> {
                player.sendMessage(Tone.NO.raw(player, "Wrong chat! Press T for ours. Your words are waiting there."));
                Ref<EntityStore> ref = player.getReference();
                if (OpenPages.anyOpen(player) || ref == null || !ref.isValid()) return;
                ChatWindow w = new ChatWindow(player);
                w.keptWords();
                OpenPages.showOver(ref.getStore(), ref, new ChatKeyPage(player), w);
            });
            return true;
        } catch (RuntimeException e) {   // the world is closing
            KEPT.remove(player.getUuid());
            return false;
        }
    }

    /** The words from Hytale's box, when there are any. They stay in {@link #KEPT} until this window is on the screen. */
    private void keptWords() {
        String words = KEPT.get(player.getUuid());
        if (words == null) return;
        typed = words;
        said = help("That was the old chat. Your words are here now: press Enter to send them. Next time, press T.");
    }

    /** True while this player has it open: the chat on the screen steps aside. */
    static boolean isOpen(@Nonnull UUID id) {
        return OPEN.containsKey(id);
    }

    /** True right after it was closed: the Enter that did it must not open it again. */
    static boolean justClosed(@Nonnull UUID id) {
        return System.currentTimeMillis() - CLOSED.getOrDefault(id, 0L) < ENTER_MS;
    }

    @Override
    public void onDismiss(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        if (!OPEN.remove(player.getUuid(), this)) return;
        CLOSED.put(player.getUuid(), System.currentTimeMillis());
        ChatTabs.touched(player.getUuid());
        ChatLine.look(player);
    }

    /** Who left is forgotten. */
    static void keep(@Nonnull java.util.Set<UUID> here) {
        OPEN.keySet().retainAll(here);
        CLOSED.keySet().retainAll(here);
        KEPT.keySet().retainAll(here);
    }

    /** Any thread: this player got a line. */
    static void changed(@Nonnull PlayerRef p) {
        ChatWindow w = OPEN.get(p.getUuid());
        if (w == null || w.waiting) return;
        w.waiting = true;
        CompletableFuture.delayedExecutor(100, TimeUnit.MILLISECONDS).execute(() -> {
            w.waiting = false;
            try {
                World world = p.getWorldUuid() == null ? null : Universe.get().getWorld(p.getWorldUuid());
                if (world != null) world.execute(() -> {
                    if (!OpenPages.isOpen(p, w)) OPEN.remove(p.getUuid(), w);
                    else {
                        UICommandBuilder cmd = new UICommandBuilder();
                        w.fill(cmd, false);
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
        KEPT.remove(player.getUuid());
        opened = System.currentTimeMillis();
        list = false;
        cmd.append(ChatRows.UI + "ChatWindow.ui");
        Fr.ui(cmd, player, "#Send.Text", "Send", "#Settings.TooltipText", "Chat settings", "#GearHintText.Text", "Your chat settings");
        for (ChatTab t : ChatTab.values()) {   // each key says what the player wants, never just "the other way": one press may come twice
            key(events, CustomUIEventBindingType.Activating, "#Off" + t.id(), "on-" + t.name());
            key(events, CustomUIEventBindingType.Activating, "#On" + t.id(), "off-" + t.name());
            key(events, CustomUIEventBindingType.Activating, "#Say" + t.id(), "say-" + t.name());
        }
        key(events, CustomUIEventBindingType.Activating, "#Talk", "talk");
        key(events, CustomUIEventBindingType.Activating, "#High", "high");
        key(events, CustomUIEventBindingType.Activating, "#Wide", "wide");
        key(events, CustomUIEventBindingType.MouseEntered, "#Settings", "gear-in");
        key(events, CustomUIEventBindingType.MouseExited, "#Settings", "gear-out");
        line(events, CustomUIEventBindingType.Activating, "#Settings", "settings");   // with what they were writing, so it's there again after Back
        line(events, CustomUIEventBindingType.Activating, "#Send", "send");
        line(events, CustomUIEventBindingType.Validating, "#Line", "enter");
        cmd.set("#Line.Value", typed);
        cmd.set("#GearHint.Visible", !SocialStore.player(player.getUuid().toString()).chatGearKnown);
        fill(cmd, true);
    }

    private static void key(UIEventBuilder events, CustomUIEventBindingType type, String id, String action) {
        events.addEventBinding(type, id, new EventData().append(Data.KEY_ACTION, action), false);
    }

    private static void line(UIEventBuilder events, CustomUIEventBindingType type, String id, String action) {
        events.addEventBinding(type, id, new EventData().append(Data.KEY_ACTION, action).append(Data.KEY_LINE, "#Line.Value"), false);
    }

    /** The tabs, the messages and the line of help. No keys are bound here, and what they are typing stays. {@code anew}: all messages again, else only the new ones. */
    private void fill(UICommandBuilder cmd, boolean anew) {
        UUID id = player.getUuid();
        if (ChatRead.reads(id, ChatTab.PSST)) ChatLog.seen(id);
        ChatRows.Look now = ChatRows.Look.of(id);
        if (!now.equals(look) || anew) now.draw(cmd);
        anew |= !now.equals(look);
        look = now;
        ChatRows.Tabs.of(player, talk, look.wide()).draw(cmd);
        ChatTab at = talk == null ? ChatTabs.talks(player) : talk;
        boolean staff = ChatTabs.staff(player), french = Fr.isFrench(player);
        for (ChatTab t : ChatTab.values()) {
            if (french && !t.french.equals(t.label)) {
                cmd.set("#Say" + t.id() + ".Text", t.french);
                cmd.set("#SayNowText" + t.id() + ".Text", t.french);
            }
            cmd.set("#Say" + t.id() + ".Visible", t != at);
            cmd.set("#SayNow" + t.id() + ".Visible", t == at);
            cmd.set("#SayBox" + t.id() + ".Visible", staff || t != ChatTab.WORLD && t != ChatTab.ADMIN);   // only the staff writes there
        }
        cmd.set("#SayList.Visible", list);
        cmd.set("#Line.PlaceholderText", write(at));
        cmd.set("#Said.Text", said);

        List<ChatLog.Line> lines = ChatRead.of(id);
        int from = anew || last == null ? -1 : same(lines, last);
        if (from < 0 || rows + lines.size() - from - 1 > MANY + MORE) {
            cmd.clear("#Rows");
            rows = 0;
            from = Math.max(0, lines.size() - MANY) - 1;
        }
        int wide = ChatSize.rowsWide(look.wide());
        for (int i = from + 1; i < lines.size(); i++) ChatRows.add(cmd, rows++, ChatRows.row(lines.get(i), wide, look.font()), look.font(), look.dark(), false, Fr.isFrench(player));
        last = lines.isEmpty() ? null : lines.getLast();
    }

    /** Where this very line is, or -1. */
    private static int same(List<ChatLog.Line> lines, ChatLog.Line l) {
        for (int i = lines.size() - 1; i >= 0; i--) if (lines.get(i) == l) return i;
        return -1;
    }

    /** What the empty box says. */
    private String write(ChatTab at) {
        PlayerRef to = at == ChatTab.PSST ? ChatTabs.partner(player) : null;
        return Fr.text(player, at == ChatTab.PSST ? to == null ? "Name, then your message..." : "Write to " + to.getUsername() + "..." : "Message " + (talk == null && ChatTabs.both(player) ? "FR+EN" : at.word(Fr.isFrench(player))) + "...");
    }

    private String help(@Nullable String english) {
        return english == null || english.isEmpty() ? "" : Fr.text(player, english);
    }

    /** Talk there from now on. PSST! with nobody to write to yet: the first word they write is the name. */
    private void pick(ChatTab t) {
        talk = null;
        String no = ChatTabs.pick(player, t);
        if (no != null && t == ChatTab.PSST) talk = t;
        said = help(no);
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String a = data.action == null ? "" : data.action;
        long now = System.currentTimeMillis();
        if (a.equals(pressed) && now - pressedAt < TWICE_MS) return;
        pressed = a;
        pressedAt = now;
        UICommandBuilder cmd = new UICommandBuilder();
        if (a.startsWith("gear-")) {
            cmd.set("#Turn.Visible", a.equals("gear-in"));
            sendUpdate(cmd, false);
            return;
        }
        SocialStore.PlayerData d = SocialStore.player(player.getUuid().toString());
        boolean anew = false;
        switch (a) {
            case "talk" -> list = !list;
            case "high" -> d.chatHigh = ChatSize.next(ChatSize.step(d.chatHigh, ChatSize.NORMAL_HIGH));
            case "wide" -> d.chatWide = ChatSize.next(ChatSize.step(d.chatWide, ChatSize.NORMAL_WIDE));
            case "settings" -> {
                typed = data.line == null ? "" : data.line;
                if (!d.chatGearKnown) {
                    d.chatGearKnown = true;
                    SocialStore.savePlayers();
                }
                ChatSettingsPage.open(player, ref, store);
                return;
            }
            case "send", "enter" -> {
                if (!send(cmd, data.line == null ? "" : data.line.strip(), a.equals("enter"), now)) return;
            }
            default -> {
                ChatTab t = a.startsWith("say-") ? ChatTab.named(a.substring(4)) : null;
                if (t != null) {
                    if (t == ChatTab.ADMIN && !ChatTabs.staff(player)) return;
                    pick(t);
                    list = false;
                } else {
                    String read = ChatRead.press(player, a);
                    if (read == null) return;
                    said = help(read);
                }
                anew = true;   // other messages may show now
            }
        }
        if (a.equals("high") || a.equals("wide")) SocialStore.savePlayers();
        fill(cmd, anew);
        sendUpdate(cmd, false);
    }

    /** False when there's nothing left to show: it's closed, or a command does the rest. */
    private boolean send(UICommandBuilder cmd, String line, boolean enter, long now) {
        if (line.isEmpty()) {
            if (enter && now - opened >= ENTER_MS) OpenPages.close(player, this);
            return false;
        }
        if (line.startsWith("/")) {   // a command works here too
            OpenPages.run(player, player, this, line.substring(1));
            return false;
        }
        said = help(ChatTabs.written(player, talk == null ? ChatTabs.talks(player) : talk, line));
        if (!said.isEmpty()) return true;   // not sent: it stays open and says why
        talk = null;
        if (enter) {
            OpenPages.close(player, this);
            return false;
        }
        cmd.set("#Line.Value", "");
        return true;
    }
}
