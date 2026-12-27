package com.skyislands.social;

import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.skyislands.cards.TextFit;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Pull #51: what the chat on the screen ({@link ChatLine}) and the chat with the mouse free ({@link ChatWindow}) have in common: the look, the tabs and the messages. */
final class ChatRows {

    static final String UI = "Pages/SkyIslands/";
    /** Small, normal, big. The files are ChatRow13.ui, ChatRow15.ui and ChatRow18.ui. */
    static final int[] FONTS = {13, 15, 18};

    private ChatRows() {
    }

    /** One message, ready to draw. {@code words}: where the words start; {@code height}: with every line of it; {@code top}: the room above it (only the first of {@link #fitting}).
     * {@code said}: the words it shows, {@code shift}: where they start; {@code start}: with its tag and name. They differ only for one that is cut off at the top. */
    record Row(@Nonnull ChatLog.Line line, int who, int words, int height, int top, String said, int shift, boolean start) {
        Row under(int room) {
            return new Row(line, who, words, height, room, said, shift, start);
        }
    }

    static Row row(ChatLog.Line l, int wide, int font) {
        int tag = l.tab() == null ? 0 : font * 61 / 15 + 4;
        int who = l.who().isEmpty() ? 0 : Math.min(wide / 3, (int) Math.ceil(TextFit.wide(l.who() + ":", font)) + 4);
        int words = 8 + tag + (who == 0 ? 0 : who + 6), line = font * 7 / 5;
        return new Row(l, who, words, 6 + line * Math.max(1, TextFit.lines(l.text(), font, wide - words - 10)), 0, l.text(), 3, true);
    }

    /** Pull #55 (Sam: "blue message disappears"): what of a message still shows in the {@code room} left above the others: its end, on the same spot as in the open chat. */
    private static Row cut(Row r, int room, int wide, int font) {
        int high = room - 3, line = font * 7 / 5, all = (r.height - 6) / line, lines = Math.min(all, (high + 3) / line);
        String said = lines == 0 ? "" : lines == all ? r.said : TextFit.end(r.said, font, wide - r.words - 10, lines);
        return new Row(r.line, r.who, r.words, high, 0, said, high - 3 - lines * line, lines == all);
    }

    /** The newest messages that fit, the oldest of them first. When older ones don't fit, the next one shows what there is room for, and the last one stands at the very bottom, just like in the open chat, which is scrolled down (Pull #54). */
    @Nonnull
    static List<Row> fitting(@Nonnull List<ChatLog.Line> lines, int wide, int high, int font) {
        List<Row> out = new ArrayList<>();
        for (int i = lines.size() - 1; i >= 0; i--) {
            Row r = row(lines.get(i), wide, font);
            if (high < r.height + 3) {
                if (out.isEmpty()) out.add(new Row(r.line, r.who, r.words, high - 3, 0, r.said, 3, true));   // one very long message: its start
                else if (high > 3) out.addFirst(cut(r, high, wide, font));
                else out.addFirst(out.removeFirst().under(high));
                break;
            }
            high -= r.height + 3;
            out.addFirst(r);
        }
        return out;
    }

    /** The end of the name of a .ui file for this step of the fade (ChatLine.fade). */
    static String step(int fade) {
        return fade == 0 ? "" : "Fade" + fade;
    }

    /** Puts a message under the others in {@code #Rows}, as number {@code i}. */
    static void add(@Nonnull UICommandBuilder cmd, int i, @Nonnull Row r, int font, int dark, int fade, boolean french) {
        String at = "#Rows[" + i + "]";
        cmd.append("#Rows", UI + "ChatRow" + font + step(fade) + ".ui");
        Anchor a = new Anchor();
        a.setHeight(Value.of(r.height));
        a.setBottom(Value.of(3));
        if (r.top > 0) a.setTop(Value.of(r.top));
        cmd.setObject(at + ".Anchor", a);
        int back = dark == 0 ? 0 : dark <= 30 ? 1 : dark <= 60 ? 2 : 3;
        if (back > 0) cmd.set(at + " #Back" + back + ".Visible", true);
        int line = font * 7 / 5;
        ChatTab tab = r.line.tab();
        if (tab != null && r.start) {
            if (r.shift != 3) cmd.setObject(at + " #Tag" + tab.id() + ".Anchor", place(8, r.shift, font * 61 / 15, line));
            cmd.set(at + " #Tag" + tab.id() + ".Visible", true);
            if (french && !tab.french.equals(tab.label)) cmd.set(at + " #Tag" + tab.id() + ".Text", "[" + tab.french + "]");   // the .ui file has the English
        }
        if (r.who > 0 && r.start) {
            cmd.set(at + " #Who.Text", r.line.who() + ":");
            cmd.setObject(at + " #Who.Anchor", place(r.words - 6 - r.who, r.shift, r.who, line));
        }
        cmd.set(at + " #Words.Text", r.said);
        if (r.line.color() != null && fade == 0) cmd.set(at + " #Words.Style.TextColor", r.line.color());
        Anchor w = new Anchor();
        w.setLeft(Value.of(r.words));
        w.setRight(Value.of(4));
        w.setTop(Value.of(r.shift));
        w.setBottom(Value.of(0));
        cmd.setObject(at + " #Words.Anchor", w);
    }

    static Anchor place(int left, int top, int width, int height) {
        Anchor a = new Anchor();
        a.setLeft(Value.of(left));
        a.setTop(Value.of(top));
        a.setWidth(Value.of(width));
        a.setHeight(Value.of(height));
        return a;
    }

    // ------------------------------------------------------------------ the look

    /** How this player's chat looks. */
    record Look(int wide, int high, int font, int dark, int left, int bottom) {
        static Look of(@Nonnull UUID id) {
            SocialStore.PlayerData d = SocialStore.player(id.toString());
            SocialConfig c = SocialConfig.get();
            return new Look(ChatSize.step(d.chatWide, ChatSize.NORMAL_WIDE), ChatSize.step(d.chatHigh, ChatSize.NORMAL_HIGH), FONTS[Math.clamp(d.chatText == null ? 1 : d.chatText, 0, 2)],
                    Math.clamp(d.chatDark == null ? 70 : d.chatDark, 0, 100) / 10 * 10,
                    Math.max(0, c.chatLeft - ChatSize.LEFT), Math.max(0, (ChatMode.now() == ChatMode.HYTALE ? c.chatBottomAboveHytale : c.chatBottom) - ChatSize.BOTTOM));
        }

        /** The size, the place of the two arrows and the dark behind the messages. */
        void draw(@Nonnull UICommandBuilder cmd) {
            Anchor a = new Anchor();
            a.setLeft(Value.of(left));
            a.setBottom(Value.of(bottom));
            a.setWidth(Value.of(ChatSize.width(wide)));
            a.setHeight(Value.of(ChatSize.height(high)));
            cmd.setObject("#Chat.Anchor", a);
            int[] up = ChatSize.up(wide), side = ChatSize.side(wide, high);
            cmd.setObject("#High.Anchor", place(up[0], up[1], ChatSize.KEY, ChatSize.KEY));
            cmd.setObject("#Wide.Anchor", place(side[0], side[1], ChatSize.KEY, ChatSize.KEY));
            for (int i = 1; i <= 10; i++) cmd.set("#Dark" + i + ".Visible", dark == i * 10);
        }
    }

    /** What the tabs and the gold key show. */
    record Tabs(int on, boolean staff, @Nonnull String psst, @Nonnull ChatTab talk, @Nonnull String talkText, boolean narrow, boolean french) {
        static Tabs of(@Nonnull com.hypixel.hytale.server.core.universe.PlayerRef p, @Nullable ChatTab talk, int wide) {
            boolean staff = ChatTabs.staff(p);
            int on = 0;
            for (ChatTab t : ChatTab.values()) if (ChatRead.reads(p.getUuid(), t)) on |= 1 << t.ordinal();
            ChatTab at = talk == null ? ChatTabs.talks(p) : talk;
            boolean french = Fr.isFrench(p);
            return new Tabs(on, staff, ChatLog.label(p.getUuid(), ChatTab.PSST), at, talk == null && ChatTabs.both(p) ? "FR+EN" : at.word(french), wide == 0, french);
        }

        void draw(@Nonnull UICommandBuilder cmd) {
            for (ChatTab t : ChatTab.values()) {
                boolean lit = (on & 1 << t.ordinal()) != 0;
                cmd.set("#On" + t.id() + "Tab.Visible", lit);
                cmd.set("#Off" + t.id() + "Tab.Visible", !lit);
                cmd.set("#Gem" + t.id() + ".Visible", t == talk);
                cmd.set("#OnGem" + t.id() + ".Visible", !narrow);   // no room for the crystals beside the words
                cmd.set("#OffGem" + t.id() + ".Visible", !narrow);
                for (int k = 0; k < 2; k++) {
                    Anchor a = new Anchor();
                    a.setLeft(Value.of(narrow ? 3 : 18));
                    a.setRight(Value.of(3));
                    a.setTop(Value.of(0));
                    a.setHeight(Value.of(k == 0 ? 29 : 32));
                    cmd.setObject((k == 0 ? "#OnText" : "#OffText") + t.id() + ".Anchor", a);
                }
            }
            if (french) for (ChatTab t : ChatTab.values()) {   // the .ui files have the English names
                if (t.french.equals(t.label)) continue;
                cmd.set("#OnText" + t.id() + ".Text", t.french);
                cmd.set("#OffText" + t.id() + ".Text", t.french);
            }
            cmd.set("#TabAdmin.Visible", staff);
            cmd.set("#OnTextPsst.Text", psst);
            cmd.set("#OffTextPsst.Text", psst);
            cmd.set("#TalkText.Text", talkText);
        }
    }
}
