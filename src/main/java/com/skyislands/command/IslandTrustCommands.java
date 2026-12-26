package com.skyislands.command;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.moderation.IslandBans;
import com.skyislands.moderation.IslandTrust;
import com.skyislands.protect.IslandFlags;

import javax.annotation.Nonnull;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Trust with levels (batch 10), replacing the trust/invite/untrust/trusted commands of
 * {@link IslandProtectCommands} (whose /island permissions is still used as is):
 *
 * /island trust &lt;player&gt; [build|visit|chest]  (invite = same; default build, as before)
 * /island chest menu | list | done              (which chests chest-level players may open; menu since Pull #21)
 * /island untrust &lt;player&gt;                     (removes either level)
 * /island trusted                               (lists both levels)
 *
 * Build-trusted players stay in the island's trustedPlayers (islands.json) exactly as before;
 * containers-trusted players live in {@link IslandTrust}.
 */
public final class IslandTrustCommands {

    private IslandTrustCommands() {
    }

    /** Adds trust, invite, untrust, trusted and permissions to /island. */
    public static void addTo(@Nonnull AbstractCommand island, @Nonnull IslandService service) {
        island.addSubCommand(new Trust(service, "trust", "Let a player build on your island (or only open chests)"));
        island.addSubCommand(new Trust(service, "invite", "Invite a friend to build on your island (same as /island trust)"));
        island.addSubCommand(new Untrust(service));
        island.addSubCommand(new Trusted(service));
        island.addSubCommand(new IslandProtectCommands.Permissions(service));
        island.addSubCommand(new IslandProtectCommands.Border(service));
        island.addSubCommand(new ChestCmd(service));
    }

    static void doTrust(IslandService service, CommandContext ctx, PlayerRef player, String name, IslandTrust.Level level) {
        IslandPlot plot = IslandProtectCommands.targetIsland(service, ctx, player, false);
        if (plot == null) return;
        PlayerRef target = IslandProtectCommands.onlineByName(name);
        if (target == null) {
            IslandCommand.say(ctx, "No online player called " + name + ". They need to be online to be trusted.");
            return;
        }
        String tUuid = target.getUuid().toString();
        if (tUuid.equals(plot.ownerUuid())) {
            IslandCommand.say(ctx, "That's the island's owner already.");
            return;
        }
        // Re-read the plot so we don't overwrite a change made since.
        IslandPlot fresh = service.registry().findById(plot.id()).orElse(plot);
        String where = IslandProtectCommands.label(service, fresh);
        if (IslandBans.isBanned(fresh, tUuid)) {
            IslandCommand.say(ctx, target.getUsername() + " is banned from " + where + ". Use /island unban "
                    + target.getUsername() + " first.");
            return;
        }
        boolean isBuild = fresh.trustedPlayers().contains(tUuid);
        IslandTrust.Level now = IslandTrust.levelOf(fresh, tUuid);
        if (level == IslandTrust.Level.BUILD) {
            if (isBuild) {
                IslandCommand.say(ctx, target.getUsername() + " can already build on " + where + ".");
                return;
            }
            IslandTrust.removeContainers(fresh.id(), tUuid);
            Set<String> trusted = new HashSet<>(fresh.trustedPlayers());
            trusted.add(tUuid);
            service.registry().replace(fresh.withTrusted(trusted));
            IslandFlags.get().rememberTrustedName(fresh.id(), tUuid, target.getUsername());
            IslandCommand.say(ctx, target.getUsername() + " can now build on " + where + ".");
            target.sendMessage(com.skyislands.social.Fr.raw(target, "[Sky Islands] " + player.getUsername() + " trusted you on " + where
                    + ". You can build there now."));
            return;
        }
        if (isBuild) {
            Set<String> trusted = new HashSet<>(fresh.trustedPlayers());
            trusted.remove(tUuid);
            service.registry().replace(fresh.withTrusted(trusted));
            IslandFlags.get().forgetTrustedName(fresh.id(), tUuid);
        }
        if (level == IslandTrust.Level.VISIT) {
            if (now == IslandTrust.Level.VISIT) {
                IslandCommand.say(ctx, target.getUsername() + " is already a visitor friend of " + where + ".");
                return;
            }
            IslandTrust.addVisit(fresh.id(), tUuid, target.getUsername());
            IslandCommand.say(ctx, target.getUsername() + " can now visit " + where + " even when it's closed to visitors"
                    + (isBuild ? ", but can't build any more." : "."));
            target.sendMessage(com.skyislands.social.Fr.raw(target, "[Sky Islands] " + player.getUsername() + " added you as a visitor friend of " + where + "."));
            return;
        }
        // CHEST: pick which chests by opening them
        IslandTrust.addChestPlayer(fresh.id(), tUuid, target.getUsername());
        IslandTrust.startPicking(player.getUuid(), fresh.id(), tUuid, target.getUsername());
        // Pull #21: a menu with every chest on the island; opening them one by one works as before
        IslandCommand.say(ctx, "Tick the chests on " + where + " that " + target.getUsername() + " may open. "
                + "Or close the menu and open each chest yourself in the next " + (IslandTrust.PICK_MS / 1000)
                + " seconds (opening one again takes it back).");
        if (isBuild) IslandCommand.say(ctx, target.getUsername() + " can't build any more.");
        IslandChestsPage.open(service, player, fresh, tUuid);
    }

    /** /island trust <player> (build) */
    static final class Trust extends AbstractPlayerCommand {
        private final IslandService service;

        Trust(IslandService service, String commandName, String description) {
            super(commandName, description);
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            addUsageVariant(new TrustName(service));
            addUsageVariant(new TrustLevel(service));
        }

        /** Batch 13 (item 29): /island trust with no name opens the trust menu. */
        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            IslandPlot plot = IslandProtectCommands.targetIsland(service, ctx, player, false);
            if (plot != null) IslandSettingsPage.open(service, player, ref, store, plot, IslandSettingsPage.Tab.TRUST);
        }
    }

    /** /island trust <player> (build) */
    static final class TrustName extends AbstractPlayerCommand {
        private final IslandService service;
        private final RequiredArg<String> name;

        TrustName(IslandService service) {
            super("Let an online player build on your island");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            this.name = withRequiredArg("player", "Name of an online player", ArgTypes.STRING);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            doTrust(service, ctx, player, ctx.get(name), IslandTrust.Level.BUILD);
        }
    }

    /** /island trust <player> <build|containers> */
    static final class TrustLevel extends AbstractPlayerCommand {
        private final IslandService service;
        private final RequiredArg<String> name;
        private final RequiredArg<String> level;

        TrustLevel(IslandService service) {
            super("Trust a player at a level: build (default), visit, or chest (only the chests you pick)");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            this.name = withRequiredArg("player", "Name of an online player", ArgTypes.STRING);
            this.level = withRequiredArg("level", "build, visit or chest", ArgTypes.STRING);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            IslandTrust.Level l = IslandTrust.Level.parse(ctx.get(level));
            if (l == null) {
                IslandCommand.say(ctx, "Use build, visit or chest, like /island trust " + ctx.get(name) + " chest.");
                return;
            }
            doTrust(service, ctx, player, ctx.get(name), l);
        }
    }

    /** /island untrust <player>  (works for offline players by their remembered name, or a UUID) */
    static final class Untrust extends AbstractPlayerCommand {
        private final IslandService service;
        private final RequiredArg<String> name;

        Untrust(IslandService service) {
            super("untrust", "Take away a player's trust on your island");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            this.name = withRequiredArg("player", "Player name (see /island trusted)", ArgTypes.STRING);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            IslandPlot plot = IslandProtectCommands.targetIsland(service, ctx, player, false);
            if (plot == null) return;
            IslandPlot fresh = service.registry().findById(plot.id()).orElse(plot);
            String arg = ctx.get(name).trim();
            String tUuid = IslandFlags.get().findTrustedUuidByName(fresh.id(), arg);
            if (tUuid == null) tUuid = IslandTrust.findContainersUuidByName(fresh.id(), arg);
            if (tUuid == null) {
                PlayerRef online = IslandProtectCommands.onlineByName(arg);
                if (online != null) tUuid = online.getUuid().toString();
            }
            if (tUuid == null) {
                try {
                    tUuid = UUID.fromString(arg).toString();
                } catch (IllegalArgumentException ignored) {
                    // not a UUID
                }
            }
            String where = IslandProtectCommands.label(service, fresh);
            if (tUuid == null) {
                IslandCommand.say(ctx, arg + " isn't trusted on " + where + ". See /island trusted.");
                return;
            }
            boolean wasBuild = fresh.trustedPlayers().contains(tUuid);
            String shown = wasBuild ? IslandProtectCommands.displayName(fresh, tUuid)
                    : IslandTrust.containers(fresh.id()).getOrDefault(tUuid, arg);
            boolean wasContainers = IslandTrust.removeContainers(fresh.id(), tUuid);
            if (wasBuild) {
                Set<String> trusted = new HashSet<>(fresh.trustedPlayers());
                trusted.remove(tUuid);
                service.registry().replace(fresh.withTrusted(trusted));
                IslandFlags.get().forgetTrustedName(fresh.id(), tUuid);
            }
            if (!wasBuild && !wasContainers) {
                IslandCommand.say(ctx, arg + " isn't trusted on " + where + ". See /island trusted.");
                return;
            }
            IslandCommand.say(ctx, shown + " is no longer trusted on " + where + ".");
        }
    }

    /** /island trusted */
    static final class Trusted extends AbstractPlayerCommand {
        private final IslandService service;

        Trusted(IslandService service) {
            super("trusted", "List the players trusted on your island");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            IslandPlot plot = IslandProtectCommands.targetIsland(service, ctx, player, false);
            if (plot == null) return;
            IslandPlot fresh = service.registry().findById(plot.id()).orElse(plot);
            IslandSettingsPage.open(service, player, ref, store, fresh, IslandSettingsPage.Tab.TRUST);   // batch 13 (item 29): the menu, plus the text below
            String where = IslandProtectCommands.label(service, fresh);
            Map<String, String> visit = IslandTrust.visitPlayers(fresh.id());
            Map<String, String> chest = IslandTrust.chestPlayers(fresh.id());
            if (fresh.trustedPlayers().isEmpty() && visit.isEmpty() && chest.isEmpty()) {
                IslandCommand.say(ctx, "Nobody is trusted on " + where + ". Use /island trust <player> [build|visit|chest].");
                return;
            }
            if (!fresh.trustedPlayers().isEmpty()) {
                StringBuilder sb = new StringBuilder();
                for (String u : fresh.trustedPlayers().stream().sorted().toList()) {
                    if (!sb.isEmpty()) sb.append(", ");
                    sb.append(IslandProtectCommands.displayName(fresh, u));
                }
                IslandCommand.say(ctx, "Can build on " + where + ": " + sb);
            }
            if (!chest.isEmpty()) {
                StringBuilder sb = new StringBuilder();
                chest.forEach((u, n) -> {
                    if (!sb.isEmpty()) sb.append(", ");
                    sb.append(n).append(" (").append(IslandTrust.chestsOf(fresh.id(), u).size()).append(" chests)");
                });
                IslandCommand.say(ctx, "Can open picked chests: " + sb + ". /island chest list shows which.");
            }
            if (!visit.isEmpty()) {
                IslandCommand.say(ctx, "Visitor friends: " + String.join(", ", visit.values()));
            }
        }
    }

    /** /island chest list | done : chests shared with chest-level players. */
    static final class ChestCmd extends AbstractPlayerCommand {
        private final IslandService service;

        ChestCmd(IslandService service) {
            super("chest", "Chests shared with chest-trusted players: menu, list, or done to stop picking");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            MultiWord.addTo(this, "menu, list, or done to stop picking", "action", 1,
                    (ctx, store, ref, player, world, text) -> chest(ctx, player, text.toLowerCase(java.util.Locale.ROOT)));
        }

        /** Alone: the menu. */
        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            chest(ctx, player, "menu");
        }

        private void chest(CommandContext ctx, PlayerRef player, String typed) {
            String a = FrenchCommands.word(typed);
            if (a.equals("done")) {
                IslandTrust.Pick p = IslandTrust.picking(player.getUuid());
                IslandTrust.stopPicking(player.getUuid());
                IslandCommand.say(ctx, p == null ? "You weren't picking chests." : "Done picking chests for " + p.name() + ".");
                return;
            }
            IslandPlot plot = IslandProtectCommands.targetIsland(service, ctx, player, false);
            if (plot == null) return;
            if (a.equals("menu")) {   // Pull #21
                IslandChestsPage.open(service, player, plot, null);
                return;
            }
            Map<String, String> chest = IslandTrust.chestPlayers(plot.id());
            if (chest.isEmpty()) {
                IslandCommand.say(ctx, "No chests are shared. Use /island trust <player> chest, then open the chests to share.");
                return;
            }
            java.util.Map<String, java.util.List<String>> byChest = new java.util.TreeMap<>();
            chest.forEach((u, n) -> {
                for (String c : IslandTrust.chestsOf(plot.id(), u)) byChest.computeIfAbsent(c, k -> new java.util.ArrayList<>()).add(n);
            });
            if (byChest.isEmpty()) {
                IslandCommand.say(ctx, String.join(", ", chest.values()) + " can't open any chest yet. Run /island trust <player> chest and open chests to share them.");
                return;
            }
            IslandCommand.say(ctx, "Shared chests on " + IslandProtectCommands.label(service, plot) + ":");
            byChest.forEach((c, names) -> IslandCommand.say(ctx, "Chest at " + c.replace(",", ", ") + ": " + String.join(", ", names)));
        }
    }
}
