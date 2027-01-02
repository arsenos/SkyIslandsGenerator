package com.skyislands.social;

import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.permissions.PermissionsModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.skyislands.moderation.Moderation;
import com.skyislands.protect.IslandProtection;

import javax.annotation.Nonnull;
import java.util.Locale;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Batch 11, item 3: three ranks. Starter (everyone; islands up to 800 wide, set in config.json's
 * first tier), Moderator (skyislands.moderator: reports, rollback help) and Admin (skyislands.admin
 * or an allowed operator). /iadmin rank &lt;player&gt; &lt;starter|moderator|admin&gt; sets it; chat shows
 * [Mod] or [Admin] in front of staff messages.
 */
public final class Ranks {

    private Ranks() {
    }

    /**
     * Pull #14 (item 11): Sam wants the Starter rank to have the basic permissions, not each player. Starter is the
     * server's default permission group (everyone is in it), so the permissions go to that group once
     * (social.json starterGroup, default "Default"). The server's permission code isn't in our build, so the group
     * method is looked up by name: if this server has none, players get them one by one as in batch 13 (and the
     * Thursday list checks the server files).
     */
    private static final Set<String> groupHas = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static volatile boolean groupWayMissing;

    /** Pull #14 (item 11): gives the Starter group (social.json starterGroup) any of these it wasn't given yet. */
    static void grantToGroup(Set<String> all) {
        String group = SocialConfig.get().starterGroup;
        if (groupWayMissing || group == null || group.isBlank()) return;
        Set<String> perms = new java.util.LinkedHashSet<>(all);
        perms.removeAll(groupHas);
        if (perms.isEmpty()) return;
        Object module = PermissionsModule.get();
        for (String name : new String[]{"addGroupPermission", "addGroupPermissions", "addPermissionToGroup"}) {
            for (java.lang.reflect.Method m : module.getClass().getMethods()) {
                if (!m.getName().equals(name) || m.getParameterCount() != 2 || m.getParameterTypes()[0] != String.class) continue;
                try {
                    Class<?> second = m.getParameterTypes()[1];
                    if (second.isAssignableFrom(Set.class) || second.isAssignableFrom(java.util.LinkedHashSet.class)) {
                        m.invoke(module, group.strip(), perms);
                    } else if (second == String.class) {
                        for (String perm : perms) m.invoke(module, group.strip(), perm);
                    } else {
                        continue;
                    }
                    groupHas.addAll(perms);
                    SocialStore.LOG.at(java.util.logging.Level.INFO).log("[SkyIslands] The " + group.strip()
                            + " group (Starter rank) has the basic permissions: " + String.join(", ", perms));
                    return;
                } catch (ReflectiveOperationException | RuntimeException e) {
                    SocialStore.LOG.at(java.util.logging.Level.WARNING).log("[SkyIslands] Could not give the " + group.strip()
                            + " group its basic permissions: " + e);
                }
            }
        }
        SocialStore.LOG.at(java.util.logging.Level.INFO).log("[SkyIslands] This server has no way for the mod to give a group"
                + " permissions; each player gets the basic permissions directly.");
        groupWayMissing = true;
    }

    /** Command names whose permission every player needs (Sam: /tpa for everyone). */
    private static final String[] TP_COMMANDS = {"tpa", "tpaccept", "tpaaccept", "tpdeny", "tpadeny", "tpahere", "tpacancel"};
    private static volatile Set<String> commandNodes;

    /**
     * Pull #15 (item 20): /tpa still didn't work for Poluxa, most likely because the permission names we gave aren't
     * the ones the tpa commands check. This reads the registered commands (by reflection, the server's command code
     * isn't in our build) and takes the permission each tpa command asks for. Logged once.
     */
    static Set<String> commandNodes() {
        Set<String> found = commandNodes;
        if (found != null) return found;
        Set<String> out = new java.util.LinkedHashSet<>();
        Set<String> wanted = Set.of(TP_COMMANDS);
        try {
            Object cm = com.hypixel.hytale.server.core.command.system.CommandManager.get();
            for (java.lang.reflect.Method m : cm.getClass().getMethods()) {
                if (m.getParameterCount() != 0) continue;
                Object v;
                try {
                    if (!java.util.Map.class.isAssignableFrom(m.getReturnType())
                            && !java.util.Collection.class.isAssignableFrom(m.getReturnType())) continue;
                    v = m.invoke(cm);
                } catch (ReflectiveOperationException | RuntimeException e) {
                    continue;
                }
                java.util.Collection<?> items = v instanceof java.util.Map<?, ?> mm ? mm.values()
                        : v instanceof java.util.Collection<?> cc ? cc : List.of();
                for (Object cmd : items) {
                    if (cmd == null) continue;
                    String name = callString(cmd, "getName");
                    if (name == null || !wanted.contains(name.toLowerCase(Locale.ROOT))) continue;
                    for (String getter : new String[]{"getPermission", "getRequiredPermission", "getPermissionNode"}) {
                        String node = callString(cmd, getter);
                        if (node != null && !node.isBlank()) out.add(node.strip());
                    }
                }
            }
        } catch (RuntimeException | LinkageError e) {
            SocialStore.LOG.at(java.util.logging.Level.INFO).log("[SkyIslands] Could not read the tpa commands' permissions: " + e);
        }
        SocialStore.LOG.at(java.util.logging.Level.INFO).log("[SkyIslands] tpa command permissions found on this server: "
                + (out.isEmpty() ? "none (using the names in social.json)" : String.join(", ", out)));
        if (!out.isEmpty()) commandNodes = out;   // empty: look again next join (EssentialsPlus may load later)
        return out;
    }

    @javax.annotation.Nullable
    private static String callString(Object o, String method) {
        try {
            java.lang.reflect.Method m = o.getClass().getMethod(method);
            if (m.getParameterCount() != 0) return null;
            Object r = m.invoke(o);
            return r == null ? null : String.valueOf(r);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private static volatile Boolean luckPerms;

    private static boolean hasLuckPerms() {
        Boolean b = luckPerms;
        if (b == null) {
            try {
                Class.forName("net.luckperms.api.LuckPerms");
                b = true;
            } catch (ClassNotFoundException | LinkageError e) {
                b = false;
            }
            luckPerms = b;
        }
        return b;
    }

    /**
     * Batch 13 (item 35), Pull #15 (item 20): on every join (new and existing players, Poluxa included, nothing
     * for Sam to type or delete) the player gets social.json's basicPermissions plus the permissions the server's
     * tpa commands ask for: through the Starter group where the server lets the mod, and straight to the player as
     * well (Pull #14 took the personal ones back when the group seemed to work; that's gone). With LuckPerms the
     * same permissions are also set through it.
     */
    public static void grantBasics(@Nonnull PlayerRef p) {
        Set<String> perms = new java.util.LinkedHashSet<>();
        List<String> list = SocialConfig.get().basicPermissions;
        if (list != null) for (String perm : list) if (perm != null && !perm.isBlank()) perms.add(perm.strip());
        perms.addAll(commandNodes());
        if (perms.isEmpty()) return;
        grantToGroup(perms);
        Set<String> missing = new java.util.LinkedHashSet<>();
        for (String perm : perms) {
            try {
                if (!p.hasPermission(perm)) missing.add(perm);
            } catch (RuntimeException e) {
                missing.add(perm);
            }
        }
        if (missing.isEmpty()) return;
        try {
            PermissionsModule.get().addUserPermission(p.getUuid(), missing);
            SocialStore.LOG.at(java.util.logging.Level.INFO).log("[SkyIslands] Gave " + p.getUsername() + " basic permissions: " + String.join(", ", missing));
        } catch (Throwable t) {
            SocialStore.LOG.at(java.util.logging.Level.WARNING).log("[SkyIslands] Could not give basic permissions to " + p.getUsername() + ": " + t);
        }
        if (hasLuckPerms()) {
            try {
                var cm = com.hypixel.hytale.server.core.command.system.CommandManager.get();
                for (String perm : missing) {
                    cm.handleCommand(com.hypixel.hytale.server.core.console.ConsoleSender.INSTANCE,
                            "lp user " + p.getUuid() + " permission set " + perm + " true");
                }
                SocialStore.LOG.at(java.util.logging.Level.INFO).log("[SkyIslands] Also set them for " + p.getUsername() + " through LuckPerms.");
            } catch (Throwable t) {
                SocialStore.LOG.at(java.util.logging.Level.WARNING).log("[SkyIslands] Could not set permissions through LuckPerms: " + t);
            }
        }
    }

    @Nonnull
    public static String nameOf(@Nonnull PlayerRef p) {
        if (IslandProtection.isAdmin(p)) return "Admin";
        if (p.hasPermission(Moderation.MODERATOR_PERMISSION)) return "Moderator";
        return "Starter";
    }

    /** "Admin", "Mod" or "" (Starters get no tag, so chat stays clean). */
    @Nonnull
    static String chatTag(@Nonnull PlayerRef p) {
        try {
            if (IslandProtection.isAdmin(p)) return "Admin";
            if (p.hasPermission(Moderation.MODERATOR_PERMISSION)) return "Mod";
        } catch (RuntimeException ignored) {
            // permissions not ready
        }
        return "";
    }

    /** /iadmin rank &lt;player&gt; &lt;starter|moderator|admin&gt; (and /iadmin rank &lt;player&gt; to show it). */
    public static final class RankCmd extends CommandBase {
        private final RequiredArg<PlayerRef> player;
        private final RequiredArg<String> rank;

        public RankCmd() {
            super("rank", "Set a player's rank: starter, moderator or admin");
            this.player = withRequiredArg("player", "An online player", ArgTypes.PLAYER_REF);
            this.rank = withRequiredArg("rank", "starter, moderator or admin", ArgTypes.STRING);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            PlayerRef target = ctx.get(player);
            String r = com.skyislands.command.FrenchCommands.word(ctx.get(rank)).strip().toLowerCase(Locale.ROOT);
            boolean mod = r.startsWith("mod");
            boolean admin = r.startsWith("admin");
            if (!mod && !admin && !r.startsWith("starter") && !r.startsWith("player")) {
                ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, SocialStore.PREFIX + "Ranks: starter, moderator, admin."));
                return;
            }
            UUID uuid = target.getUuid();
            try {
                PermissionsModule perms = PermissionsModule.get();
                // Pull #62: an admin has every /iadmin command too, so only who has all rights (operator, console) makes or unmakes one
                if ((admin || target.hasPermission(IslandProtection.ADMIN_PERMISSION)) && !ctx.sender().hasPermission(com.skyislands.grid.SkyGrid.UNLIMITED_PERMISSION)) {
                    ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, SocialStore.PREFIX + "Only an operator can make or remove an admin."));
                    return;
                }
                String all = com.skyislands.command.IslandAdminCommand.allOfIt();
                Set<String> tools = all == null ? Set.of() : Set.of(all, all + ".*");
                perms.removeUserPermission(uuid, Set.of(Moderation.MODERATOR_PERMISSION, IslandProtection.ADMIN_PERMISSION));
                if (!tools.isEmpty()) perms.removeUserPermission(uuid, tools);
                if (admin && !tools.isEmpty()) perms.addUserPermission(uuid, tools);
                if (mod) perms.addUserPermission(uuid, Set.of(Moderation.MODERATOR_PERMISSION));
                if (admin) perms.addUserPermission(uuid, Set.of(IslandProtection.ADMIN_PERMISSION, Moderation.MODERATOR_PERMISSION));
            } catch (Throwable t) {
                ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, SocialStore.PREFIX + "Could not change the rank: " + t.getMessage()
                        + ". Grant it by hand: /perm user add " + uuid + " " + (admin ? IslandProtection.ADMIN_PERMISSION
                        : Moderation.MODERATOR_PERMISSION)));
                return;
            }
            String now = nameOf(target);
            ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, SocialStore.PREFIX + target.getUsername() + " is now " + now + "."));
            if (!now.toLowerCase(Locale.ROOT).startsWith(r.substring(0, Math.min(3, r.length())))) {
                ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, SocialStore.PREFIX + "Note: " + target.getUsername() + " still has a higher rank "
                        + "through a permission group or operator status, which takes priority."));
            }
            target.sendMessage(com.skyislands.social.Fr.raw(target, SocialStore.PREFIX + (Lang.FR.equals(Lang.of(target)) ? "Ton rang est maintenant : " : "Your rank is now: ")
                    + Fr.text(target, now) + ".").color(Tone.NEWS.hex));
        }
    }
}
