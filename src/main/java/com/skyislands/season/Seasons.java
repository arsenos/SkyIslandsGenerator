package com.skyislands.season;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.asset.type.particle.config.ParticleSystem;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractPlayerCommand;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.skyislands.command.FrenchCommands;
import com.skyislands.moderation.CommandText;
import com.skyislands.protect.IslandProtection;
import com.skyislands.social.Fr;
import com.skyislands.social.Tone;
import com.skyislands.ui.Sheet;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;

/** The seasons (Pull #62): seasons.json in the mod's data folder. Off until an admin types /iadmin season on. */
public final class Seasons {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /** seasons.json */
    static final class File {
        String about = "The seasons. from and to are month-day. on: false = no season at all. test: the id of a season to show it now, whatever the day is.";
        boolean on;
        String test = "";
        List<Season> seasons = Season.DEFAULTS;
    }

    private static volatile File now = new File();
    private static Path file;
    private static boolean broken;

    private Seasons() {
    }

    public static synchronized void load(@Nonnull Path folder) {
        file = folder.resolve("seasons.json");
        now = new File();
        broken = false;
        if (!Files.exists(file)) {
            save();
            return;
        }
        try {
            File f = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), File.class);
            if (f == null || f.seasons == null) throw new IOException("it is empty");
            f.seasons = f.seasons.stream().filter(s -> s != null && s.whole()).toList();
            if (f.test == null) f.test = "";
            now = f;
        } catch (IOException | RuntimeException e) {
            broken = true;   // never written over
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] seasons.json can't be read: no season until it is repaired");
        }
    }

    private static boolean save() {
        if (file == null || broken) return false;
        try {
            Files.createDirectories(file.getParent());
            Path part = file.resolveSibling(file.getFileName() + ".part");
            Files.writeString(part, GSON.toJson(now), StandardCharsets.UTF_8);
            Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not save seasons.json");
            return false;
        }
    }

    /** The season of today, or null. */
    @Nullable
    public static Season today() {
        return on(now, LocalDate.now());
    }

    @Nullable
    static Season on(File f, LocalDate day) {
        if (!f.on) return null;
        for (Season s : f.seasons) if (f.test.isEmpty() ? s.on(day) : s.id().equals(f.test)) return s;
        return null;
    }

    /** What falls on the lobby now, or null: no season, or the game doesn't know it. */
    @Nullable
    public static String particle() {
        Season s = today();
        if (s == null || s.particles() == null) return null;
        for (String p : s.particles()) if (p != null && ParticleSystem.getAssetMap().getAsset(p) != null) return p;
        return null;
    }

    /** One line for who joins. */
    public static void greet(@Nonnull PlayerRef player) {
        Season s = today();
        String line = s == null ? "" : s.welcome(Fr.isFrench(player));
        if (!line.isEmpty()) player.sendMessage(Fr.raw(player, Fr.PREFIX + line).color(Tone.NEWS.hex));
    }

    /** The song that comes first on the lobby, or "". */
    @Nonnull
    public static String song() {
        Season s = today();
        return s == null ? "" : s.songId();
    }

    /** /iadmin season: on, off, test (id), test off; alone: how it is. */
    public static final class Admin extends AbstractPlayerCommand {
        public Admin() {
            super("season", "The seasons: on, off, or try one now");
            CommandText.allowExtraWords(this);
        }

        @Override
        protected void execute(@Nonnull CommandContext ctx, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull PlayerRef me, @Nonnull World world) {
            if (!IslandProtection.isAdmin(me)) return;
            String[] typed = CommandText.rest(ctx, getName(), 0, "").strip().split("\\s+");
            String what = FrenchCommands.word(typed[0]).toLowerCase(Locale.ROOT), more = typed.length < 2 ? "" : FrenchCommands.word(typed[1]).toLowerCase(Locale.ROOT);
            Sheet s = new Sheet("Seasons").sign(Sheet.Sign.STAR);
            synchronized (Seasons.class) {
                File f = now;
                if (!what.isEmpty()) {
                    boolean known = f.seasons.stream().anyMatch(x -> x.id().equals(more));
                    if (what.equals("on")) f.on = true;
                    else if (what.equals("off")) f.on = false;
                    else if (what.equals("test") && more.equals("off")) f.test = "";
                    else if (what.equals("test") && known) {
                        f.on = true;
                        f.test = more;
                    } else {
                        s.hint("Type on, off, test with a season's name, or test off.");
                        what = "";
                    }
                    if (!what.isEmpty()) s.hint(save() ? "Saved." : "It could not be saved. Try again.");
                }
                boolean fr = Fr.isFrench(me);
                Season t = today();
                s.fact(Sheet.Sign.CHECK, "Seasons", f.on ? "On" : "Off");
                s.fact(Sheet.Sign.STAR, "Season now", t == null ? "None" : t.name(fr));
                if (!f.test.isEmpty()) s.line("This one is only a test. Type /iadmin season test off to stop it.");
                s.head("The year");
                for (Season x : new ArrayList<>(f.seasons)) s.line(x == t ? Sheet.Gem.GOLD : Sheet.Gem.OFF, x.name(fr) + " (" + x.id() + ")", x.from() + " / " + x.to());
            }
            s.open(me);
        }
    }
}
