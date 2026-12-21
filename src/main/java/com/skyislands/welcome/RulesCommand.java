package com.skyislands.welcome;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;

import javax.annotation.Nonnull;

/** /rules: shows the server rules from rules.txt in the plugin data folder. */
public final class RulesCommand extends CommandBase {

    public RulesCommand() {
        super("rules", "Show the server rules");
        setPermissionGroup(GameMode.Adventure);
    }

    @Override
    protected void executeSync(@Nonnull CommandContext ctx) {
        ctx.sendMessage(Message.raw("=== Sky Islands Rules ===").color("#ffd84a").bold(true));
        for (String line : WelcomeService.rules()) {
            ctx.sendMessage(Message.raw(line));
        }
        ctx.sendMessage(Message.raw("Breaking the rules can get you kicked or banned.").color("#ff9c9c"));
    }
}
