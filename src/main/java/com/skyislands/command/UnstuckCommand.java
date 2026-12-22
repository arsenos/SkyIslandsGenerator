package com.skyislands.command;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.moderation.VisitGuard;
import com.skyislands.protect.IslandProtection;

import javax.annotation.Nonnull;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Batch 10, item 12. Flying machines and mounts may fly over other islands (protection only stops
 * block changes), so a player can end up wedged somewhere awkward. The way out:
 *
 * /unstuck                       - takes you off a server ride (balloon, whale) and sends you to the
 *                                  spawn point of your own island, or the Starter Lobby if you have
 *                                  none. 60 s cooldown, not during a fight (same 10 s rule as visits).
 * /islandadmin unstuck &lt;player&gt; - staff do the same for someone else (no cooldown).
 *
 * Why this and not "nearest open spot": an island's spawn point is already known to be safe (the
 * shaper picks it on solid ground with headroom), whereas searching for open space around the player
 * means scanning blocks and could drop them over the void. The player's own vehicle (a flying boat,
 * an airship, their own mount) is left where it was; they can fly back to it or summon a new one.
 */
public final class UnstuckCommand extends AbstractPlayerCommand {

    static final long COOLDOWN_MS = 60_000;
    private static final Map<UUID, Long> LAST = new ConcurrentHashMap<>();

    private final IslandService service;

    public UnstuckCommand(@Nonnull IslandService service) {
        super("unstuck", "Stuck? Go back to your island (or the Starter Lobby)");
        setPermissionGroup(GameMode.Adventure);
        this.service = service;
    }

    @Override
    protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                           @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
        UUID id = player.getUuid();
        boolean staff = IslandProtection.isAdmin(player);
        if (!staff) {
            long fight = VisitGuard.combatLeftMs(id);
            if (fight > 0) {
                IslandCommand.say(ctx, "You can't use /unstuck during a fight. Try again in " + secs(fight) + ".");
                return;
            }
            Long last = LAST.get(id);
            long now = System.currentTimeMillis();
            if (last != null && now - last < COOLDOWN_MS) {
                IslandCommand.say(ctx, "You used /unstuck a moment ago. Try again in " + secs(COOLDOWN_MS - (now - last)) + ".");
                return;
            }
            LAST.put(id, now);
        }
        String where = sendHome(service, player);
        IslandCommand.say(ctx, "Unstuck! Sent you to " + where + ".");
    }

    /** Takes the player off any server ride and sends them to their island or the lobby. Returns where. */
    static String sendHome(@Nonnull IslandService service, @Nonnull PlayerRef player) {
        try {
            com.skyislands.ride.RideService.dismount(player);
        } catch (Throwable ignored) {
            // no ride, or rides not loaded
        }
        IslandPlot home = service.registry().findByOwner(player.getUuid().toString()).orElse(null);
        String where = "your island";
        if (home == null) {
            home = service.registry().starter();
            where = "the Starter Lobby";
        }
        service.teleportToIsland(player, home);
        return where;
    }

    private static String secs(long ms) {
        long s = Math.max(1, (ms + 999) / 1000);
        return s + (s == 1 ? " second" : " seconds");
    }

    /** /islandadmin unstuck <player> (staff; operators or this command's permission). */
    public static final class Admin extends CommandBase {
        private final IslandService service;
        private final RequiredArg<String> name;

        public Admin(@Nonnull IslandService service) {
            super("unstuck", "Send a stuck player to their island (or the Starter Lobby)");
            this.service = service;
            this.name = withRequiredArg("player", "Online player name", ArgTypes.STRING);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            PlayerRef target = IslandProtectCommands.onlineByName(ctx.get(name));
            if (target == null) {
                ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, "[Sky Islands] No online player called " + ctx.get(name) + "."));
                return;
            }
            String where = sendHome(service, target);
            target.sendMessage(com.skyislands.social.Fr.raw(target, "[Sky Islands] A staff member got you unstuck."));
            ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, "[Sky Islands] Sent " + target.getUsername() + " to "
                    + (where.equals("your island") ? "their island" : where) + "."));
        }
    }
}
