package com.skyislands.command;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;

import javax.annotation.Nonnull;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;
import java.util.logging.Level;

/**
 * Pull #22 (test server, Dec 25): the commands of this mod, and who really answers to their names. On this server the last
 * one to register a name gets it, without a word in the log. Hytale has a /lang and an /unstuck of its own (both for
 * builders) that come after ours, so players' "/lang fr" and "/unstuck" did nothing. {@link #takeBack} runs when every
 * mod and Hytale's own files are loaded, and registers ours again where someone else has the name.
 */
public final class OwnCommands {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final Map<String, Supplier<AbstractCommand>> OURS = new LinkedHashMap<>();

    private OwnCommands() {
    }

    /** Plugin setup. A command that can't be registered is left out; the mod carries on. */
    public static void register(@Nonnull JavaPlugin plugin, @Nonnull Supplier<AbstractCommand> command) {
        String name = "?";
        try {
            AbstractCommand c = command.get();
            FrenchCommands.name(c);   // Pull #31
            openForPlayers(c, false);
            name = c.getName();
            OURS.put(name, command);
            plugin.getCommandRegistry().registerCommand(c);
        } catch (RuntimeException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not register /" + name + " (another mod may have it).");
        }
    }

    /** Plugin start: takes back the names that another command got after ours. */
    public static void takeBack(@Nonnull JavaPlugin plugin) {
        OURS.forEach((name, command) -> {
            try {
                if (ours(CommandManager.get().getCommandRegistration().get(name))) return;
                plugin.getCommandRegistry().registerCommand(french(command.get()));
                LOG.at(Level.INFO).log("[SkyIslands] /" + name + " was taken by another command; it's ours again.");
            } catch (RuntimeException | LinkageError e) {
                LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] /" + name + " belongs to another command.");
            }
        });
    }

    /** Pull #31: plugin setup. Another mod can set up its commands after our start, so this waits until all of them are ready. */
    public static void whenAllReady(@Nonnull JavaPlugin plugin) {
        plugin.getEventRegistry().register(com.hypixel.hytale.server.core.event.events.BootEvent.class, event -> {
            takeBack(plugin);
            FrenchCommands.others(plugin);
        });
    }

    private static AbstractCommand french(AbstractCommand c) {
        FrenchCommands.name(c);
        openForPlayers(c, false);
        return c;
    }

    /**
     * Pull #49: what is for every player asks for no permission at all. Before, each of these commands had a permission that came with the group
     * "Adventurer", and a permission plugin (or becoming an operator) can take that group away: then /i, and the I key with it, said "You do not
     * have permission to use this command". Staff commands (no Adventurer group, theirs or their parent's) keep their permission.
     */
    static void openForPlayers(@Nonnull AbstractCommand c, boolean parentOpen) {
        java.util.List<String> groups = c.getPermissionGroups();
        boolean open = groups == null ? parentOpen : groups.contains(PLAYERS);
        if (open) c.requireNoPermission();
        for (AbstractCommand sub : c.getSubCommands().values()) openForPlayers(sub, open);
        for (AbstractCommand variant : c.getVariantCommands()) openForPlayers(variant, open);
    }

    /** The group setPermissionGroup(GameMode.Adventure) stands for. */
    private static final String PLAYERS = "hytale:Adventurer";

    static boolean ours(Object command) {
        return command != null && command.getClass().getName().startsWith("com.skyislands.");
    }
}
