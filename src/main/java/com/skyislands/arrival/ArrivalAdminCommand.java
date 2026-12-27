package com.skyislands.arrival;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.skyislands.IslandService;

import javax.annotation.Nonnull;
import java.util.Locale;

/**
 * /iadmin arrival &lt;test|page|newboat|oldboat|status|reload&gt;: test = ride the arrival boat yourself now (works
 * even if you have an island), page = just the Welcome page, status = who's riding, reload = re-read
 * arrival.json. Added to /iadmin with {@code addSubCommand(new ArrivalAdminCommand())}.
 */
public final class ArrivalAdminCommand extends CommandBase {

    private final RequiredArg<String> what;

    public ArrivalAdminCommand() {
        super("arrival", "First-join arrival: test (ride it now), page (Welcome page), newboat, oldboat, status or reload");
        this.what = withRequiredArg("action", "test|page|newboat|oldboat|status|reload", ArgTypes.STRING);
    }

    @Override
    protected void executeSync(@Nonnull CommandContext ctx) {
        String a = com.skyislands.command.FrenchCommands.word(ctx.get(what)).toLowerCase(Locale.ROOT);
        switch (a) {
            case "status" -> say(ctx, ArrivalService.status());
            case "reload" -> say(ctx, ArrivalService.reload());
            case "newboat", "oldboat" -> say(ctx, ArrivalService.boat(a.equals("oldboat")));
            case "test", "page" -> {
                if (!ctx.isPlayer()) {
                    say(ctx, "Run this in game, as a player.");
                    return;
                }
                PlayerRef player = Universe.get().getPlayer(ctx.sender().getUuid());
                if (player == null) {
                    say(ctx, "Couldn't find you on the server.");
                    return;
                }
                World world = Universe.get().getWorld(player.getWorldUuid());
                if (world == null || !IslandService.isSkyWorld(world)) {
                    say(ctx, "Go to the sky world first.");
                    return;
                }
                if (a.equals("page")) {
                    world.execute(() -> WelcomePage.open(ArrivalService.service(), player));
                    say(ctx, "Opening the Welcome page.");
                } else {
                    say(ctx, ArrivalService.start(player, world, true));
                }
            }
            default -> say(ctx, "Use: /iadmin arrival test|page|newboat|oldboat|status|reload");
        }
    }

    private static void say(CommandContext ctx, String text) {
        ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, ArrivalService.PREFIX + text));
    }
}
