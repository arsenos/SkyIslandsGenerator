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
 * /island trust &lt;player&gt; [build|containers]   (invite = same; default build, as before)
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
        boolean isContainers = IslandTrust.levelOf(fresh, tUuid) == IslandTrust.Level.CONTAINERS;
        if (level == IslandTrust.Level.BUILD) {
            if (isBuild) {
                IslandCommand.say(ctx, target.getUsername() + " can already build on " + where + ".");
                return;
            }
            if (isContainers) IslandTrust.removeContainers(fresh.id(), tUuid);
            Set<String> trusted = new HashSet<>(fresh.trustedPlayers());
            trusted.add(tUuid);
            service.registry().replace(fresh.withTrusted(trusted));
            IslandFlags.get().rememberTrustedName(fresh.id(), tUuid, target.getUsername());
            IslandCommand.say(ctx, target.getUsername() + " can now build on " + where + ".");
            target.sendMessage(Message.raw("[Sky Islands] " + player.getUsername() + " trusted you on " + where
                    + ". You can build there now."));
        } else {
            if (isContainers) {
                IslandCommand.say(ctx, target.getUsername() + " can already open chests and doors on " + where + ".");
                return;
            }
            if (isBuild) {
                Set<String> trusted = new HashSet<>(fresh.trustedPlayers());
                trusted.remove(tUuid);
                service.registry().replace(fresh.withTrusted(trusted));
                IslandFlags.get().forgetTrustedName(fresh.id(), tUuid);
            }
            IslandTrust.addContainers(fresh.id(), tUuid, target.getUsername());
            IslandCommand.say(ctx, target.getUsername() + " can now open chests and doors on " + where
                    + ", but not build" + (isBuild ? " any more." : "."));
            target.sendMessage(Message.raw("[Sky Islands] " + player.getUsername() + " lets you open chests and doors on "
                    + where + "."));
        }
    }

    /** /island trust <player> (build) */
    static final class Trust extends AbstractPlayerCommand {
        private final IslandService service;
        private final RequiredArg<String> name;

        Trust(IslandService service, String commandName, String description) {
            super(commandName, description);
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            this.name = withRequiredArg("player", "Name of an online player", ArgTypes.STRING);
            addUsageVariant(new TrustLevel(service));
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
            super("Trust a player at a level: build (default) or containers (chests and doors only)");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            this.name = withRequiredArg("player", "Name of an online player", ArgTypes.STRING);
            this.level = withRequiredArg("level", "build or containers", ArgTypes.STRING);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            IslandTrust.Level l = IslandTrust.Level.parse(ctx.get(level));
            if (l == null) {
                IslandCommand.say(ctx, "Use build or containers, like /island trust " + ctx.get(name) + " containers.");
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
            String where = IslandProtectCommands.label(service, fresh);
            Map<String, String> containers = IslandTrust.containers(fresh.id());
            if (fresh.trustedPlayers().isEmpty() && containers.isEmpty()) {
                IslandCommand.say(ctx, "Nobody is trusted on " + where + ". Use /island trust <player> [build|containers].");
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
            if (!containers.isEmpty()) {
                IslandCommand.say(ctx, "Can open chests and doors on " + where + ": " + String.join(", ", containers.values()));
            }
        }
    }
}
