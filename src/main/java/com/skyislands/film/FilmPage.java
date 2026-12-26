package com.skyislands.film;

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
import com.skyislands.social.Fr;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Pull #39: the black, the bars, the words and the Skip key over a film; Pull #40: the sign with an island's name and the trailer's last screen. Skip and Esc both end it, at any moment. */
final class FilmPage extends InteractiveCustomUIPage<FilmPage.Data> {

    static final String PAGE_UI = "Pages/SkyIslands/FilmPage.ui";
    /** All black. */
    static final int BLACK = 4;
    static final String[] SLOGAN_EN = {"A Builder's Dream, Roleplayed to Life.", "Who Will You Be?"};
    static final String[] SLOGAN_FR = {"Le r\u00eave des b\u00e2tisseurs, o\u00f9 chaque r\u00f4le prend vie.", "Et toi, qui seras-tu ?"};

    public static final class Data {
        static final String KEY_ACTION = "Action";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        String action;

        public Data() {
        }
    }

    /** The sign beside a top island: its place, its name, its owner and votes. */
    record Sign(@Nonnull String place, @Nonnull String name, @Nonnull String by) {
    }

    /** The words of a shot, already in the player's language. {@code sign}: or null. {@code card}: the trailer's last screen, over everything. */
    record Words(@Nonnull String small, @Nonnull String one, @Nonnull String two, @Nullable Sign sign, boolean card) {
        static final Words NONE = new Words("", "", "");

        Words(@Nonnull String small, @Nonnull String one, @Nonnull String two) {
            this(small, one, two, null, false);
        }
    }

    private final PlayerRef player;
    private final Runnable skip, gone;
    private int dark = BLACK;
    private Words words = Words.NONE;

    /** {@code gone}: the page went away without a press on Skip (Esc, or another page took its place). */
    FilmPage(@Nonnull PlayerRef player, @Nonnull Runnable skip, @Nonnull Runnable gone) {
        super(player, CustomPageLifetime.CanDismiss, Data.CODEC);
        this.player = player;
        this.skip = skip;
        this.gone = gone;
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store) {
        cmd.append(PAGE_UI);
        Fr.ui(cmd, player, "#Skip.Text", "Skip");
        dark(cmd);
        words(cmd);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#Skip", new EventData().append(Data.KEY_ACTION, "skip"), false);
    }

    /** 0 = the picture, {@link #BLACK} = nothing but the words. Sends only what changed. */
    void show(int level, @Nonnull Words now) {
        if (level == dark && now.equals(words)) return;
        boolean other = !now.equals(words);
        dark = level;
        words = now;
        UICommandBuilder cmd = new UICommandBuilder();
        dark(cmd);
        if (other) words(cmd);
        sendUpdate(cmd, false);
    }

    private void dark(UICommandBuilder cmd) {
        for (int i = 1; i <= BLACK; i++) cmd.set("#Dark" + i + ".Visible", i == dark);
    }

    private void words(UICommandBuilder cmd) {
        cmd.set("#Small.Text", words.small());
        cmd.set("#One.Text", words.one());
        cmd.set("#Two.Text", words.two());
        // a short line and a long one: the second row is only there when it holds something
        cmd.set("#Sign.Visible", words.sign() != null);
        if (words.sign() != null) {
            cmd.set("#Place.Text", words.sign().place());
            cmd.set("#Name.Text", words.sign().name());
            cmd.set("#By.Text", words.sign().by());
        }
        cmd.set("#Card.Visible", words.card());
        if (words.card()) {   // the slogan, locked by Sam: two texts of their own, no translation
            boolean fr = Fr.isFrench(player);
            cmd.set("#Slogan.Text", fr ? SLOGAN_FR[0] : SLOGAN_EN[0]);
            cmd.set("#Question.Text", fr ? SLOGAN_FR[1] : SLOGAN_EN[1]);
        }
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Data data) {
        if ("skip".equals(data.action)) skip.run();
    }

    @Override
    public void onDismiss(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        gone.run();
    }
}
