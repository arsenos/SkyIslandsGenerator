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
 * or an allowed operator). /islandadmin rank &lt;player&gt; &lt;starter|moderator|admin&gt; sets it; chat shows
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
     * @return true if the group has them now
     */
    private static volatile Boolean groupDone;

    static boolean grantToGroup() {
        Boolean done = groupDone;
        if (done != null) return done;
        List<String> list = SocialConfig.get().basicPermissions;
        String group = SocialConfig.get().starterGroup;
        if (list == null || list.isEmpty() || group == null || group.isBlank()) {
            groupDone = false;
            return false;
        }
        Set<String> perms = new java.util.LinkedHashSet<>();
        for (String perm : list) if (perm != null && !perm.isBlank()) perms.add(perm.strip());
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
                    SocialStore.LOG.at(java.util.logging.Level.INFO).log("[SkyIslands] The " + group.strip()
                            + " group (Starter rank) has the basic permissions: " + String.join(", ", perms));
                    groupDone = true;
                    return true;
                } catch (ReflectiveOperationException | RuntimeException e) {
                    SocialStore.LOG.at(java.util.logging.Level.WARNING).log("[SkyIslands] Could not give the " + group.strip()
                            + " group its basic permissions: " + e);
                }
            }
        }
        SocialStore.LOG.at(java.util.logging.Level.INFO).log("[SkyIslands] This server has no way for the mod to give a group"
                + " permissions; each player gets the basic permissions instead.");
        groupDone = false;
        return false;
    }

    /** Takes back the basic permissions batch 13 gave this player one by one (the group has them now). */
    private static void takeBackPersonal(@Nonnull PlayerRef p, Set<String> perms) {
        try {
            Object module = PermissionsModule.get();
            for (java.lang.reflect.Method m : module.getClass().getMethods()) {
                if (!m.getName().equals("removeUserPermission") || m.getParameterCount() != 2) continue;
                if (m.getParameterTypes()[0] != UUID.class || !m.getParameterTypes()[1].isAssignableFrom(Set.class)) continue;
                m.invoke(module, p.getUuid(), perms);
                return;
            }
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            // nothing to take back, or no way to: harmless, the group has them anyway
        }
    }

    /** Batch 13 (item 35): adds social.json's basicPermissions to the player (once per join; adding twice is harmless). */
    public static void grantBasics(@Nonnull PlayerRef p) {
        List<String> list = SocialConfig.get().basicPermissions;
        if (list == null || list.isEmpty()) return;
        if (grantToGroup()) {   // Pull #14 (item 11)
            Set<String> perms = new java.util.LinkedHashSet<>();
            for (String perm : list) if (perm != null && !perm.isBlank()) perms.add(perm.strip());
            takeBackPersonal(p, perms);
            boolean has = true;
            for (String perm : perms) {
                try {
                    if (!p.hasPermission(perm)) has = false;
                } catch (RuntimeException e) {
                    has = false;
                }
            }
            if (has) return;
            // the player isn't in that group after all (wrong group name?): give them back one by one
            SocialStore.LOG.at(java.util.logging.Level.WARNING).log("[SkyIslands] " + p.getUsername() + " doesn't get the basic"
                    + " permissions from the " + SocialConfig.get().starterGroup + " group; check starterGroup in social.json."
                    + " Giving them to the player directly.");
        }
        Set<String> missing = new java.util.LinkedHashSet<>();
        for (String perm : list) {
            if (perm == null || perm.isBlank()) continue;
            try {
                if (!p.hasPermission(perm.strip())) missing.add(perm.strip());
            } catch (RuntimeException e) {
                missing.add(perm.strip());
            }
        }
        if (missing.isEmpty()) return;
        try {
            PermissionsModule.get().addUserPermission(p.getUuid(), missing);
            SocialStore.LOG.at(java.util.logging.Level.INFO).log("[SkyIslands] Gave " + p.getUsername() + " basic permissions: " + String.join(", ", missing));
        } catch (Throwable t) {
            SocialStore.LOG.at(java.util.logging.Level.WARNING).log("[SkyIslands] Could not give basic permissions to " + p.getUsername() + ": " + t);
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

    /** /islandadmin rank &lt;player&gt; &lt;starter|moderator|admin&gt; (and /islandadmin rank &lt;player&gt; to show it). */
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
            String r = ctx.get(rank).strip().toLowerCase(Locale.ROOT);
            boolean mod = r.startsWith("mod");
            boolean admin = r.startsWith("admin");
            if (!mod && !admin && !r.startsWith("starter") && !r.startsWith("player")) {
                ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, SocialStore.PREFIX + "Ranks: starter, moderator, admin."));
                return;
            }
            UUID uuid = target.getUuid();
            try {
                PermissionsModule perms = PermissionsModule.get();
                perms.removeUserPermission(uuid, Set.of(Moderation.MODERATOR_PERMISSION, IslandProtection.ADMIN_PERMISSION));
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
                    + now + ".").color("#ffd27f"));
        }
    }
}
