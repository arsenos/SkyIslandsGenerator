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

    private static final java.util.Set<String> TITLES = java.util.Set.of("Server rules", "Règles du serveur");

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
        // Pull #25: a page; the texts come from rules.txt or rules-fr.txt, so they are in the reader's language already
        com.skyislands.ui.Sheet sheet = new com.skyislands.ui.Sheet("Server rules").sign(com.skyislands.ui.Sheet.Sign.RULES)
                .hint(fr ? "Tu vois un problème? Utilise /report." : "See something wrong? Use /report.");
        for (String line : WelcomeService.rules(lang)) {
            // Pull #35: the first heading of the file is the title of the page already
            if (WelcomeService.isHeading(line) && TITLES.contains(WelcomeService.headingText(line).strip())) continue;
            if (WelcomeService.isHeading(line)) sheet.head(WelcomeService.headingText(line));
            else if (!line.isBlank()) sheet.line(line);
        }
        sheet.open(ctx);
    }
}
