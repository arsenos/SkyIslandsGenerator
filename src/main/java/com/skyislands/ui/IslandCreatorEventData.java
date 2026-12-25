package com.skyislands.ui;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;

/**
 * What the client sends back from the island creator page. Every key is optional; which ones are
 * present tells us what happened (same pattern as the game's WarpListPage / PlaySoundPage).
 * Keys starting with '@' are filled by the client from a UI value (e.g. "#Tab0[1] #Input.Value").
 */
public final class IslandCreatorEventData {
    static final String KEY_ACTION = "Action";
    static final String KEY_FIELD = "Field";
    static final String KEY_NUM = "@Num";
    static final String KEY_CHOICE = "@Choice";
    static final String KEY_CODE = "@Code";

    public static final BuilderCodec<IslandCreatorEventData> CODEC =
            BuilderCodec.builder(IslandCreatorEventData.class, IslandCreatorEventData::new)
                    .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                    .append(new KeyedCodec<>(KEY_FIELD, Codec.STRING), (d, v) -> d.field = v, d -> d.field).add()
                    .append(new KeyedCodec<>(KEY_NUM, Codec.FLOAT), (d, v) -> d.num = v, d -> d.num).add()
                    .append(new KeyedCodec<>(KEY_CHOICE, Codec.STRING), (d, v) -> d.choice = v, d -> d.choice).add()
                    .append(new KeyedCodec<>(KEY_CODE, Codec.STRING), (d, v) -> d.code = v, d -> d.code).add()
                    .build();

    /** "tab:N", "rand:FIELD", "help:FIELD" (the row's "?" button), "randAll", "randTab:N" (one section), "step:-:FIELD", "step:+:FIELD", "copy", "create", "cancel". */
    String action;
    /** IslandSettings.Field name, sent with slider/dropdown ValueChanged events. */
    String field;
    /** Slider position 0..1. */
    Float num;
    /** Dropdown value (enum name, or "NONE"). */
    String choice;
    /** Pull #17: what the player typed in the island code box, sent with the Copy button. */
    String code;

    public IslandCreatorEventData() {
    }
}
