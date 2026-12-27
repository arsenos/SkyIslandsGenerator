package com.skyislands.social;

import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;

import javax.annotation.Nonnull;
import java.util.Locale;

/** Pull #51: /iadmin chat ours|hytale|normal|status: whose chat box everybody gets ({@link ChatMode}). Kept after a restart, and it counts right away. */
public final class ChatAdminCommand extends CommandBase {

    private final RequiredArg<String> what;

    public ChatAdminCommand() {
        super("chat", "Which chat box everybody gets: ours, hytale (you write in Hytale's), normal (Hytale's own chat) or status");
        this.what = withRequiredArg("action", "ours|hytale|normal|status", ArgTypes.STRING);
    }

    @Override
    protected void executeSync(@Nonnull CommandContext ctx) {
        String a = com.skyislands.command.FrenchCommands.word(ctx.get(what)).toLowerCase(Locale.ROOT);
        ChatMode m = ChatMode.named(a);
        if (m == null && !a.equals("status")) {
            ctx.sendMessage(Fr.raw(ctx, "Use: /iadmin chat ours|hytale|normal|status"));
            return;
        }
        if (m != null) {
            SocialConfig.get().chatMode = m.name().toLowerCase(Locale.ROOT);
            SocialConfig.get().chatLineOnScreen = true;
            SocialConfig.save();
        }
        ctx.sendMessage(Fr.raw(ctx, switch (ChatMode.now()) {
            case OURS -> "Everybody has our chat. Enter opens it, ready to type.";
            case HYTALE -> "Our chat shows the messages, and Enter opens Hytale's box to write. The key left of Enter (\\) frees the mouse for our tabs.";
            case NORMAL -> "Everybody has Hytale's own chat. Ours only opens with /chatbox or the key left of Enter (\\).";
        }));
    }
}
