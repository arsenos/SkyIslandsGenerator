package com.skyislands.grid;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Objects;
import java.util.Set;

/**
 * One island claim in the shared sky. Immutable: use the with* methods to get an updated copy,
 * then {@link IslandRegistry#replace(IslandPlot)}.
 */
public record IslandPlot(
        @Nonnull String id,
        @Nonnull String ownerUuid,
        @Nonnull String ownerName,
        int originTileX,
        int originTileZ,
        int footprintTiles,
        int islandWidth,
        int topElevationY,
        long seed,
        @Nonnull IslandShapePreset shapePreset,
        @Nonnull CuratedBiome primaryBiome,
        @Nullable CuratedBiome secondaryBiome,
        @Nonnull HydrologyMode hydrologyMode,
        @Nonnull Set<String> trustedPlayers,
        boolean built,
        long createdAtMillis,
        @Nullable IslandSettings settings,  // null for islands made before the creator; use settingsOrDefault()
        // Pull #17: blocks added to the tile-based centre, so an island sits exactly where the player clicked on the
        // map. 0 for every island made before.
        int offsetX,
        int offsetZ
) {
    public static final String SYSTEM_OWNER = "system";

    public IslandPlot {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(ownerUuid, "ownerUuid");
        ownerName = ownerName == null ? "" : ownerName;
        shapePreset = shapePreset == null ? IslandShapePreset.ROUND : shapePreset;
        primaryBiome = primaryBiome == null ? CuratedBiome.EMERALD_FOREST : primaryBiome;
        hydrologyMode = hydrologyMode == null ? HydrologyMode.NONE : hydrologyMode;
        trustedPlayers = trustedPlayers == null ? Set.of() : Set.copyOf(trustedPlayers);
    }

    /** An island centred on the tile grid (no offset), as every island was before Pull #17. */
    public IslandPlot(@Nonnull String id, @Nonnull String ownerUuid, @Nonnull String ownerName, int originTileX,
                      int originTileZ, int footprintTiles, int islandWidth, int topElevationY, long seed,
                      @Nonnull IslandShapePreset shapePreset, @Nonnull CuratedBiome primaryBiome,
                      @Nullable CuratedBiome secondaryBiome, @Nonnull HydrologyMode hydrologyMode,
                      @Nullable Set<String> trustedPlayers, boolean built, long createdAtMillis,
                      @Nullable IslandSettings settings) {
        this(id, ownerUuid, ownerName, originTileX, originTileZ, footprintTiles, islandWidth, topElevationY, seed,
                shapePreset, primaryBiome, secondaryBiome, hydrologyMode, trustedPlayers, built, createdAtMillis,
                settings, 0, 0);
    }

    public boolean isStarter() {
        return SYSTEM_OWNER.equals(ownerUuid);
    }

    public IslandPlot withBuilt(boolean value) {
        return new IslandPlot(id, ownerUuid, ownerName, originTileX, originTileZ, footprintTiles, islandWidth,
                topElevationY, seed, shapePreset, primaryBiome, secondaryBiome, hydrologyMode, trustedPlayers,
                value, createdAtMillis, settings, offsetX, offsetZ);
    }

    public IslandPlot withOwnerName(@Nonnull String name) {
        return new IslandPlot(id, ownerUuid, name, originTileX, originTileZ, footprintTiles, islandWidth,
                topElevationY, seed, shapePreset, primaryBiome, secondaryBiome, hydrologyMode, trustedPlayers,
                built, createdAtMillis, settings, offsetX, offsetZ);
    }

    /** Pull #58: the same island, somebody else's. {@link #SYSTEM_OWNER} = the server's. */
    public IslandPlot withOwner(@Nonnull String uuid, @Nonnull String name, @Nonnull Set<String> trusted) {
        return new IslandPlot(id, uuid, name, originTileX, originTileZ, footprintTiles, islandWidth,
                topElevationY, seed, shapePreset, primaryBiome, secondaryBiome, hydrologyMode, trusted,
                built, createdAtMillis, settings, offsetX, offsetZ);
    }

    /** Pull #17: the time that picks this island's terrain version (its own creation time unless it is a copy). */
    public long terrainMillis() {
        return settings != null && settings.terrainMillis() > 0 ? settings.terrainMillis() : createdAtMillis;
    }

    /** The creator settings, or the classic look for islands made before the creator existed. */
    @Nonnull
    public IslandSettings settingsOrDefault() {
        return settings != null ? settings
                : IslandSettings.defaults(islandWidth, primaryBiome, topElevationY);
    }

    public IslandPlot withTrusted(@Nonnull Set<String> trusted) {
        return new IslandPlot(id, ownerUuid, ownerName, originTileX, originTileZ, footprintTiles, islandWidth,
                topElevationY, seed, shapePreset, primaryBiome, secondaryBiome, hydrologyMode, trusted,
                built, createdAtMillis, settings, offsetX, offsetZ);
    }

    public boolean containsTile(int tileX, int tileZ) {
        return tileX >= originTileX && tileX < originTileX + footprintTiles
                && tileZ >= originTileZ && tileZ < originTileZ + footprintTiles;
    }

    public int centerWorldX() {
        return SkyGrid.tileMinWorld(originTileX) + (footprintTiles * SkyGrid.TILE_SIZE) / 2 + offsetX;
    }

    public int centerWorldZ() {
        return SkyGrid.tileMinWorld(originTileZ) + (footprintTiles * SkyGrid.TILE_SIZE) / 2 + offsetZ;
    }
}
