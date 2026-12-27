package com.skyislands.ui;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.protocol.packets.interface_.OpenChatWithCommand;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.cards.TextFit;
import com.skyislands.command.CommandGuide;
import com.skyislands.social.Fr;

import javax.annotation.Nonnull;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

/**
 * Pull #30 (Sam, Dec 25): every command the player may use, one per line, in groups. A click on a line opens a pop-up with the whole
 * explanation. A command that needs nothing more runs from its key; one with a word to fill in is written in the chat box.
 */
public final class CommandsPage extends InteractiveCustomUIPage<CommandsPage.Data> implements com.skyislands.ui.OpenPages.Steps {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final String UI = "Pages/SkyIslands/";

    /** What a click sends back. */
    public static final class Data {
        static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>("Action", Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        String action;
    }

    private final PlayerRef player;
    private final CommandGuide guide = CommandGuide.get();
    private String group;
    /** The command in the pop-up, or null. */
    private CommandGuide.Entry shown;
    /** The form that waits for its "are you sure?", or -1. */
    private int sure = -1;
    private boolean gone;

    private CommandsPage(@Nonnull PlayerRef player) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.player = player;
    }

    /** Any thread. */
    public static void open(@Nonnull PlayerRef player) {
        World world = player.getWorldUuid() == null ? null : Universe.get().getWorld(player.getWorldUuid());
        if (world == null) return;
        world.execute(() -> {
            try {
                Ref<EntityStore> ref = player.getReference();
                if (!player.isValid() || ref == null || !ref.isValid()) return;
                OpenPages.show(ref.getStore(), ref, new CommandsPage(player));
            } catch (RuntimeException | LinkageError e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] The All commands page couldn't open");
            }
        });
    }

    @Override
    public String step() {
        return group == null ? "" : group;
    }

    @Override
    public void goTo(@Nonnull String step, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        group = step;
        redraw();
    }

    private void redraw() {
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        list(cmd, events);
        sendUpdate(cmd, events, false);
    }

    private String t(String english) {
        return Fr.text(player, english);
    }

    private static void bind(UIEventBuilder events, String id, String action) {
        events.addEventBinding(CustomUIEventBindingType.Activating, id, new EventData().append("Action", action), false);
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                      @Nonnull Store<EntityStore> store) {
        gone = false;   // Back can bring this page again
        shown = null;
        sure = -1;
        cmd.append(UI + "CommandsPage.ui");
        Fr.ui(cmd, player, "#PageTitle.Text", "All commands", "#WordsTitle.Text", "What to type", "#Shut.Text", "Close");
        cmd.set("#Hint.Text", t("Click a command to read all about it. Its key runs it, or writes it in the chat when something is missing."));
        OpenPages.keys(cmd, events, player);
        bind(events, "#Shut", "shut");
        bind(events, "#PopX", "shut");
        list(cmd, events);
    }

    /** The groups on the left and the commands of the picked one. */
    private void list(UICommandBuilder cmd, UIEventBuilder events) {
        boolean fr = Fr.isFrench(player);
        Map<String, String> groups = guide.groups(player, fr);
        if (!groups.containsKey(group)) group = groups.isEmpty() ? "" : groups.keySet().iterator().next();
        cmd.clear("#Groups");
        int i = 0;
        for (Map.Entry<String, String> g : groups.entrySet()) {
            String at = "#Groups[" + i++ + "]";
            boolean picked = g.getKey().equals(group);
            cmd.append("#Groups", UI + "ChecklistCat.ui");
            Clock.tab(cmd, at + " #Cat", g.getValue(), picked);
            bind(events, at + (picked ? " #CatOn" : " #Cat"), "group:" + g.getKey());
        }
        cmd.set("#GroupPlate #Title.Text", groups.getOrDefault(group, ""));
        cmd.clear("#Rows");
        int n = 0;
        List<CommandGuide.Entry> all = guide.entries();
        for (int k = 0; k < all.size(); k++) {
            CommandGuide.Entry e = all.get(k);
            if (!guide.in(e, group) || !guide.may(player, e)) continue;
            String at = "#Rows[" + n++ + "]";
            cmd.append("#Rows", UI + "CommandRow.ui");
            cmd.set(at + " #Name.Text", e.name(fr));
            cmd.set(at + " #Info.Text", e.about(fr));
            bind(events, at + " #Pick", "more:" + k);
            String key = at + (e.forms().get(0).ready() ? " #Run" : " #Write");
            cmd.set(key + ".Text", t(e.forms().get(0).ready() ? "Run" : "Write"));
            cmd.set(key + ".Visible", true);
            bind(events, key, "do:" + k + ":0");
        }
    }

    /** The pop-up: everything about one command, with a key for each way to write it. */
    private void pop(UICommandBuilder cmd, UIEventBuilder events) {
        cmd.set("#Pop.Visible", shown != null);
        cmd.set("#Gears.Visible", shown == null);
        if (shown == null) return;
        boolean fr = Fr.isFrench(player);
        int k = guide.entries().indexOf(shown);
        cmd.set("#PopName.Text", shown.name(fr));
        cmd.set("#PopAbout.Text", shown.about(fr));
        cmd.set("#PopMore.Text", shown.more(fr));
        cmd.set("#PopHint.Text", sure < 0 ? "" : t("Are you sure? Press the red key to do it."));
        cmd.clear("#Forms");
        int n = 0;
        for (CommandGuide.Form f : shown.forms()) {
            String at = "#Forms[" + n + "]";
            cmd.append("#Forms", UI + "CommandForm.ui");
            cmd.set(at + " #Form.Text", shown.shown(f, fr));
            String what = fr ? f.fr() : f.en();
            cmd.set(at + " #What.Text", what.isEmpty() ? shown.about(fr) : fr ? com.skyislands.command.FrenchCommands.in(what) : what);
            boolean red = sure == n;
            String key = at + (!f.ready() ? " #Write" : red ? " #Sure" : " #Run");
            cmd.set(key + ".Text", t(!f.ready() ? "Write in the chat" : red ? "Yes, do it" : "Run"));
            cmd.set(key + ".Visible", true);
            bind(events, key, "do:" + k + ":" + n);
            n++;
        }
        cmd.clear("#Words");
        List<CommandGuide.Word> words = shown.words(fr);
        cmd.set("#WordsBox.Visible", !words.isEmpty());
        for (int i = 0; i < words.size(); i++) note(cmd, "#Words", i, words.get(i).shown(), words.get(i).means());
        cmd.clear("#Notes");
        int i = 0;
        if (!shown.example().isEmpty()) note(cmd, "#Notes", i++, t("For example"), shown.example(fr));
        if (!shown.also().isEmpty()) note(cmd, "#Notes", i++, t("Same as"), shown.also(fr));
        note(cmd, "#Notes", i, t("Who can use it"), shown.who(fr));
    }

    private static void note(UICommandBuilder cmd, String in, int i, String word, String means) {
        cmd.append(in, UI + (TextFit.lines(means, 17, 640) > 1 ? "CommandNoteTall.ui" : "CommandNote.ui"));
        cmd.set(in + "[" + i + "] #Word.Text", word);
        cmd.set(in + "[" + i + "] #Means.Text", means);
    }

    private void show(CommandGuide.Entry e, int ask) {
        shown = e;
        sure = ask;
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        pop(cmd, events);
        sendUpdate(cmd, events, false);
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        String a = data.action;
        if (gone || a == null) return;   // a double click would run the command twice
        if (a.equals("shut") || a.equals("back") && shown != null) {
            show(null, -1);
            return;
        }
        if (OpenPages.nav(player, this, a)) {
            gone = !OpenPages.isOpen(player, this);   // Back can stay on this page: the group before
            return;
        }
        String[] w = a.split(":");
        if (w[0].equals("group") ? w.length != 2 : !a.matches("more:\\d{1,4}|do:\\d{1,4}:\\d")) return;
        if (w[0].equals("group") && shown == null) {
            String was = step();
            group = w[1];
            OpenPages.stepped(this, was);
            redraw();
            return;
        }
        int k = w[0].equals("group") ? -1 : Integer.parseInt(w[1]);
        CommandGuide.Entry e = k < 0 || k >= guide.entries().size() ? null : guide.entries().get(k);
        if (e == null || shown != null && shown != e || !guide.may(player, e)) return;   // nothing under the pop-up answers
        if (w[0].equals("more")) show(e, -1);
        else if (Integer.parseInt(w[2]) < e.forms().size()) use(e, Integer.parseInt(w[2]));
    }

    /** Runs a form, asks first, or writes its start in the chat box. Running it checks the player's rights once more, as typing does. */
    private void use(CommandGuide.Entry e, int n) {
        CommandGuide.Form f = e.forms().get(n);
        if (!f.ready()) {
            gone = true;
            Ref<EntityStore> ref = player.getReference();   // Pull #51: in our chat, which takes the place of this page
            if (ref != null && ref.isValid() && com.skyislands.social.ChatWindow.write(player, ref, ref.getStore(), e.start(f, Fr.isFrench(player)))) return;
            OpenPages.close(player, this);
            player.getPacketHandler().write(new OpenChatWithCommand(e.start(f, Fr.isFrench(player))));
        } else if (e.ask() && sure != n) {
            show(e, n);
        } else {
            gone = true;
            OpenPages.run(player, player, this, f.write().substring(1));
        }
    }
}
