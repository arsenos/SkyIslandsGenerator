package com.skyislands.ui;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;

/** What the client sends back from the island map page. Every key is optional. */
public final class IslandMapEventData {
    static final String KEY_ACTION = "Action";
    static final String KEY_CELL = "Cell";
    static final String KEY_NUM = "@Num";

    public static final BuilderCodec<IslandMapEventData> CODEC =
            BuilderCodec.builder(IslandMapEventData.class, IslandMapEventData::new)
                    .append(new KeyedCodec<>(KEY_ACTION, Codec.STRING), (d, v) -> d.action = v, d -> d.action).add()
                    .append(new KeyedCodec<>(KEY_CELL, Codec.STRING), (d, v) -> d.cell = v, d -> d.cell).add()
                    .append(new KeyedCodec<>(KEY_NUM, Codec.FLOAT), (d, v) -> d.num = v, d -> d.num).add()
                    .build();

    /** "pan:N|S|E|W", "me", "lobby", "build", "auto", "back", "width", "widthRelease", "randWidth",
     *  "watchYes" / "watchNo" (answer to "Would you like to watch the island being built?"). */
    String action;
    /** "row,col" of the clicked map square. */
    String cell;
    /** Width slider position 0..1. */
    Float num;

    public IslandMapEventData() {
    }
}
