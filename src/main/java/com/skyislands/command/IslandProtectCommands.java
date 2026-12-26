package com.skyislands.command;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.NameMatching;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.protect.IslandFlags;
import com.skyislands.protect.IslandProtection;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * /island trust &lt;player&gt; (or invite) | untrust &lt;player&gt; | trusted |
 * permissions | permissions &lt;setting&gt; &lt;on|off&gt; | border
 *
 * <p>Each acts on the island the sender is standing on if they own it (admins: any island they
 * stand on), otherwise on their island #1.
 */
public final class IslandProtectCommands {

    private IslandProtectCommands() {
    }

    /** Adds all the subcommands to /island. Call from IslandCommand's constructor: addTo(this, service). */
    public static void addTo(@Nonnull AbstractCommand island, @Nonnull IslandService service) {
        island.addSubCommand(new Trust(service));
        island.addSubCommand(new Trust(service, "invite", "Invite a friend to build on your island (same as /i trust)"));
        island.addSubCommand(new Untrust(service));
        island.addSubCommand(new Trusted(service));
        island.addSubCommand(new Permissions(service));
        island.addSubCommand(new Border(service));
    }

    // ------------------------------------------------------------------ shared

    /** The island this command should act on, or null (a message has been sent). */
    @Nullable
    static IslandPlot targetIsland(IslandService service, CommandContext ctx, PlayerRef player, boolean allowStarter) {
        String uuid = player.getUuid().toString();
        IslandPlot here = islandHere(service, player, allowStarter);
        if (here != null) return here;
        List<IslandPlot> mine = service.registry().findAllByOwner(uuid);
        if (mine.isEmpty()) {
            IslandCommand.say(ctx, "You don't own an island yet. Use /i create.");
            return null;
        }
        return mine.get(0);
    }

    /** The island this player stands on, when it is theirs (or they are an admin), else null. */
    @Nullable
    static IslandPlot islandHere(IslandService service, PlayerRef player, boolean allowStarter) {
        String uuid = player.getUuid().toString();
        boolean admin = IslandProtection.isAdmin(player);
        IslandPlot here = null;
        try {
            Vector3d pos = player.getTransform().getPosition();
            here = new IslandProtection(service.registry()).plotAt((int) Math.floor(pos.x), (int) Math.floor(pos.z));
        } catch (RuntimeException ignored) {
            // no position yet: fall back to island #1
        }
        if (here != null && (here.ownerUuid().equals(uuid) || admin) && (allowStarter || !here.isStarter())) {
            return here;
        }
        return null;
    }

    public static String label(IslandService service, IslandPlot plot) {
        if (plot.isStarter()) return "the Starter Lobby";
        List<IslandPlot> all = service.registry().findAllByOwner(plot.ownerUuid());
        int n = all.indexOf(plot) + 1;
        String who = plot.ownerName().isEmpty() ? "" : plot.ownerName() + "'s ";
        return com.skyislands.social.Visits.labelOr(plot, who + "island" + (n > 0 && all.size() > 1 ? " #" + n : ""));
    }

    @Nullable
    static PlayerRef onlineByName(String name) {
        try {
            return Universe.get().getPlayerByUsername(name, NameMatching.EXACT_IGNORE_CASE);
        } catch (RuntimeException e) {
            return null;
        }
    }

    static String displayName(IslandPlot plot, String uuid) {
        String n = IslandFlags.get().trustedName(plot.id(), uuid);
        if (n != null) return n;
        PlayerRef online = IslandService.onlinePlayer(uuid);
        return online != null ? online.getUsername() : uuid;
    }

    // ------------------------------------------------------------------ trust / untrust / trusted

    /** /island trust <player> */
    static final class Trust extends AbstractPlayerCommand {
        private final IslandService service;
        private final RequiredArg<String> name;

        Trust(IslandService service) {
            this(service, "trust", "Let a player build on your island");
        }

        Trust(IslandService service, String commandName, String description) {
            super(commandName, description);
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            this.name = withRequiredArg("player", "Name of an online player", ArgTypes.STRING);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            IslandPlot plot = targetIsland(service, ctx, player, false);
            if (plot == null) return;
            PlayerRef target = onlineByName(ctx.get(name));
            if (target == null) {
                IslandCommand.say(ctx, "No online player called " + ctx.get(name) + ". They need to be online to be trusted.");
                return;
            }
            String tUuid = target.getUuid().toString();
            if (tUuid.equals(plot.ownerUuid())) {
                IslandCommand.say(ctx, "That's the island's owner already.");
                return;
            }
            // Re-read the plot so we don't overwrite a change made since.
            IslandPlot fresh = service.registry().findById(plot.id()).orElse(plot);
            if (fresh.trustedPlayers().contains(tUuid)) {
                IslandCommand.say(ctx, target.getUsername() + " is already trusted on " + label(service, fresh) + ".");
                return;
            }
            Set<String> trusted = new HashSet<>(fresh.trustedPlayers());
            trusted.add(tUuid);
            service.registry().replace(fresh.withTrusted(trusted));
            IslandFlags.get().rememberTrustedName(fresh.id(), tUuid, target.getUsername());
            IslandCommand.say(ctx, target.getUsername() + " can now build on " + label(service, fresh) + ".");
            target.sendMessage(com.skyislands.social.Fr.raw(target, "[Sky Islands] " + player.getUsername()
                    + " trusted you on " + label(service, fresh) + ". You can build there now."));
        }
    }

    /** /island untrust <player>  (works for offline players by their remembered name, or a UUID) */
    static final class Untrust extends AbstractPlayerCommand {
        private final IslandService service;
        private final RequiredArg<String> name;

        Untrust(IslandService service) {
            super("untrust", "Stop a player from building on your island");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            this.name = withRequiredArg("player", "Player name (see /i trusted)", ArgTypes.STRING);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            IslandPlot plot = targetIsland(service, ctx, player, false);
            if (plot == null) return;
            IslandPlot fresh = service.registry().findById(plot.id()).orElse(plot);
            String arg = ctx.get(name).trim();
            String tUuid = IslandFlags.get().findTrustedUuidByName(fresh.id(), arg);
            if (tUuid == null) {
                PlayerRef online = onlineByName(arg);
                if (online != null) tUuid = online.getUuid().toString();
            }
            if (tUuid == null) {
                try {
                    tUuid = UUID.fromString(arg).toString();
                } catch (IllegalArgumentException ignored) {
                    // not a UUID
                }
            }
            if (tUuid == null || !fresh.trustedPlayers().contains(tUuid)) {
                IslandCommand.say(ctx, arg + " isn't trusted on " + label(service, fresh) + ". See /i trusted.");
                return;
            }
            String shown = displayName(fresh, tUuid);
            Set<String> trusted = new HashSet<>(fresh.trustedPlayers());
            trusted.remove(tUuid);
            service.registry().replace(fresh.withTrusted(trusted));
            IslandFlags.get().forgetTrustedName(fresh.id(), tUuid);
            IslandCommand.say(ctx, shown + " can no longer build on " + label(service, fresh) + ".");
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
            IslandPlot plot = targetIsland(service, ctx, player, false);
            if (plot == null) return;
            IslandPlot fresh = service.registry().findById(plot.id()).orElse(plot);
            if (fresh.trustedPlayers().isEmpty()) {
                IslandCommand.say(ctx, "Nobody is trusted on " + label(service, fresh) + ". Use /i trust <player>.");
                return;
            }
            StringBuilder sb = new StringBuilder();
            for (String u : fresh.trustedPlayers().stream().sorted().toList()) {
                if (!sb.isEmpty()) sb.append(", ");
                sb.append(displayName(fresh, u));
            }
            IslandCommand.say(ctx, "Trusted on " + label(service, fresh) + ": " + sb);
        }
    }

    // ------------------------------------------------------------------ permissions

    /** The short name players type for a setting (each one is accepted by IslandFlags.Flag.parse). */
    static String settingName(IslandFlags.Flag f) {
        return switch (f) {
            case VISITORS_CAN_OPEN_DOORS -> "doors";
            case VISITORS_CAN_USE_CONTAINERS -> "chests";
            case PVP -> "pvp";
            case VISITORS_CAN_USE_FURNITURE -> "furniture";
            case VISITORS_CAN_PICK_UP -> "pickup";
            default -> f.key; // a flag added later still shows up by its file key
        };
    }

    static String settingList() {
        StringBuilder sb = new StringBuilder();
        for (IslandFlags.Flag f : IslandFlags.Flag.values()) {
            if (!sb.isEmpty()) sb.append(", ");
            sb.append(settingName(f));
        }
        return sb.toString();
    }

    static void showPermissions(IslandService service, CommandContext ctx, IslandPlot plot) {
        IslandCommand.say(ctx, "What visitors can do on " + label(service, plot) + ":");
        for (IslandFlags.Flag f : IslandFlags.Flag.values()) {
            boolean on = IslandFlags.get().get(plot.id(), f);
            IslandCommand.say(ctx, "  " + settingName(f) + ": " + (on ? "ON" : "OFF") + "  - " + f.description);
        }
        IslandCommand.say(ctx, "Change one with /i permissions <" + settingList().replace(", ", "|")
                + "> <on|off>. Trusted players can always open doors and chests.");
    }

    /** /island permissions  (shows the settings; the usage variant below changes one) */
    static final class Permissions extends AbstractPlayerCommand {
        private final IslandService service;

        Permissions(IslandService service) {
            super("permissions", "See or change what visitors can do on your island");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            addUsageVariant(new PermissionsSet(service));
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            IslandPlot plot = targetIsland(service, ctx, player, false);
            if (plot != null) IslandSettingsPage.open(service, player, ref, store, plot, IslandSettingsPage.Tab.PERMS);   // batch 13 (item 25): a menu
        }
    }

    /** /island permissions <setting> <on|off> */
    static final class PermissionsSet extends AbstractPlayerCommand {
        private final IslandService service;
        private final RequiredArg<String> setting;
        private final RequiredArg<String> value;

        PermissionsSet(IslandService service) {
            super("Turn one of your island's visitor settings on or off");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
            this.setting = withRequiredArg("setting", "One of: " + settingList(), ArgTypes.STRING);
            this.value = withRequiredArg("value", "on or off", ArgTypes.STRING);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            IslandFlags.Flag f = IslandFlags.Flag.parse(ctx.get(setting));
            if (f == null) {
                IslandCommand.say(ctx, "There's no setting called " + ctx.get(setting) + ". Pick one of: " + settingList() + ".");
                return;
            }
            Boolean on = switch (FrenchCommands.word(ctx.get(value)).trim().toLowerCase(Locale.ROOT)) {
                case "on", "true", "yes", "allow", "1" -> Boolean.TRUE;
                case "off", "false", "no", "deny", "0" -> Boolean.FALSE;
                default -> null;
            };
            if (on == null) {
                IslandCommand.say(ctx, "Use on or off, like /i permissions " + settingName(f) + " on.");
                return;
            }
            // Only owners (and admins) get here with an island: targetIsland never returns
            // someone else's island to a non-admin, and never the Starter Lobby.
            IslandPlot plot = targetIsland(service, ctx, player, false);
            if (plot == null) return;
            IslandFlags.get().set(plot.id(), f, on);
            IslandCommand.say(ctx, on ? settingName(f) + " is now ON on " + label(service, plot) + ". " + f.description + "."
                    : settingName(f) + " is now OFF on " + label(service, plot) + ".");
        }
    }

    // ------------------------------------------------------------------ border

    /** /island border: where the protected square of the island you stand on (or your island #1) is. */
    static final class Border extends AbstractPlayerCommand {
        private final IslandService service;

        Border(IslandService service) {
            super("border", "Show where your island's protected area ends (walls of light for 10 seconds)");
            setPermissionGroup(GameMode.Adventure);
            this.service = service;
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            IslandPlot plot = com.skyislands.social.Chat.islandUnder(player);
            if (plot == null || plot.isStarter()) {
                // Pull #30: in the lobby, the open sky or another world: their own island when its edge is close enough to see, else
                // a word about it. Before, the button could seem to do nothing there.
                List<IslandPlot> mine = service.registry().findAllByOwner(player.getUuid().toString());
                if (mine.isEmpty()) {
                    IslandCommand.say(ctx, "You don't have an island yet. Use /i create.");
                    return;
                }
                plot = IslandService.isSkyWorld(world) ? nearest(mine, player.getTransform().getPosition()) : null;
                if (plot == null) {
                    IslandCommand.say(ctx, "Your island is too far away to see its border. Go there first with /i home, then try again.");
                    return;
                }
            }
            int[] b = IslandProtection.claimBounds(plot);
            IslandCommand.say(ctx, "Protected area of " + label(service, plot) + ": " + (b[2] - b[0] + 1) + " x " + (b[3] - b[1] + 1)
                    + " blocks, at every height.");
            String err = com.skyislands.social.SocialService.showBorder(player, plot);   // batch 13 (item 34)
            IslandCommand.say(ctx, err != null ? err : "Walls of golden light show the edge for 10 seconds.");
            com.skyislands.protect.ProtectionConfig cfg = com.skyislands.protect.ProtectionConfig.get();
            if (cfg.buildOnlyInClaims()) {
                IslandCommand.say(ctx, "Outside protected areas nobody but admins builds, except in a strip shared with an ally (/i ally).");
            }
        }

        /** The closest of these islands whose edge is at most 300 blocks away, or null. */
        private static IslandPlot nearest(List<IslandPlot> islands, Vector3d at) {
            IslandPlot best = null;
            double near = 300;
            for (IslandPlot p : islands) {
                if (!com.skyislands.grid.Realms.current(p)) continue;   // from an old sky world: nothing to see
                int[] b = IslandProtection.claimBounds(p);
                double far = Math.hypot(Math.max(0, Math.max(b[0] - at.x, at.x - b[2] - 1)), Math.max(0, Math.max(b[1] - at.z, at.z - b[3] - 1)));
                if (far <= near) {
                    near = far;
                    best = p;
                }
            }
            return best;
        }
    }
}
