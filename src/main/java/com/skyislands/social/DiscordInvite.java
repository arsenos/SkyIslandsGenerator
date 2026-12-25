package com.skyislands.social;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.lang.reflect.Method;

/**
 * Pull #22, item 9: /i discord, the Discord invite. The address is EssentialsPlus's own (its /discord reads
 * ConfigManager.getDiscord().getLink(), set in EssentialsPlus's config), so there is one place for it. Read by
 * reflection: without EssentialsPlus, or with no link set, the command says Discord isn't open yet and the menu
 * hides its button. Only https links are used.
 *
 * <p>Our mod never registers its own /discord: EssentialsPlus owns that command, and we run it as the player.
 */
public final class DiscordInvite {

    static final String ESSENTIALS_CLASS = "de.fof1092.essentialsplus.EssentialsPlus";

    private DiscordInvite() {
    }

    /** EssentialsPlus's invite link, or null when there's none (or no EssentialsPlus). Never throws. */
    @Nullable
    public static String link() {
        try {
            Class<?> ep = Class.forName(ESSENTIALS_CLASS);
            Method getConfig = ep.getMethod("getConfigManager");
            Object config = getConfig.invoke(null);
            if (config == null) return null;
            Object discord = invoke(config, "getDiscord");
            if (discord == null) return null;
            Object link = invoke(discord, "getLink");
            if (!(link instanceof String s)) return null;
            String t = s.strip();
            return t.startsWith("https://") && t.length() > "https://".length() ? t : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static Object invoke(Object target, String name) throws ReflectiveOperationException {
        Method m = target.getClass().getMethod(name);
        m.setAccessible(true);
        return m.invoke(target);
    }

    /** /i discord */
    public static final class Cmd extends CommandBase {
        public Cmd() {
            super("discord", "Our Discord server");
            setPermissionGroup(GameMode.Adventure);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            if (link() == null) {
                ctx.sendMessage(Fr.raw(ctx, "[Sky Islands] Our Discord isn't open yet. Come back soon!"));
                return;
            }
            // EssentialsPlus's own /discord, as the player who typed it, so its message and link are the ones it shows
            CommandManager.get().handleCommand(ctx.sender(), "discord");
        }
    }
}
