package com.skyislands.checklist;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.protect.IslandProtection;

import javax.annotation.Nonnull;
import java.nio.file.Path;

/**
 * /testlist: opens the Testing Checklist. Admins only (the admin permission), and no permission group is set, so
 * ordinary players and moderators never see it in their command list.
 */
public final class ChecklistCommand extends AbstractPlayerCommand {

    private final Path dataDir;
    private final ChecklistData builtIn;
    private final CustomTests custom;
    private final ChecklistProgress progress;

    public ChecklistCommand(@Nonnull Path dataDir, @Nonnull ChecklistData builtIn, @Nonnull CustomTests custom,
                            @Nonnull ChecklistProgress progress) {
        super("testlist", "Open the Testing Checklist (admins only)");
        this.dataDir = dataDir;
        this.builtIn = builtIn;
        this.custom = custom;
        this.progress = progress;
    }

    @Override
    protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                           @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
        if (!IslandProtection.isAdmin(player)) {
            ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, "[SkyIslands] Only admins can open the Testing Checklist."));
            return;
        }
        ChecklistPage.open(player, ref, store, dataDir, builtIn, custom, progress);
    }
}
