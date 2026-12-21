package com.skyislands.command;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractCommandCollection;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.IslandService;
import com.skyislands.ride.RideService;
import org.joml.Vector3d;

import javax.annotation.Nonnull;

/** /island board | leave : ride a sky whale's gondola or a balloon basket. */
public final class RideCommands {

    private RideCommands() {
    }

    /** Adds /island board and /island leave. Call from IslandCommand's constructor: addTo(this, service). */
    public static void addTo(@Nonnull AbstractCommandCollection island, @Nonnull IslandService service) {
        island.addSubCommand(new Board());
        island.addSubCommand(new Leave());
    }

    /** /island board */
    static final class Board extends AbstractPlayerCommand {
        Board() {
            super("board", "Step aboard a nearby sky whale's gondola or balloon basket");
            setPermissionGroup(GameMode.Adventure);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            TransformComponent t = store.getComponent(ref, TransformComponent.getComponentType());
            Vector3d pos = t != null ? t.getPosition() : player.getTransform().getPosition();
            RideService.Vehicle v = RideService.nearestBoardable(store, pos);
            if (v == null) {
                double d = RideService.nearestVehicleDistance(store, pos);
                if (d < 0) {
                    IslandCommand.say(ctx, "There is nothing to board nearby. Watch the sky for a passing whale.");
                } else {
                    IslandCommand.say(ctx, "The nearest ride is " + (int) Math.round(d)
                            + " blocks away. Come closer to its gondola and try again.");
                }
                return;
            }
            if (RideService.board(player, v.ref(), store, v.seatOffset(), v.anchorNode())) {
                String what = "whale".equalsIgnoreCase(v.kind()) ? "the sky whale's gondola"
                        : "balloon".equalsIgnoreCase(v.kind()) ? "the balloon basket" : "the " + v.kind();
                IslandCommand.say(ctx, "You climb into " + what + ". Use /island leave or your dismount key to step off.");
            } else {
                IslandCommand.say(ctx, "You could not board right now. Try again in a moment.");
            }
        }
    }

    /** /island leave */
    static final class Leave extends AbstractPlayerCommand {
        Leave() {
            super("leave", "Step off the ride you are on");
            setPermissionGroup(GameMode.Adventure);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            if (!RideService.isRiding(player)) {
                IslandCommand.say(ctx, "You are not riding anything.");
                return;
            }
            RideService.dismount(player);
            IslandCommand.say(ctx, "You step off. Open your glider to descend gently.");
        }
    }
}
