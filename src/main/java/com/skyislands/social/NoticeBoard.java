package com.skyislands.social;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.CommandBase;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.skyislands.ui.Sheet;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

/** Job 100: the notice board: news, what is broken and known, the next fix, and what comes later. /i news, and the lobby board "news". The lines: notice-board.json. */
public final class NoticeBoard {
    public static final String FILE = "notice-board.json";
    private static final String NOTHING = "Nothing that we know of.";
    /** Key in the file, English, French. */
    private static final String[][] PARTS = {{"news", "News", "Nouvelles"}, {"broken", "Broken, and we know it", "Brisé, on le sait"},
            {"next", "Next fix", "Prochaine réparation"}, {"previews", "Previews", "Aperçus"}};

    /** One part with its lines in one language. */
    public record Part(@Nonnull String title, @Nonnull List<String> lines) {
    }

    private static volatile Path folder;
    private static volatile String warned = "";

    private NoticeBoard() {
    }

    public static void start(@Nonnull Path dataFolder) {
        folder = dataFolder;
    }

    /** The admin's own file, or the one in the mod; a mistake in the admin's file shows the mod's own and says so once in the log. */
    @Nonnull
    public static List<Part> parts(boolean french) {
        Path own = folder == null ? null : folder.resolve(FILE);
        if (own != null && Files.exists(own)) {
            try {
                return read(Files.readString(own, StandardCharsets.UTF_8), french);
            } catch (IOException e) {
                if (!warned.equals(e.getMessage())) SocialStore.LOG.at(Level.WARNING).log("[SkyIslands] " + e.getMessage() + ". The notice board shows the mod's own lines.");
                warned = String.valueOf(e.getMessage());
            }
        }
        try (InputStream in = NoticeBoard.class.getResourceAsStream("/" + FILE)) {
            return in == null ? List.of() : read(new String(in.readAllBytes(), StandardCharsets.UTF_8), french);
        } catch (IOException e) {
            return List.of();
        }
    }

    @Nonnull
    static List<Part> read(@Nonnull String json, boolean french) throws IOException {
        try {
            JsonObject all = JsonParser.parseString(json).getAsJsonObject();
            List<Part> out = new ArrayList<>();
            for (String[] p : PARTS) {
                List<String> lines = new ArrayList<>();
                JsonArray a = all.has(p[0]) ? all.getAsJsonArray(p[0]) : new JsonArray();
                for (JsonElement e : a) {
                    JsonArray two = e.getAsJsonArray();
                    String line = two.get(french && two.size() > 1 ? 1 : 0).getAsString().strip();
                    if (!line.isEmpty()) lines.add(line);
                }
                out.add(new Part(p[french ? 2 : 1], lines));
            }
            return out;
        } catch (RuntimeException e) {
            throw new IOException(FILE + " can't be read: " + e.getMessage(), e);
        }
    }

    /** The lobby board: only the parts that say something. */
    @Nonnull
    public static List<String> boardLines(boolean french) {
        List<String> out = new ArrayList<>();
        for (Part p : parts(french)) {
            if (p.lines.isEmpty()) continue;
            if (!out.isEmpty()) out.add("");
            out.add("- " + p.title + " -");
            out.addAll(p.lines);
        }
        return out;
    }

    @Nonnull
    static Sheet sheet(@Nullable PlayerRef reader) {
        boolean french = reader != null && Lang.FR.equals(Lang.of(reader));
        Sheet s = new Sheet("Notice board").sign(Sheet.Sign.LOG).hint("What is new, what we are repairing, and what comes next.");
        for (Part p : parts(french)) {
            s.head(p.title);
            if (p.lines.isEmpty()) s.line(Sheet.Gem.OFF, NOTHING, "");
            for (String l : p.lines) s.line(Sheet.Gem.TEAL, french ? com.skyislands.command.FrenchCommands.in(l) : l, "");
        }
        return s;
    }

    /** /i news */
    public static final class Cmd extends CommandBase {
        public Cmd() {
            super("news", "The notice board: what is new, what is broken, what comes next");
            setPermissionGroup(GameMode.Adventure);
        }

        @Override
        protected void executeSync(@Nonnull CommandContext ctx) {
            PlayerRef player = ctx.isPlayer() ? Universe.get().getPlayer(ctx.sender().getUuid()) : null;
            if (player == null) sheet(null).open(ctx);
            else sheet(player).open(player);
        }
    }
}
