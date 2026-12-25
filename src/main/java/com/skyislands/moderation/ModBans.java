package com.skyislands.moderation;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Pull #22, item 7: the temporary bans that a Moderator gave with /mod tempban, saved in mod-tempbans.json. A Moderator
 * may end only these (/mod untempban). A permanent ban, or a ban an operator gave, is not in this list, so it stays with
 * operators. Survives a restart. Also reads EssentialsPlus's own tempban list (by reflection) to check a result.
 */
public final class ModBans {

    /** A temporary ban a Moderator gave: the player's exact name, when it ends (epoch millis), who gave it. */
    record Ban(String name, long until, String by) {
    }

    private static Path file;
    private static final Map<String, Ban> BANS = new LinkedHashMap<>();   // lower-case name -> ban

    private ModBans() {
    }

    /** Plugin setup: reads the saved list. Never throws. */
    public static synchronized void install(@Nonnull Path dataDir) {
        file = dataDir.resolve("mod-tempbans.json");
        BANS.clear();
        try {
            JsonObject root = ModIO.readObject(file);
            if (root == null) return;
            long now = System.currentTimeMillis();
            for (var e : root.entrySet()) {
                JsonObject b = e.getValue().getAsJsonObject();
                long until = b.get("until").getAsLong();
                if (until <= now) continue;
                String name = b.get("name").getAsString();
                BANS.put(key(name), new Ban(name, until, b.has("by") ? b.get("by").getAsString() : "?"));
            }
        } catch (RuntimeException e) {
            ModIO.LOG.at(java.util.logging.Level.WARNING).withCause(e).log("[SkyIslands] Could not read mod-tempbans.json; no Moderator bans are known.");
        }
    }

    static synchronized void put(@Nonnull Ban ban) {
        BANS.put(key(ban.name()), ban);
        save();
    }

    static synchronized void remove(@Nonnull String name) {
        if (BANS.remove(key(name)) != null) save();
    }

    /** The Moderator's ban of this name that hasn't ended yet, or null (an expired one is dropped). */
    @Nullable
    static synchronized Ban get(@Nonnull String name) {
        Ban b = BANS.get(key(name));
        if (b == null) return null;
        if (b.until() <= System.currentTimeMillis()) {
            BANS.remove(key(name));
            save();
            return null;
        }
        return b;
    }

    private static void save() {
        if (file == null) return;
        JsonObject root = new JsonObject();
        for (Ban b : BANS.values()) {
            JsonObject o = new JsonObject();
            o.addProperty("name", b.name());
            o.addProperty("until", b.until());
            o.addProperty("by", b.by());
            root.add(b.name(), o);
        }
        ModIO.saveJsonAsync(file, () -> (JsonElement) root);
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    /**
     * EssentialsPlus's own tempban list for this name: TRUE or FALSE, or null when it can't be read (then the caller
     * decides from the command's own result). Read-only: nothing is changed.
     */
    @Nullable
    static Boolean tempBanned(@Nonnull String name) {
        try {
            Class<?> plugin = Class.forName("de.fof1092.essentialsplus.EssentialsPlus");
            Class<?> users = Class.forName("de.fof1092.essentialsplus.common.user.UserManager");
            Object manager = plugin.getMethod("getUserManager").invoke(null);
            Method m = users.getMethod("isTempBanned", String.class);
            Object r = m.invoke(manager, name);
            return r instanceof Boolean b ? b : null;
        } catch (Throwable t) {
            return null;
        }
    }
}
