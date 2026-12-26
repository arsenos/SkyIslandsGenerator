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

/** Pull #39: the black, the bars, the words and the Skip key over a film. Skip and Esc both end it, at any moment. */
final class FilmPage extends InteractiveCustomUIPage<FilmPage.Data> {

    static final String PAGE_UI = "Pages/SkyIslands/FilmPage.ui";
    /** All black. */
    static final int BLACK = 4;
    /** The server's name, the same in both languages. */
    private static final String NAME = "The Floating Isles";

    public static final class Data {
        static final String KEY_ACTION = "Action";
        public static final BuilderCodec<Data> CODEC = BuilderCodec.builder(Data.class, Data::new)
                .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                .build();
        String action;

        public Data() {
        }
    }

    /** The words of a shot, already in the player's language. */
    record Words(@Nonnull String small, @Nonnull String one, @Nonnull String two, boolean title) {
        static final Words NONE = new Words("", "", "", false);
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
        cmd.set("#Title.Visible", words.title());
        cmd.set("#TitleText.Text", Fr.text(player, NAME));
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
