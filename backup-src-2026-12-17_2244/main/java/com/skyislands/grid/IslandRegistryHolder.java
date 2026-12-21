package com.skyislands.grid;

import javax.annotation.Nonnull;

/**
 * Shared registry instance. The world generator is created by the server from world config,
 * so it can't receive the registry through its constructor; it reads it from here.
 */
public final class IslandRegistryHolder {

    private static final IslandRegistry SHARED = new IslandRegistry();

    private IslandRegistryHolder() {}

    @Nonnull
    public static IslandRegistry get() {
        return SHARED;
    }
}
