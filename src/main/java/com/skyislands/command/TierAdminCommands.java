package com.skyislands.command;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.OptionalArg;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;
import com.hypixel.hytale.server.core.permissions.PermissionsModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.skyislands.IslandService;
import com.skyislands.grid.Tiers;

import javax.annotation.Nonnull;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * /iadmin tier &lt;player&gt; [tierName|default]
 *
 * <p>Without a tier name: shows the player's rank tier and limits. With one: grants that tier by
 * adding the permission "skyislands.tier.&lt;name&gt;" to the player (and removing their other
 * directly granted tier nodes). Tiers granted through a permission group are not touched; change
 * those with /perm group add|remove.
 */
public final class TierAdminCommands {

    private TierAdminCommands() {
    }

    public static void addToAdmin(@Nonnull AbstractCommandCollection admin, @Nonnull IslandService service) {
        admin.addSubCommand(new Tier(service));
    }

    static final class Tier extends CommandBase {
        private final IslandService service;
        private final RequiredArg<PlayerRef> player;
        private final OptionalArg<String> tierName;

        Tier(IslandService service) {
            super("tier", "Show or set a player's rank tier (island width and count limits)");
            this.service = service;
            this.player = withRequiredArg("player", "An online player", ArgTypes.PLAYER_REF);
            this.tierName = withOptionalArg("tierName", "Tier name, or default", ArgTypes.STRING);
            addUsageVariant(new Named());   // "tier Sam vip" without --tierName=
        }

        /** /iadmin tier <player> <tier> */
        private final class Named extends CommandBase {
            private final RequiredArg<PlayerRef> who;
            private final RequiredArg<String> tier;

            Named() {
                super("Set a player's rank tier");
                this.who = withRequiredArg("player", "An online player", ArgTypes.PLAYER_REF);
                this.tier = withRequiredArg("tier", "Tier name, or default", ArgTypes.STRING);
            }

            @Override
            protected void executeSync(@Nonnull CommandContext ctx) {
                set(ctx, ctx.get(who), ctx.get(tier));
            }
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            PlayerRef target = ctx.get(player);
            if (ctx.provided(tierName)) set(ctx, target, ctx.get(tierName));
            else show(ctx, target);
        }

        private void set(CommandContext ctx, PlayerRef target, String text) {
            String name = text.trim().toLowerCase(java.util.Locale.ROOT);
            Tiers.Tier wanted = Tiers.byName(name);
            if (wanted == null) {
                StringBuilder names = new StringBuilder();
                for (Tiers.Tier t : Tiers.all()) {
                    names.append(names.length() == 0 ? "" : ", ").append(t.name());
                }
                IslandCommand.say(ctx, "Unknown tier \"" + name + "\". Available tiers: " + names + ".");
                return;
            }
            UUID uuid = target.getUuid();
            try {
                PermissionsModule perms = PermissionsModule.get();
                Set<String> remove = new HashSet<>();
                for (Tiers.Tier t : Tiers.all()) {
                    if (perms.hasUserGrant(uuid, t.permission())) {
                        remove.add(t.permission());
                    }
                }
                boolean isDefault = wanted == Tiers.defaultTier();
                remove.remove(wanted.permission());
                if (!remove.isEmpty()) {
                    perms.removeUserPermission(uuid, remove);
                }
                if (!isDefault) {
                    perms.addUserPermission(uuid, Set.of(wanted.permission()));
                } else {
                    perms.removeUserPermission(uuid, Set.of(wanted.permission()));
                }
            } catch (Throwable t) {
                IslandCommand.say(ctx, "Could not change the tier: " + t.getMessage()
                        + ". Grant the permission manually: /perm user add " + uuid + " " + wanted.permission());
                return;
            }
            IslandCommand.say(ctx, target.getUsername() + " is now tier \"" + IslandService.tierNameFor(target)
                    + "\" (width up to " + IslandService.maxWidthFor(target) + ", up to "
                    + describeIslands(service.maxIslandsFor(target)) + " islands).");
            if (!IslandService.tierNameFor(target).equals(wanted.name())) {
                IslandCommand.say(ctx, "Note: " + target.getUsername() + " still holds a higher tier through a permission group "
                        + "or the operator status, which takes priority.");
            }
            target.sendMessage(com.skyislands.social.Fr.raw(target, "[Sky Islands] Your rank is now \"" + wanted.name() + "\": islands up to "
                    + wanted.maxWidth() + " blocks wide, up to " + wanted.maxIslands() + " islands."));
        }

        private void show(CommandContext ctx, PlayerRef target) {
            String uuid = target.getUuid().toString();
            int owned = service.registry().findAllByOwner(uuid).size();
            Tiers.Tier t = Tiers.tierFor(target);
            IslandCommand.say(ctx, target.getUsername() + ": tier \"" + t.name() + "\", max width "
                    + IslandService.maxWidthFor(target) + ", owns " + owned + " of "
                    + describeIslands(service.maxIslandsFor(target)) + " islands"
                    + (service.limits().hasCustomLimit(uuid) ? " (custom island limit)." : "."));
            StringBuilder sb = new StringBuilder("Tiers:");
            for (Tiers.Tier x : Tiers.all()) {
                sb.append(" ").append(x.name()).append(" (").append(x.maxWidth()).append(" wide, ")
                        .append(x.maxIslands()).append(" islands, ").append(x.maxStalls()).append(x.maxStalls() == 1 ? " stall);" : " stalls);");
            }
            IslandCommand.say(ctx, sb.toString());
            IslandCommand.say(ctx, "Grant with: /iadmin tier <player> <tier>, or /perm user add <uuid> skyislands.tier.<tier>, "
                    + "or for a group /perm group add <group> skyislands.tier.<tier>.");
        }

        private static String describeIslands(int n) {
            return n == Integer.MAX_VALUE ? "unlimited" : String.valueOf(n);
        }
    }
}
