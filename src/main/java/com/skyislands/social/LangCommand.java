package com.skyislands.social;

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

import javax.annotation.Nonnull;
import java.util.Locale;

/** /lang (opens the picker) and /lang en|fr. */
public final class LangCommand extends AbstractPlayerCommand {

    public LangCommand() {
        super("lang", "Pick English or French / Choisir l'anglais ou le français");
        setPermissionGroup(GameMode.Adventure);
        addUsageVariant(new SetLang());
    }

    @Override
    protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                           @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
        LanguagePage.open(null, player, false);
    }

    static final class SetLang extends AbstractPlayerCommand {
        private final RequiredArg<String> lang;

        SetLang() {
            super("Set the language: en or fr");
            setPermissionGroup(GameMode.Adventure);
            this.lang = withRequiredArg("language", "en or fr", ArgTypes.STRING);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store,
                               @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef player, @Nonnull World world) {
            String v = ctx.get(lang).trim().toLowerCase(Locale.ROOT);
            if (v.startsWith("fr")) {
                Lang.set(player, Lang.FR);
            } else if (v.startsWith("en")) {
                Lang.set(player, Lang.EN);
            } else {
                Lang.say(player, "lang.usage");
                return;
            }
            Lang.say(player, "lang.set");
        }
    }
}
