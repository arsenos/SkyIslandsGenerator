package com.skyislands.moderation;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.NameMatching;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.skyislands.protect.IslandProtection;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Player reports (/report). Saved in reports.json in the plugin folder; online staff (moderators and
 * admins) get a notice; players only ever see "Report sent to the staff."
 *
 * <p>Discord: reports-config.json holds {@code "discordWebhookUrl": ""}. Empty = off. When Sam pastes
 * a webhook URL there (no restart needed), each new report is also posted to that channel, in the
 * background, with mentions disabled. Discord being down never blocks or loses a report.
 */
public final class Reports {

    public static final long COOLDOWN_MS = 60_000;
    public static final int MAX_PER_HOUR = 5;
    public static final int REASON_MIN = 5;
    public static final int REASON_MAX = 200;

    /** One report. Mutable only through this class (under its lock). */
    public static final class Report {
        int id;
        String reporter = "", reporterUuid = "", reported = "", reportedUuid = "", reason = "", world = "";
        int x, y, z;
        long time;
        boolean open = true;
        String closedBy = "", note = "";
        long closedAt;
        boolean discordSent;

        public int id() { return id; }
        public String reporter() { return reporter; }
        public String reported() { return reported; }
        public String reason() { return reason; }
        public String world() { return world; }
        public int x() { return x; }
        public int y() { return y; }
        public int z() { return z; }
        public long time() { return time; }
        public boolean open() { return open; }
        public String closedBy() { return closedBy; }
        public String note() { return note; }
    }

    private static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter LOCAL = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm z").withZone(ZoneId.systemDefault());

    private static Path file;
    private static Path configFile;
    private static final List<Report> REPORTS = new ArrayList<>();
    private static int nextId = 1;
    private static final Map<UUID, Deque<Long>> SENT = new ConcurrentHashMap<>();
    private static volatile HttpClient http;
    private static volatile boolean warnedBadUrl;

    private Reports() {
    }

    // ------------------------------------------------------------------ files

    static synchronized void install(@Nonnull Path dataDir) {
        file = dataDir.resolve("reports.json");
        configFile = dataDir.resolve("reports-config.json");
        REPORTS.clear();
        nextId = 1;
        JsonObject root = ModIO.readObject(file);
        if (root != null) {
            if (root.has("nextId")) nextId = Math.max(1, root.get("nextId").getAsInt());
            if (root.has("reports") && root.get("reports").isJsonArray()) {
                for (JsonElement el : root.getAsJsonArray("reports")) {
                    try {
                        Report r = ModIO.GSON.fromJson(el, Report.class);
                        if (r != null) {
                            REPORTS.add(r);
                            nextId = Math.max(nextId, r.id + 1);
                        }
                    } catch (RuntimeException e) {
                        ModIO.LOG.at(Level.WARNING).log("[SkyIslands] Skipped a broken entry in reports.json");
                    }
                }
            }
        }
        if (ModIO.readObject(configFile) == null) {
            JsonObject cfg = new JsonObject();
            cfg.addProperty("_help", "Paste a Discord webhook URL (channel settings > Integrations > Webhooks) to also post "
                    + "new /report reports there. Leave empty to keep reports in game only. No restart needed.");
            cfg.addProperty("discordWebhookUrl", "");
            ModIO.saveJsonAsync(configFile, () -> cfg);
        }
        long open = REPORTS.stream().filter(r -> r.open).count();
        ModIO.LOG.at(Level.INFO).log("[SkyIslands] Reports: " + open + " open, " + REPORTS.size() + " total. Discord "
                + (webhookUrl() == null ? "off" : "on") + ".");
    }

    private static void save() {
        ModIO.saveJsonAsync(file, () -> {
            JsonObject root = new JsonObject();
            synchronized (Reports.class) {
                root.addProperty("nextId", nextId);
                JsonArray arr = new JsonArray();
                for (Report r : REPORTS) arr.add(ModIO.GSON.toJsonTree(r));
                root.add("reports", arr);
            }
            return root;
        });
    }

    // ------------------------------------------------------------------ staff

    public static boolean isStaff(@Nonnull PlayerRef p) {
        return p.hasPermission(Moderation.MODERATOR_PERMISSION) || IslandProtection.isAdmin(p);
    }

    static void tellStaff(@Nonnull String text) {
        try {
            Message m = Message.raw(ModIO.PREFIX + text).color(com.skyislands.social.Tone.NEWS.hex);
            for (PlayerRef p : Universe.get().getPlayers()) {
                if (isStaff(p)) p.sendMessage(m);
            }
        } catch (RuntimeException e) {
            ModIO.LOG.at(Level.FINE).withCause(e).log("[SkyIslands] Could not notify staff");
        }
    }

    // ------------------------------------------------------------------ submit

    /** Removes @everyone / @here / Discord mention syntax and every '@', trims, squashes spaces. */
    @Nonnull
    static String cleanReason(@Nonnull String s) {
        String out = s.replaceAll("<@[!&]?\\d+>", "").replaceAll("(?i)@(everyone|here)", "").replace("@", "");
        out = out.replaceAll("[\\p{Cntrl}]", " ").replaceAll("\\s+", " ").trim();
        if (out.length() >= 2 && out.startsWith("\"") && out.endsWith("\"")) out = out.substring(1, out.length() - 1).trim();
        return out;
    }

    /** What {@link #submit} answers when the report went through. */
    static final String SENT_TEXT = "Report sent to the staff.";

    /** Files a report. Returns the one line to show the reporter. */
    @Nonnull
    public static String submit(@Nonnull PlayerRef reporter, @Nonnull String reportedName, @Nonnull String rawReason) {
        String name = reportedName.trim().replace("@", "");
        if (name.isEmpty()) return "Usage: /report <player> <reason>";
        String reason = cleanReason(rawReason);
        if (reason.length() < REASON_MIN) return "Please say what happened (at least " + REASON_MIN + " characters).";
        if (reason.length() > REASON_MAX) return "Please keep the reason under " + REASON_MAX + " characters.";

        PlayerRef target = null;
        try {
            target = Universe.get().getPlayerByUsername(name, NameMatching.EXACT_IGNORE_CASE);
        } catch (RuntimeException ignored) {
            // offline: reported by name only
        }
        String targetUuid = target != null ? target.getUuid().toString() : "";
        if (target == null) {
            String known = GriefLog.uuidByName(name);
            if (known != null) targetUuid = known;
        }
        if (name.equalsIgnoreCase(reporter.getUsername()) || targetUuid.equals(reporter.getUuid().toString())) {
            return "You can't report yourself.";
        }

        UUID rid = reporter.getUuid();
        long now = System.currentTimeMillis();
        if (!IslandProtection.isAdmin(reporter)) {
            Deque<Long> times = SENT.computeIfAbsent(rid, k -> new ArrayDeque<>());
            synchronized (times) {
                while (!times.isEmpty() && now - times.peekFirst() > 3_600_000L) times.pollFirst();
                if (!times.isEmpty() && now - times.peekLast() < COOLDOWN_MS) {
                    return "Please wait a minute before sending another report.";
                }
                if (times.size() >= MAX_PER_HOUR) return "You've sent " + MAX_PER_HOUR + " reports this hour. Please wait a bit.";
                times.addLast(now);
            }
        }

        // Where: the reported player's spot if they're online, else the reporter's.
        PlayerRef at = target != null ? target : reporter;
        String world = "";
        int x = 0, y = 0, z = 0;
        try {
            World w = Universe.get().getWorld(at.getWorldUuid());
            if (w != null) world = w.getName();
            Vector3d pos = at.getTransform().getPosition();
            x = (int) Math.floor(pos.x);
            y = (int) Math.floor(pos.y);
            z = (int) Math.floor(pos.z);
        } catch (RuntimeException ignored) {
            // no position: 0 0 0
        }

        Report r = new Report();
        synchronized (Reports.class) {
            r.id = nextId++;
            r.reporter = reporter.getUsername();
            r.reporterUuid = rid.toString();
            r.reported = target != null ? target.getUsername() : name;
            r.reportedUuid = targetUuid;
            r.reason = reason;
            r.world = world;
            r.x = x;
            r.y = y;
            r.z = z;
            r.time = now;
            REPORTS.add(r);
        }
        save();
        ModIO.LOG.at(Level.INFO).log("[SkyIslands] Report #" + r.id + ": " + r.reporter + " reported " + r.reported
                + ": " + reason);
        tellStaff("New report #" + r.id + ": " + r.reporter + " reported " + r.reported + ": \"" + reason
                + "\". See /reports view " + r.id);
        postToDiscord(r, true);
        return SENT_TEXT;
    }

    // ------------------------------------------------------------------ staff actions

    /** Open reports, newest first. */
    @Nonnull
    public static synchronized List<Report> open() {
        List<Report> out = new ArrayList<>();
        for (int i = REPORTS.size() - 1; i >= 0; i--) if (REPORTS.get(i).open) out.add(REPORTS.get(i));
        return out;
    }

    @Nullable
    public static synchronized Report find(int id) {
        for (Report r : REPORTS) if (r.id == id) return r;
        return null;
    }

    /** Closes a report. False if it doesn't exist or is already closed. */
    public static boolean close(int id, @Nonnull String by, @Nonnull String note) {
        synchronized (Reports.class) {
            Report r = find(id);
            if (r == null || !r.open) return false;
            r.open = false;
            r.closedBy = by;
            r.note = cleanReason(note);
            r.closedAt = System.currentTimeMillis();
        }
        save();
        return true;
    }

    @Nonnull
    public static String when(long millis) {
        Instant t = Instant.ofEpochMilli(millis);
        return UTC.format(t) + " (" + LOCAL.format(t) + ")";
    }

    // ------------------------------------------------------------------ Discord

    /** The webhook URL from reports-config.json, or null when empty or not a Discord webhook. */
    @Nullable
    static String webhookUrl() {
        JsonObject cfg = ModIO.readObject(configFile);
        if (cfg == null || !cfg.has("discordWebhookUrl") || !cfg.get("discordWebhookUrl").isJsonPrimitive()) return null;
        String url = cfg.get("discordWebhookUrl").getAsString().trim();
        if (url.isEmpty()) return null;
        if (!url.matches("https://(?:(?:ptb|canary)\\.)?discord(?:app)?\\.com/api/webhooks/\\S+")) {
            if (!warnedBadUrl) {
                warnedBadUrl = true;
                ModIO.LOG.at(Level.WARNING).log("[SkyIslands] reports-config.json: discordWebhookUrl is not a Discord "
                        + "webhook URL (https://discord.com/api/webhooks/...). Reports stay in game only.");
            }
            return null;
        }
        return url;
    }

    private static void postToDiscord(@Nonnull Report r, boolean retryOnce) {
        ModIO.async(() -> {
            String url = webhookUrl();
            if (url == null) return;
            String content = "**Report #" + r.id + "**\n"
                    + "Reporter: " + r.reporter + "\n"
                    + "Reported: " + r.reported + "\n"
                    + "Reason: " + r.reason + "\n"
                    + "Where: " + (r.world.isEmpty() ? "?" : r.world) + " " + r.x + " " + r.y + " " + r.z + "\n"
                    + "Time: " + when(r.time);
            if (content.length() > 1900) content = content.substring(0, 1900);
            JsonObject body = new JsonObject();
            body.addProperty("content", content);
            body.addProperty("username", "Sky Islands reports");
            JsonObject mentions = new JsonObject();
            mentions.add("parse", new JsonArray());
            body.add("allowed_mentions", mentions);
            HttpClient client = http;
            if (client == null) {
                client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
                http = client;
            }
            HttpRequest req;
            try {
                req = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(ModIO.GSON.toJson(body))).build();
            } catch (IllegalArgumentException e) {
                ModIO.LOG.at(Level.WARNING).log("[SkyIslands] Discord webhook URL is not valid; report #" + r.id + " stays in game only.");
                return;
            }
            client.sendAsync(req, HttpResponse.BodyHandlers.discarding()).whenComplete((resp, err) -> {
                boolean ok = err == null && resp != null && resp.statusCode() / 100 == 2;
                if (ok) {
                    synchronized (Reports.class) {
                        r.discordSent = true;
                    }
                    save();
                    return;
                }
                String why = err != null ? err.getClass().getSimpleName() : "HTTP " + resp.statusCode();
                ModIO.LOG.at(Level.WARNING).log("[SkyIslands] Could not post report #" + r.id + " to Discord (" + why
                        + ")" + (retryOnce ? "; trying again in a minute." : "; it stays in reports.json."));
                if (retryOnce) {
                    CompletableFuture.delayedExecutor(60, TimeUnit.SECONDS).execute(() -> postToDiscord(r, false));
                }
            });
        });
    }
}
