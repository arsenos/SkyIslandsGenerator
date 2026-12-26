package com.skyislands.protect;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.logger.HytaleLogger;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Per-island settings that islands.json doesn't hold: owner-controlled flags, whether the starter
 * chest was already given, and the last known names of trusted players (for /island trusted and
 * for untrusting someone who is offline). Stored in island-flags.json in the plugin data folder.
 *
 * <p>One shared instance: call {@link #load(Path)} once in setup, then use {@link #get()}.
 */
public final class IslandFlags {

    private static final HytaleLogger LOG = HytaleLogger.getLogger();
    private static final int FORMAT_VERSION = 1;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** The flags an owner can switch, with their defaults. */
    public enum Flag {
        // Pull #29 (Sam, Dec 25): only doors and visits are on by default. A switch the owner has touched is saved and stays.
        VISITORS_CAN_OPEN_DOORS("visitorsCanOpenDoors", true, "Visitors can open doors"),
        VISITORS_CAN_USE_CONTAINERS("visitorsCanUseContainers", false, "Visitors can open chests and other containers"),
        PVP("pvp", false, "Players can hurt each other on this island"),
        VISITORS_CAN_USE_FURNITURE("visitorsCanUseFurniture", false, "Visitors can use lamps, switches and other furniture (seats always work)"),
        VISITORS_CAN_PICK_UP("visitorsCanPickUp", false, "Visitors can pick up items dropped on this island"),
        VISITS_OPEN("visitsOpen", true, "Anyone can /island visit (off: only players you trusted, at any level)");

        public final String key;
        public final boolean defaultValue;
        public final String description;

        Flag(String key, boolean defaultValue, String description) {
            this.key = key;
            this.defaultValue = defaultValue;
            this.description = description;
        }

        /** Accepts the JSON key (visitorsCanOpenDoors) or a loose spelling (doors, visitors_can_open_doors). */
        @Nullable
        public static Flag parse(@Nonnull String text) {
            String t = com.skyislands.command.FrenchCommands.word(text).trim().toLowerCase(Locale.ROOT).replace("_", "").replace("-", "");
            for (Flag f : values()) {
                if (f.key.toLowerCase(Locale.ROOT).equals(t)) return f;
            }
            return switch (t) {
                case "doors", "door" -> VISITORS_CAN_OPEN_DOORS;
                case "containers", "container", "chests", "chest" -> VISITORS_CAN_USE_CONTAINERS;
                case "furniture", "decor", "decorations" -> VISITORS_CAN_USE_FURNITURE;
                case "pickup", "pickups", "items", "drops" -> VISITORS_CAN_PICK_UP;
                case "visits", "visit", "visitors", "open" -> VISITS_OPEN;
                default -> null;
            };
        }
    }

    /** Mutable per-island entry; only touched while holding the IslandFlags lock. */
    private static final class Entry {
        final Map<String, Boolean> flags = new LinkedHashMap<>();
        boolean starterChestGiven;
        final Map<String, String> trustedNames = new LinkedHashMap<>();
    }

    private static volatile IslandFlags instance;

    private final Path file;
    private final Map<String, Entry> islands = new ConcurrentHashMap<>();

    private IslandFlags(@Nonnull Path file) {
        this.file = file;
    }

    /** Reads island-flags.json (a missing file is fine) and makes this the shared instance. */
    @Nonnull
    public static IslandFlags load(@Nonnull Path file) throws IOException {
        IslandFlags f = new IslandFlags(file);
        f.read();
        instance = f;
        return f;
    }

    /** The shared instance. If load() was never called, an in-memory one is used (nothing saved). */
    @Nonnull
    public static IslandFlags get() {
        IslandFlags f = instance;
        if (f == null) {
            synchronized (IslandFlags.class) {
                if (instance == null) {
                    instance = new IslandFlags(null);
                    LOG.at(Level.WARNING).log("IslandFlags.load() was not called; island flags will not be saved.");
                }
                f = instance;
            }
        }
        return f;
    }

    // ---------------------------------------------------------------- flags

    public synchronized boolean get(@Nonnull String islandId, @Nonnull Flag flag) {
        Entry e = islands.get(islandId);
        Boolean v = e == null ? null : e.flags.get(flag.key);
        return v != null ? v : flag.defaultValue;
    }

    public void set(@Nonnull String islandId, @Nonnull Flag flag, boolean value) {
        synchronized (this) {
            entry(islandId).flags.put(flag.key, value);
        }
        save();
    }

    /** Pull #29: true once the islands from before the new defaults have the old ones written down. */
    private boolean oldKept;

    /**
     * Pull #29: doors and furniture changed their default. An island that was there before keeps what it had: a switch its owner
     * never touched is written down with the old default, once. New islands get the new defaults.
     */
    public void keepOldDefaults(@Nonnull java.util.Collection<String> islandIds) {
        synchronized (this) {
            if (oldKept) return;
            for (String id : islandIds) {
                Map<String, Boolean> f = entry(id).flags;
                f.putIfAbsent(Flag.VISITORS_CAN_OPEN_DOORS.key, false);
                f.putIfAbsent(Flag.VISITORS_CAN_USE_FURNITURE.key, true);
            }
            oldKept = true;
        }
        save();
    }

    // ---------------------------------------------------------------- starter chest

    public synchronized boolean starterChestGiven(@Nonnull String islandId) {
        Entry e = islands.get(islandId);
        return e != null && e.starterChestGiven;
    }

    public void markStarterChestGiven(@Nonnull String islandId) {
        synchronized (this) {
            entry(islandId).starterChestGiven = true;
        }
        save();
    }

    // ---------------------------------------------------------------- trusted names

    public void rememberTrustedName(@Nonnull String islandId, @Nonnull String uuid, @Nonnull String name) {
        synchronized (this) {
            entry(islandId).trustedNames.put(uuid, name);
        }
        save();
    }

    public void forgetTrustedName(@Nonnull String islandId, @Nonnull String uuid) {
        synchronized (this) {
            Entry e = islands.get(islandId);
            if (e == null || e.trustedNames.remove(uuid) == null) return;
        }
        save();
    }

    @Nullable
    public synchronized String trustedName(@Nonnull String islandId, @Nonnull String uuid) {
        Entry e = islands.get(islandId);
        return e == null ? null : e.trustedNames.get(uuid);
    }

    /** UUID of a trusted player of this island whose remembered name matches (ignoring case), or null. */
    @Nullable
    public synchronized String findTrustedUuidByName(@Nonnull String islandId, @Nonnull String name) {
        Entry e = islands.get(islandId);
        if (e == null) return null;
        for (Map.Entry<String, String> me : e.trustedNames.entrySet()) {
            if (me.getValue().equalsIgnoreCase(name)) return me.getKey();
        }
        return null;
    }

    // ---------------------------------------------------------------- storage

    private Entry entry(String islandId) {
        return islands.computeIfAbsent(islandId, k -> new Entry());
    }

    private synchronized void read() throws IOException {
        islands.clear();
        if (file == null || !Files.exists(file)) return;
        JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
        oldKept = root.has("oldDefaultsKept") && root.get("oldDefaultsKept").getAsBoolean();
        JsonObject all = root.has("islands") && root.get("islands").isJsonObject()
                ? root.getAsJsonObject("islands") : new JsonObject();
        for (Map.Entry<String, JsonElement> me : all.entrySet()) {
            if (!me.getValue().isJsonObject()) continue;
            JsonObject o = me.getValue().getAsJsonObject();
            Entry e = new Entry();
            for (Flag f : Flag.values()) {
                if (o.has(f.key) && o.get(f.key).isJsonPrimitive()) {
                    e.flags.put(f.key, o.get(f.key).getAsBoolean());
                }
            }
            e.starterChestGiven = o.has("starterChestGiven") && o.get("starterChestGiven").getAsBoolean();
            if (o.has("trustedNames") && o.get("trustedNames").isJsonObject()) {
                for (Map.Entry<String, JsonElement> n : o.getAsJsonObject("trustedNames").entrySet()) {
                    e.trustedNames.put(n.getKey(), n.getValue().getAsString());
                }
            }
            islands.put(me.getKey(), e);
        }
    }

    /** Writes the whole file (tmp file + atomic move). Errors are logged, not thrown. */
    public void save() {
        if (file == null) return;
        String json;
        synchronized (this) {
            JsonObject root = new JsonObject();
            root.addProperty("formatVersion", FORMAT_VERSION);
            if (oldKept) root.addProperty("oldDefaultsKept", true);
            JsonObject all = new JsonObject();
            for (String id : List.copyOf(islands.keySet()).stream().sorted().toList()) {
                Entry e = islands.get(id);
                JsonObject o = new JsonObject();
                e.flags.forEach(o::addProperty);
                if (e.starterChestGiven) o.addProperty("starterChestGiven", true);
                if (!e.trustedNames.isEmpty()) {
                    JsonObject names = new JsonObject();
                    e.trustedNames.forEach(names::addProperty);
                    o.add("trustedNames", names);
                }
                all.add(id, o);
            }
            root.add("islands", all);
            json = GSON.toJson(root);
        }
        synchronized (file) {
            try {
                Files.createDirectories(file.getParent());
                Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
                Files.writeString(tmp, json, StandardCharsets.UTF_8);
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException ex) {
                LOG.at(Level.WARNING).withCause(ex).log("Could not save " + file);
            }
        }
    }
}
