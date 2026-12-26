package com.skyislands.moderation;

import com.hypixel.hytale.server.core.command.system.AbstractCommand;
import com.hypixel.hytale.server.core.command.system.CommandContext;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.util.logging.Level;

/**
 * Free-text arguments (a report reason, a mute reason, a close note) that may contain spaces.
 *
 * <p>Nothing in this repo reads a multi-word argument yet, so this is done by reflection and falls
 * back safely: if the server lets a command take extra words ({@code setAllowsExtraArguments}) and
 * exposes the typed line ({@code getInputString}), the whole rest of the line is used; otherwise just
 * the one-word argument (players can still put several words in "quotes" if the server supports
 * quoted arguments).
 */
public final class CommandText {

    private static volatile boolean warned;

    private CommandText() {
    }

    /** Call in a command's constructor: lets the last argument run on to the end of the line, if supported. */
    public static void allowExtraWords(@Nonnull AbstractCommand cmd) {
        try {
            for (Method m : cmd.getClass().getMethods()) {
                if (m.getName().equals("setAllowsExtraArguments") && m.getParameterCount() == 1
                        && m.getParameterTypes()[0] == boolean.class) {
                    m.trySetAccessible();
                    m.invoke(cmd, true);
                    return;
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            // not supported: one-word reasons
        }
        if (!warned) {
            warned = true;
            ModIO.LOG.at(Level.INFO).log("[SkyIslands] This server version has no extra-words option for commands; "
                    + "report/mute reasons take one word (or \"quoted words\").");
        }
    }

    /** The line the player typed, if the server exposes it; else null. */
    @Nullable
    private static String input(@Nonnull CommandContext ctx) {
        for (String name : new String[]{"getInputString", "getInput", "getRawInput"}) {
            try {
                Method m = ctx.getClass().getMethod(name);
                if (m.getParameterCount() != 0) continue;
                Object v = m.invoke(ctx);
                if (v instanceof String s && !s.isBlank()) return s;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // try the next name
            }
        }
        return null;
    }

    /**
     * Everything the player typed after the first {@code skipWords} words that come after the
     * command's own name {@code commandWord}. Example: "/report Bob broke my house", commandWord
     * "report", skipWords 1 gives "broke my house". Falls back to {@code fallback} (the parsed
     * one-word argument) when the typed line can't be read or doesn't look as expected.
     */
    @Nonnull
    public static String rest(@Nonnull CommandContext ctx, @Nonnull String commandWord, int skipWords, @Nonnull String fallback) {
        String line = input(ctx);
        if (line == null) return fallback;
        String[] words = line.trim().replaceFirst("^/", "").split("\\s+");
        for (int i = 0; i < words.length; i++) {
            if (!com.skyislands.command.FrenchCommands.named(words[i], commandWord)) continue;
            int start = i + 1 + skipWords;
            if (start >= words.length) return fallback;
            String joined = String.join(" ", java.util.Arrays.copyOfRange(words, start, words.length));
            // sanity check: the parsed argument should be where we think the free text starts
            String first = words[start].replace("\"", "");
            String fb = fallback.replace("\"", "");
            if (!fb.isEmpty() && !fb.startsWith(first) && !first.startsWith(fb.split("\\s+")[0])) return fallback;
            return joined;
        }
        return fallback;
    }
}
