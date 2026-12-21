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
            BuilderCodec.builder(SkyIslandsWorldGenProvider.class, SkyIslandsWorldGenProvider::new).build();

    @Nonnull
    @Override
    public IWorldGen getGenerator() {
        return new SkyIslandsWorldGen(IslandRegistryHolder.get());
    }
}
