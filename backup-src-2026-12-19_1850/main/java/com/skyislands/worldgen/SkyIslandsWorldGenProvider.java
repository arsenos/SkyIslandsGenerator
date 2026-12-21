package com.skyislands.worldgen;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.universe.world.worldgen.IWorldGen;
import com.hypixel.hytale.server.core.universe.world.worldgen.provider.IWorldGenProvider;
import com.skyislands.grid.IslandRegistryHolder;

import javax.annotation.Nonnull;

/** Lets a world's config pick our generator with {"WorldGen": {"Type": "SkyIslands"}}. */
public class SkyIslandsWorldGenProvider implements IWorldGenProvider {

    public static final String TYPE_ID = "SkyIslands";

    public static final BuilderCodec<SkyIslandsWorldGenProvider> CODEC =
            BuilderCodec.builder(SkyIslandsWorldGenProvider.class, SkyIslandsWorldGenProvider::new)
                    .append(new com.hypixel.hytale.codec.KeyedCodec<>("Realm", com.hypixel.hytale.codec.Codec.STRING),
                            (p, v) -> p.realm = v == null ? "" : v, p -> p.realm).add()
                    .build();

    /** Which islands this world shows: "" = the old worlds' islands, "v2" = the new SkyIslands world. */
    private String realm = "";

    public SkyIslandsWorldGenProvider() {
    }

    public SkyIslandsWorldGenProvider(String realm) {
        this.realm = realm == null ? "" : realm;
    }

    @Nonnull
    public String realm() {
        return realm == null ? "" : realm;
    }

    @Nonnull
    @Override
    public IWorldGen getGenerator() {
        return new SkyIslandsWorldGen(IslandRegistryHolder.get(), realm());
    }
}
