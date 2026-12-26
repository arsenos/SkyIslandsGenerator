package com.skyislands.ui;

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
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.cards.TextFit;
import com.skyislands.social.Fr;

import javax.annotation.Nonnull;

/** Pull #25: the page that shows a {@link Sheet}. Its keys run the player's own commands, so nothing is allowed here that isn't there. */
final class SheetPage extends InteractiveCustomUIPage<SheetPage.Data> {

    private static final String UI = "Pages/SkyIslands/";
    /** Widths of the text in SheetRow.ui, with and without a value on the right. */
    private static final int WIDE = 740, NARROW = 530, SIZE = 17;
    private static final int MOST = 200;
    private static final String HAND = "hand";
    /** No player's name: names have no spaces. */
    private static final String EVERYONE = "every one";

    /** What a click sends back. */
    public static final class Data {
        static final String KEY_ACTION = "Action";
        static final String KEY_PICK = "@Pick";
        static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .append(new KeyedCodec<>(KEY_PICK, Codec.STRING), (d, v) -> d.pick = v, d -> d.pick).add()
                .build();
        String action;
        String pick;
    }

    private final PlayerRef player;
    private final Sheet sheet;
    private boolean gone;

    SheetPage(@Nonnull PlayerRef player, @Nonnull Sheet sheet) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.player = player;
        this.sheet = sheet;
    }

    /** The same part of the same list. Another part of it is a step of its own for Back (Pull #34). */
    boolean sameList(SheetPage other) {
        return sheet.title.equals(other.sheet.title) && sheet.page == other.sheet.page && java.util.Objects.equals(sheet.picked, other.sheet.picked);
    }

    private String t(String english) {
        return Fr.text(player, english);
    }

    private static void bind(UIEventBuilder events, String id, String action) {
        events.addEventBinding(CustomUIEventBindingType.Activating, id, new EventData().append(Data.KEY_ACTION, action), false);
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                      @Nonnull Store<EntityStore> store) {
        cmd.append(UI + "SheetPage.ui");
        Fr.ui(cmd, player, "#Prev.Text", "Previous", "#Next.Text", "Next");
        cmd.set("#PageTitle.Text", t(sheet.title));
        if (sheet.sign != null) cmd.set("#Sign" + sheet.sign.name().charAt(0) + sheet.sign.name().substring(1).toLowerCase(java.util.Locale.ROOT) + ".Visible", true);
        if (!sheet.hint.isEmpty()) {
            cmd.set("#Hint.Text", t(sheet.hint));
            cmd.set("#Hint.Visible", true);
        }
        if (sheet.all > 0) {
            cmd.set("#Goal.Visible", true);
            cmd.set("#Goal #Progress #Bar.Value", Math.clamp(sheet.done / (float) sheet.all, 0f, 1f));
            cmd.set("#GoalText.Text", sheet.done + " / " + sheet.all);
        }
        if (sheet.pickCommand != null) {
            java.util.List<DropdownEntryInfo> list = new java.util.ArrayList<>();
            list.add(new DropdownEntryInfo(LocalizableString.fromString(t(sheet.pickAll)), EVERYONE));
            for (String name : sheet.picks) list.add(new DropdownEntryInfo(LocalizableString.fromString(name), name));
            cmd.set("#PickLabel.Text", t("Show changes by"));
            cmd.set("#Pick.Entries", list);
            cmd.set("#Pick.Value", sheet.picked.isEmpty() ? EVERYONE : sheet.picked);
            cmd.set("#PickBar.Visible", true);
            events.addEventBinding(CustomUIEventBindingType.ValueChanged, "#Pick",
                    new EventData().append(Data.KEY_ACTION, "pick").append(Data.KEY_PICK, "#Pick.Value"), false);
        }
        int n = 0, high = 0;
        for (Sheet.Row r : sheet.rows) {
            if (n >= MOST) break;
            String at = "#Rows[" + n + "]";
            row(cmd, at, r);
            if (r.goal() != null && r.goal().ready()) bind(events, at + " #Hand", HAND + n);
            if (r.extra() != null && r.extra().key() != null) bind(events, at + key(r.extra()), HAND + n);
            high += height(r);
            n++;
        }
        gone = false;   // Back can bring this page again
        // Pull #31: a short list gets a small frame, not a tall empty one
        com.hypixel.hytale.server.core.ui.Anchor frame = new com.hypixel.hytale.server.core.ui.Anchor();
        frame.setWidth(com.hypixel.hytale.server.core.ui.Value.of(900));
        frame.setHeight(com.hypixel.hytale.server.core.ui.Value.of(Math.clamp(270 + high + (sheet.hint.isEmpty() ? 0 : 44) + (sheet.all > 0 ? 44 : 0)
                + (sheet.pickCommand != null ? 52 : 0), 420, 860)));
        cmd.setObject("#Frame.Anchor", frame);
        faces(store.getExternalData().getWorld());
        OpenPages.keys(cmd, events, player);
        if (sheet.goCommand != null) {
            String go = sheet.goActs ? "#Go" : "#GoPage";   // Pull #35: teal opens a page, gold does something
            cmd.set(go + ".Text", t(sheet.goLabel));
            cmd.set(go + ".Visible", true);
            bind(events, go, "go");
        }
        if (sheet.pages > 1) {
            cmd.set("#Pager.Visible", true);
            cmd.set("#PageLabel.Text", sheet.page + " / " + sheet.pages);
            cmd.set("#Prev.Disabled", sheet.page <= 1);
            cmd.set("#Next.Disabled", sheet.page >= sheet.pages);
            bind(events, "#Prev", "prev");
            bind(events, "#Next", "next");
        }
    }

    /** Pull #31: how much room a line takes: the heights in the .ui files. */
    private int height(Sheet.Row r) {
        if (r.goal() != null) return 92;
        if (r.extra() != null) return r.extra().person() ? 72 : r.extra().empty() ? 170 : 52;
        if (r.head()) return 54;
        int lines = TextFit.lines(t(r.text()), SIZE, r.right().isEmpty() ? WIDE : NARROW);
        return lines <= 1 ? 42 : lines == 2 ? 64 : 86;
    }

    private static String key(Sheet.Extra x) {
        return " " + switch (x.color()) {
            case PURPLE -> "#GoPurple";
            case TEAL -> "#GoTeal";
            case COPPER -> "#GoCopper";
        };
    }

    static String sign(Sheet.Sign s) {
        return s.name().charAt(0) + s.name().substring(1).toLowerCase(java.util.Locale.ROOT);
    }

    /** Pull #31: puts the players' own pictures in, each as soon as the reader's game has it. */
    private void faces(com.hypixel.hytale.server.core.universe.world.World world) {
        for (int i = 0; i < Math.min(MOST, sheet.rows.size()); i++) {
            Sheet.Extra x = sheet.rows.get(i).extra();
            if (x == null || x.uuid() == null) continue;
            String at = "#Rows[" + i + "]";
            com.skyislands.cards.Cards.showFace(player, x.uuid(), name -> world.execute(() -> {
                if (gone || !player.isValid() || !OpenPages.isOpen(player, this)) return;
                UICommandBuilder up = new UICommandBuilder();
                up.set(at + " #Face.Background", name);
                up.set(at + " #Nobody.Visible", false);
                sendUpdate(up, new UIEventBuilder(), false);
            }));
        }
    }

    private void row(UICommandBuilder cmd, String at, Sheet.Row r) {
        Sheet.Extra x = r.extra();
        if (x != null) {
            cmd.append("#Rows", UI + (x.person() ? "SheetPerson.ui" : x.empty() ? "SheetEmpty.ui" : "SheetFact.ui"));
            cmd.set(at + (x.person() ? " #Name.Text" : " #Text.Text"), t(r.text()));
            if (x.sign() != null) cmd.set(at + " #Icon" + sign(x.sign()) + ".Visible", true);
            if (x.person()) {
                cmd.set(at + " #Small.Text", t(x.small()));
                cmd.set(at + " #Right.Visible", !r.right().isEmpty());
            }
            if (!x.empty()) cmd.set(at + " #Right.Text", t(r.right()));
            if (x.key() != null) {
                cmd.set(at + key(x) + ".Text", t(x.key()));
                cmd.set(at + key(x) + ".Visible", true);
            }
            return;
        }
        if (r.goal() != null) {
            goal(cmd, at, r.goal());
            return;
        }
        String text = t(r.text());
        if (r.head()) {
            cmd.append("#Rows", UI + "SheetHead.ui");
            cmd.set(at + " #Title.Text", text);
            return;
        }
        boolean right = !r.right().isEmpty();
        int lines = TextFit.lines(text, SIZE, right ? NARROW : WIDE);
        cmd.append("#Rows", UI + (lines <= 1 ? "SheetRow.ui" : lines == 2 ? "SheetTall.ui" : "SheetHuge.ui"));
        cmd.set(at + " #Text.Text", text);
        if (r.gem() != Sheet.Gem.TEAL) {
            cmd.set(at + " #GemTeal.Visible", false);
            cmd.set(at + (r.gem() == Sheet.Gem.GOLD ? " #GemGold.Visible" : " #GemOff.Visible"), true);
        }
        if (right) {
            cmd.set(at + " #Right.Text", t(r.right()));
            cmd.set(at + " #Right.Visible", true);
        }
    }

    private void goal(UICommandBuilder cmd, String at, Sheet.Goal g) {
        cmd.append("#Rows", UI + "SheetGoal.ui");
        cmd.set(at + " #Icon.ItemId", Clock.item(g.item()));
        cmd.set(at + " #Name.Text", Clock.name(player, g.item(), g.itemName()));
        int have = g.done() ? g.need() : Math.clamp(g.have(), 0, g.need());
        cmd.set(at + " #Progress #Bar.Value", g.need() <= 0 ? 1f : have / (float) g.need());
        cmd.set(at + " #Count.Text", !g.done() && g.have() < 0 ? "x" + g.need() : have + " / " + g.need());
        cmd.set(at + " #Points.Text", t("+" + g.points() + " Sky Renown"));
        if (g.done()) {
            cmd.set(at + " #Done.Text", t("Done"));
            cmd.set(at + " #Done.Visible", true);
        } else if (g.reward() != null || !g.coins().isEmpty()) {
            cmd.set(at + " #Coins.Text", t(g.coins()));   // Pull #38
            if (g.reward() != null) {
                cmd.set(at + " #RewardText.Text", "x" + g.rewardAmount());
                cmd.set(at + " #RewardIcon.ItemId", Clock.item(g.reward()));
            }
            cmd.set(at + " #RewardText.Visible", g.reward() != null);
            cmd.set(at + " #RewardIcon.Visible", g.reward() != null);
            cmd.set(at + " #Reward.Visible", true);
        }
        if (!g.done() && g.command() != null) {   // gold when there is enough, gray when not
            cmd.set(at + " #Hand.Text", t("Hand in"));
            cmd.set(at + " #Hand.Disabled", !g.ready());
            cmd.set(at + " #Hand.Visible", true);
        }
    }

    /** The command of the Hand in key of that line, or null. */
    private String hand(String action) {
        if (!action.startsWith(HAND)) return null;
        try {
            Sheet.Row r = sheet.rows.get(Integer.parseInt(action.substring(HAND.length())));
            if (r.extra() != null) return r.extra().command();
            Sheet.Goal g = r.goal();
            return g != null && g.ready() ? g.command() : null;
        } catch (NumberFormatException | IndexOutOfBoundsException e) {
            return null;
        }
    }

    /** Only a name that is in the list, so nothing else ends up behind the command. */
    private String picked(String name) {
        if (sheet.pickCommand == null || name == null) return null;
        if (name.equals(EVERYONE)) return sheet.picked.isEmpty() ? null : sheet.pickCommand.strip();
        return sheet.picks.contains(name) && !name.equals(sheet.picked) ? sheet.pickCommand + name + " 1" : null;
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        if (gone || data.action == null) return;   // a double click would run the command twice
        if (OpenPages.nav(player, this, data.action)) {
            gone = true;
            return;
        }
        String command = switch (data.action) {
            case "go" -> sheet.goCommand;
            case "pick" -> picked(data.pick);
            case "prev" -> sheet.page > 1 ? sheet.pageCommand + (sheet.page - 1) : null;
            case "next" -> sheet.page < sheet.pages ? sheet.pageCommand + (sheet.page + 1) : null;
            default -> hand(data.action);
        };
        if (command == null) return;
        gone = true;
        OpenPages.run(player, player, this, command);
    }
}
