package com.skyislands.mounts;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.protect.IslandProtection;
import com.skyislands.social.Fr;

import javax.annotation.Nonnull;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * /mount: the menu. /mount summon|dismiss|join are for everybody; give, take, list, set, reset, settings and reload are for admins only.
 * Registered in SkyIslandsPlugin: own(MountCommand::new).
 */
public final class MountCommand extends AbstractPlayerCommand {

    /** What to do, on the world thread. The answer is English; {@link Fr} turns it. */
    private interface Job {
        void run(CommandContext ctx, Store<EntityStore> store, Ref<EntityStore> ref, PlayerRef me);
    }

    public MountCommand() {
        super("mount", "Your flying mounts / Tes montures volantes");
        setPermissionGroup(GameMode.Adventure);
        addSubCommand(new Simple("menu", "Open the mount menu", false, (c, s, r, me) -> MountsPage.open(me, r, s)));
        addSubCommand(new Summon());
        addSubCommand(new Simple("dismiss", "Send your mount home", false, (c, s, r, me) -> say(me, Mounts.dismiss(me) ? "Your mount flew home." : "You have no mount out.")));
        addSubCommand(new Join());
        addSubCommand(new Simple("settings", "Numbers of the mounts and mobs", true, (c, s, r, me) -> MountSettingsPage.open(me, r, s)));
        addSubCommand(new Simple("reload", "Read the mount files again", true, (c, s, r, me) -> {
            List<String> bad = Mounts.reload();
            Mounts.log(me.getUsername(), "reload");
            say(me, bad.isEmpty() ? "The mount files are read again." : "Read again. These lines could not be used:");
            if (!bad.isEmpty()) me.sendMessage(com.hypixel.hytale.server.core.Message.raw("  " + String.join(", ", bad)));
        }));
        addSubCommand(new Give(true));
        addSubCommand(new Give(false));
        addSubCommand(new ListOf());
        addSubCommand(new SetOne());
        addSubCommand(new Reset());
    }

    @Override
    protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
        MountsPage.open(player, ref, store);
    }

    static void say(PlayerRef to, String english) {
        to.sendMessage(Fr.raw(to, Fr.PREFIX + english));
    }

    static String name(PlayerRef reader, MountKind k) {
        return Fr.isFrench(reader) ? k.french : k.english;
    }

    /** The name somebody typed, or null and a line that lists the 6. */
    private static MountKind kind(PlayerRef me, String typed) {
        MountKind k = MountKind.of(typed);
        if (k == null) {
            say(me, "There is no mount with that name. These are the 6:");
            StringBuilder s = new StringBuilder("  ");
            for (MountKind m : MountKind.values()) s.append(s.length() > 2 ? ", " : "").append(m.id);
            me.sendMessage(com.hypixel.hytale.server.core.Message.raw(s.toString()));
        }
        return k;
    }

    private static boolean admin(PlayerRef me) {
        if (IslandProtection.isAdmin(me)) return true;
        say(me, "Only an admin can do this.");
        return false;
    }

    private static final class Simple extends AbstractPlayerCommand {
        private final boolean admins;
        private final Job job;

        Simple(String name, String about, boolean admins, Job job) {
            super(name, about);
            if (!admins) setPermissionGroup(GameMode.Adventure);
            this.admins = admins;
            this.job = job;
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef me, @Nonnull World world) {
            if (!admins || admin(me)) job.run(ctx, store, ref, me);
        }
    }

    /** /mount summon: the favorite, else the only one, else the menu. /mount summon <mount>: that one. */
    private static final class Summon extends AbstractPlayerCommand {
        Summon() {
            super("summon", "Call your mount");
            setPermissionGroup(GameMode.Adventure);
            addUsageVariant(new Named());
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef me, @Nonnull World world) {
            Set<MountKind> mine = Mounts.mountsOf(me.getUuid());
            MountKind k = Mounts.favorite(me.getUuid());
            if (k == null && mine.size() == 1) k = mine.iterator().next();
            if (k == null) MountsPage.open(me, ref, store);
            else say(me, Mounts.summon(me, k, ref, store));
        }

        private static final class Named extends AbstractPlayerCommand {
            private final RequiredArg<String> mount = withRequiredArg("mount", "The mount", ArgTypes.STRING);

            Named() {
                super("Call one of your mounts");
                setPermissionGroup(GameMode.Adventure);
            }

            @Override
            protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef me, @Nonnull World world) {
                MountKind k = kind(me, ctx.get(mount));
                if (k != null) say(me, Mounts.summon(me, k, ref, store));
            }
        }
    }

    private static final class Join extends AbstractPlayerCommand {
        private final RequiredArg<PlayerRef> owner = withRequiredArg("player", "Whose mount", ArgTypes.PLAYER_REF);

        Join() {
            super("join", "Ride along on a friend's mount");
            setPermissionGroup(GameMode.Adventure);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef me, @Nonnull World world) {
            say(me, Mounts.join(me, ctx.get(owner), ref, store));
        }
    }

    private static final class Give extends AbstractPlayerCommand {
        private final boolean give;
        private final RequiredArg<PlayerRef> player = withRequiredArg("player", "An online player", ArgTypes.PLAYER_REF);
        private final RequiredArg<String> mount = withRequiredArg("mount", "The mount", ArgTypes.STRING);

        Give(boolean give) {
            super(give ? "give" : "take", give ? "Give a player a mount" : "Take a mount away from a player");
            this.give = give;
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef me, @Nonnull World world) {
            if (!admin(me)) return;
            PlayerRef to = ctx.get(player);
            MountKind k = kind(me, ctx.get(mount));
            if (k == null) return;
            if (give) {
                boolean done = Mounts.give(me.getUsername(), to, k);
                say(me, done ? "Done. They can call it now." : "They already have this mount.");
                if (done) to.sendMessage(Fr.raw(to, Fr.PREFIX + "You have a new mount! Open it with /mount."));
            } else say(me, Mounts.take(me.getUsername(), to, k) ? "Done. The mount is gone from their list." : "They don't have this mount.");
        }
    }

    private static final class ListOf extends AbstractPlayerCommand {
        private final RequiredArg<PlayerRef> player = withRequiredArg("player", "An online player", ArgTypes.PLAYER_REF);

        ListOf() {
            super("list", "Which mounts a player has");
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef me, @Nonnull World world) {
            if (!admin(me)) return;
            PlayerRef who = ctx.get(player);
            Set<MountKind> has = Mounts.mountsOf(who.getUuid());
            say(me, has.isEmpty() ? "This player has no mounts." : "This player's mounts:");
            if (!has.isEmpty()) me.sendMessage(com.hypixel.hytale.server.core.Message.raw("  " + who.getUsername() + ": " + has.stream().map(k -> name(me, k)).collect(Collectors.joining(", "))));
        }
    }

    /** /mount set pendulum_bat cruise 15 */
    private static final class SetOne extends AbstractPlayerCommand {
        private final RequiredArg<String> what = withRequiredArg("mount", "The mount or mob", ArgTypes.STRING);
        private final RequiredArg<String> key = withRequiredArg("setting", "The setting", ArgTypes.STRING);
        private final RequiredArg<String> value = withRequiredArg("value", "The number", ArgTypes.STRING);

        SetOne() {
            super("set", "Change one number of a mount or a mob");
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef me, @Nonnull World world) {
            if (!admin(me)) return;
            double v;
            try {
                v = Double.parseDouble(ctx.get(value).trim().replace(',', '.'));   // 1,5 in French
            } catch (NumberFormatException e) {
                say(me, "That is not a number.");
                return;
            }
            MobSettings.Mob mob = MobSettings.Mob.of(ctx.get(what));
            String no;
            if (mob != null) {
                MobSettings.Key k = MobSettings.Key.of(ctx.get(key));
                no = k == null ? "There is no setting with that name." : Mounts.set(me, mob, k, v);
            } else {
                MountKind m = kind(me, ctx.get(what));
                if (m == null) return;
                MountSettings.Key k = MountSettings.Key.of(ctx.get(key));
                no = k == null ? "There is no setting with that name." : Mounts.set(me, m, k, v);
            }
            say(me, no != null ? no : "Changed. It works right away, also for mounts in the air.");
        }
    }

    private static final class Reset extends AbstractPlayerCommand {
        private final RequiredArg<String> what = withRequiredArg("mount", "The mount or mob", ArgTypes.STRING);

        Reset() {
            super("reset", "Put a mount's or a mob's numbers back");
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef me, @Nonnull World world) {
            if (!admin(me)) return;
            MobSettings.Mob mob = MobSettings.Mob.of(ctx.get(what));
            MountKind m = mob == null ? kind(me, ctx.get(what)) : null;
            if (mob == null && m == null) return;
            if (mob != null) Mounts.reset(me, mob);
            else Mounts.reset(me, m);
            say(me, "All its numbers are back to the start values.");
        }
    }
}
