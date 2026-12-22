package com.skyislands.welcome;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.skyislands.social.Lang;

import javax.annotation.Nonnull;

/**
 * /rules: the full server rules from rules.txt (rules-fr.txt for players who picked French). Batch 12: the
 * whole list from the rules doc, with headings; there is nothing to accept.
 */
public final class RulesCommand extends CommandBase {

    public RulesCommand() {
        super("rules", "Show the server rules");
        setPermissionGroup(GameMode.Adventure);
    }

    @Override
    protected void executeSync(@Nonnull CommandContext ctx) {
        String lang = Lang.EN;
        try {
            if (ctx.isPlayer()) {
                PlayerRef p = Universe.get().getPlayer(ctx.sender().getUuid());
                if (p != null) lang = Lang.of(p);
            }
        } catch (RuntimeException | LinkageError ignored) {
            // console or language store not ready: English
        }
        boolean fr = Lang.FR.equals(lang);
        ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, fr ? "=== Règles de The Floating Isles ===" : "=== The Floating Isles rules ===")
                .color("#ffd84a").bold(true));
        for (String line : WelcomeService.rules(lang)) {
            if (WelcomeService.isHeading(line)) {
                ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, WelcomeService.headingText(line)).color("#7fd4ff").bold(true));
            } else {
                ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, line));
            }
        }
        ctx.sendMessage(com.skyislands.social.Fr.raw(ctx, fr ? "Tu vois un problème? Utilise /report." : "See something wrong? Use /report.")
                .color("#9cff9c"));
    }
}
