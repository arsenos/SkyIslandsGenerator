package com.skyislands.ui;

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
import javax.annotation.Nonnull;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import com.skyislands.grid.IslandPlot;
import com.skyislands.cards.CardLook;
import com.skyislands.cards.Cards;
import com.skyislands.social.Visits;

/** Pull #31: one island on a page of its own (/i info): name, picture, mood, facts, and the code to copy. World thread only. */
public final class IslandInfoPage extends InteractiveCustomUIPage<IslandInfoPage.Data> {
    private static final String UI = "Pages/SkyIslands/";

    /** What the client sends back. */
    public static final class Data {
        static final String KEY_ACTION = "Action";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        String action;
    }

    private final PlayerRef player;
    private final IslandPlot plot;
    private final String name;
    private final boolean own;
    private boolean gone;
    /** Pull #34: the side the picture shows: 0 from the top, 1 to 4 from the north, east, south and west, -1 the owner's own picture. */
    private int side;
    /** After the first turn the player's game has all the sides, so the next turns are quick. */
    private boolean sent;
    private static final String[] SIDES = {"Seen from the top", "Seen from the north", "Seen from the east", "Seen from the south", "Seen from the west"};

    private IslandInfoPage(PlayerRef player, IslandPlot plot, String name) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.player = player;
        this.plot = plot;
        this.name = name;
        this.own = plot.ownerUuid().equals(player.getUuid().toString());
        this.side = Cards.sideOf(plot.id());
    }

    public static void open(@Nonnull PlayerRef player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
                            @Nonnull IslandPlot plot, @Nonnull String name) {
        IslandMapPage.show(store, ref, new IslandInfoPage(player, plot, name));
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
        cmd.append(UI + "IslandInfoPage.ui");
        cmd.set("#PageTitle.Text", t(name));
        cmd.set("#WaitText.Text", Cards.pictures() ? t("The picture is being drawn...") : "");
        CardLook.Mood mood = Cards.moodOf(plot.id());
        if (mood != CardLook.Mood.NONE) {
            cmd.set("#Badge.Background", UI + "CardBadge_" + mood.name() + ".png");
            cmd.set("#BadgeText.Text", t(mood.label));
            cmd.set("#Badge.Visible", true);
        }
        int i = 0;
        for (Object[] f : Visits.facts(player, plot)) {
            String at = "#Rows[" + i++ + "]";
            cmd.append("#Rows", UI + "SheetFact.ui");
            cmd.set(at + " #Icon" + SheetPage.sign((Sheet.Sign) f[0]) + ".Visible", true);
            cmd.set(at + " #Text.Text", t((String) f[1]));
            cmd.set(at + " #Right.Text", (String) f[2]);
        }
        if (own) {
            cmd.set("#CodeBox.Visible", true);
            cmd.set("#CodeLabel.Text", t("Island code: whoever has it can copy your island"));
            cmd.set("#Copy.Text", t("Copy"));
            code(cmd, false);
            bind(events, "#Copy", "copy");
        }
        OpenPages.keys(cmd, events, player);
        cmd.set("#Who.Text", t("Visitors"));
        cmd.set("#Turn.Visible", Cards.pictures());
        cmd.set("#Turn.Text", turnText());
        bind(events, "#Turn", "turn");
        cmd.set("#StyleTitle.Text", t("Style"));
        cmd.set("#StyleText.Text", Visits.styleLines(player, plot));
        cmd.set("#Who.Visible", own);
        cmd.set("#Vote.Text", t("Vote"));
        cmd.set("#Vote.Visible", !own && !plot.isStarter());
        bind(events, "#Who", "who");
        bind(events, "#Vote", "vote");
        World world = store.getExternalData().getWorld();
        // drawn just now: the side that is picked by then
        int[] from = {side};
        Cards.showIsland(player, plot.id(), world, () -> from[0] = side, picture -> picture(world, picture, from[0]));
    }

    private void picture(World world, String picture, int from) {
        world.execute(() -> {
            if (gone || from != side || !player.isValid() || !OpenPages.isOpen(player, this)) return;   // turned again since
            UICommandBuilder up = new UICommandBuilder();
            up.set("#Picture.Background", picture);
            sendUpdate(up, new UIEventBuilder(), false);
        });
    }

    private String turnText() {
        return t(side < 0 ? "Turn the picture" : SIDES[side]);
    }

    /** Pull #34: the next side: north, east, south, west, the top, and round again. */
    private void turn(World world) {
        side = side < 0 ? 1 : (side + 1) % SIDES.length;
        UICommandBuilder cmd = new UICommandBuilder();
        cmd.set("#Turn.Text", turnText());
        sendUpdate(cmd, new UIEventBuilder(), false);
        for (int i = 0; i < SIDES.length; i++) {
            int from = (side + i) % SIDES.length;
            if (i > 0 && sent) break;
            Cards.showIsland(player, plot.id(), world, () -> from, picture -> picture(world, picture, from));
        }
        sent = true;
    }

    /** The code in its box; {@code picked}: selected, so Ctrl+C takes it. */
    private void code(UICommandBuilder cmd, boolean picked) {
        cmd.clear("#CodeHolder");
        cmd.append("#CodeHolder", UI + (picked ? "CodeFieldPicked.ui" : "CodeField.ui"));
        cmd.set("#CodeHolder #Code.Value", com.skyislands.grid.IslandCodes.of(plot));
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        if (gone || data.action == null) return;
        if (OpenPages.nav(player, this, data.action)) {
            gone = true;
            return;
        }
        switch (data.action) {
            case "turn" -> turn(store.getExternalData().getWorld());
            case "copy" -> {
                UICommandBuilder cmd = new UICommandBuilder();
                code(cmd, true);
                cmd.set("#CodeLabel.Text", t("The code is selected: now press Ctrl+C"));
                sendUpdate(cmd, new UIEventBuilder(), false);
            }
            case "who", "vote" -> {
                gone = true;
                OpenPages.run(player, player, this, data.action.equals("who") ? "island visitors" : "island vote");
            }
            default -> {
            }
        }
    }
}
