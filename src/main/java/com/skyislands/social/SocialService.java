package com.skyislands.social;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.protocol.Direction;
import com.hypixel.hytale.protocol.Position;
import com.hypixel.hytale.protocol.packets.world.SpawnParticleSystem;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.particle.config.ParticleSystem;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.skyislands.IslandService;
import com.skyislands.grid.IslandPlot;
import com.skyislands.protect.IslandProtection;
import org.joml.Vector3d;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.MonthDay;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

/**
 * Batch 11's timers and join steps in one place: play time, AFK, chat tips (item 18), border sparkles
 * (5), Starter Lobby snow (19), the daily restart (23), Discord up/down posts (8), the welcome line for
 * new players (24), the daily reward (10), "what's new" (17), the survival reset line (6), the
 * "while you were away" line (15) and the checklist reminder (21).
 */
public final class SocialService {

    private static final long TICK_MS = 2_000L;
    /** Batch 13: a bigger, brighter twinkle made for the border (the old firefly specks were too small to see). */
    // Pull #15 (item 16): Sam saw no border sparkles after Pull #14. Unconfirmed cause (no console line yet): the
    // Pull #14 twinkle was tiny (0.2 to 0.3 of a block), one every 2 s per edge, pale green and added onto the
    // bright daytime sky, so it didn't show. SkyIslands_Border is a warm gold glow about three times bigger.
    private static final String[] SPARKLES = {"SkyIslands_Border", "SkyIslands_Sparkle", "SkyIslands_Fireflies"};
    private static final Set<UUID> SPARKLE_LOGGED = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static volatile String sparkle;
    private static volatile boolean sparkleChecked;
    private static volatile long sparkleNextLook;
    private static volatile long snowNextLook;
    private static final String[] SNOW_SYSTEMS = {"Snow_Light", "Snow", "Snow_Heavy", "Weather_Snow", "Snowfall"};
    /** Marker the start script looks for: a planned restart (exit code 0) is followed by a new start. */
    public static final String RESTART_FLAG = "restart.flag";

    private static IslandService service;
    private static IslandProtection protection;
    private static ScheduledExecutorService scheduler;
    private static long ticks;
    private static int tipIndex;
    private static long lastTipAt;
    private static long restartAt;
    private static final Set<Long> RESTART_WARNED = new HashSet<>();
    private static volatile boolean restarting;
    private static String snowSystem;
    private static boolean snowChecked;
    private static String whatsNewVersion = "";
    private static List<String> whatsNewEn = List.of();
    private static List<String> whatsNewFr = List.of();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();

    private SocialService() {
    }

    // ------------------------------------------------------------------ lifecycle

    public static synchronized void install(@Nonnull JavaPlugin plugin, @Nonnull IslandService islandService) {
        stop();
        service = islandService;
        protection = new IslandProtection(islandService.registry());
        Path dir = plugin.getDataDirectory();
        SocialStore.load(dir);
        com.skyislands.progress.Founders.install(dir);   // draft 18
        com.skyislands.progress.Donators.install(dir);
        try {
            GuestBook.load(dir);   // Pull #39
        } catch (java.io.IOException e) {
            SocialStore.LOG.at(java.util.logging.Level.WARNING).withCause(e).log("[SkyIslands] The guest books start empty");
        }
        SocialConfig.load(dir.resolve("social.json"));
        ChatChannels.load(dir.resolve("chat-channels.json"));   // Pull #14 (item 4)
        DailyReward.load(dir);
        Chat.install(islandService);
        loadWhatsNew();
        restartAt = nextRestart(System.currentTimeMillis());
        lastTipAt = System.currentTimeMillis();
        try {
            Files.deleteIfExists(Path.of(RESTART_FLAG));   // a planned restart just happened
        } catch (Exception ignored) {
            // not our folder
        }
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-Social");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleWithFixedDelay(SocialService::tickSafe, 10_000L, TICK_MS, TimeUnit.MILLISECONDS);
        SocialConfig c = SocialConfig.get();
        SocialStore.LOG.at(Level.INFO).log("[SkyIslands] Batch 11 social features on: AFK " + (c.afkEnabled ? c.afkTagMinutes + "/" + c.afkKickMinutes + " min" : "off")
                + ", tips " + (c.tipsEnabled ? "every " + c.tipMinutes + " min" : "off")
                + ", daily restart " + (c.dailyRestartEnabled ? String.format("%02d:%02d", c.dailyRestartHour, c.dailyRestartMinute) : "off")
                + ", Discord status " + (c.discordStatusWebhook.isBlank() ? "off (no webhook in social.json)" : "on") + ".");
        postStatus(true);
        postNews();
        syncFeatures(dir);
        ChatTabs.install();   // Pull #49
        ChatLine.install();   // Pull #22
    }

    public static synchronized void stop() {
        ChatLine.stop();
        ChatTabs.stop();
        ScheduledExecutorService s = scheduler;
        scheduler = null;
        if (s != null) {
            s.shutdownNow();
            postStatus(false);
        }
        SocialStore.stop();
    }

    // ------------------------------------------------------------------ join

    /**
     * World thread, from the join listener (sky worlds). firstJoin = first time on the server;
     * hasIsland = they own an island.
     */
    public static void onJoin(@Nonnull PlayerRef player, boolean firstJoin, boolean hasIsland) {
        try {
            Afk.joined(player.getUuid());   // Pull #15 (item 9): idle timer starts fresh on every join
            String uuid = player.getUuid().toString();
            SocialStore.PlayerData d = SocialStore.player(uuid);
            boolean known = d.firstSeen > 0;
            if (!known) d.firstSeen = System.currentTimeMillis();
            d.name = player.getUsername();
            d.lastSeen = System.currentTimeMillis();
            if (!known && !firstJoin && hasIsland) {
                // played before batch 11: no checklist nagging, no "what's new" for old news
                Checklist.markDoneQuietly(uuid);
            }
            if (hasIsland) Checklist.tick(player, Checklist.CREATE);
            SocialStore.savePlayers();

            if (firstJoin && SocialConfig.get().welcomeNewPlayers) {
                for (PlayerRef other : Universe.get().getPlayers()) {
                    if (other.getUuid().equals(player.getUuid())) continue;
                    other.sendMessage(com.skyislands.social.Fr.raw(other, SocialStore.PREFIX + Lang.t(other, "welcome.new", player.getUsername())).color(Tone.NEWS.hex));
                }
            }
            if (!firstJoin) {
                Visits.awaySummary(player);
                whatsNew(player, d);
                resetLine(player);
                com.skyislands.season.Seasons.greet(player);   // Pull #62
                ChatChannels.showWhere(player);   // Pull #21
                if (!Checklist.finished(player) && hasIsland) Checklist.show(player);
            } else {
                d.lastWhatsNew = whatsNewVersion;   // new players don't need old news
                SocialStore.savePlayers();
            }
            Ranks.grantBasics(player);   // batch 13 (item 35)
            DailyReward.onJoin(player);
            Achievements.check(player);
            Afk.activity(player);
            com.skyislands.progress.Founders.gold(player);
            com.skyislands.progress.Donators.color(player);
        } catch (RuntimeException e) {
            SocialStore.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Join extras failed for " + player.getUsername());
        }
    }

    private static void resetLine(PlayerRef player) {
        long next = com.skyislands.portals.PortalService.nextResetMillis();
        long left = next - System.currentTimeMillis();
        if (next <= 0 || left <= 0) return;
        Lang.say(player, "reset.left", duration(left, Lang.of(player)));
    }

    /** "2 days 5 hours" / "2 jours 5 heures", or minutes when under an hour. */
    static String duration(long ms, String lang) {
        boolean fr = Lang.FR.equals(lang);
        long mins = Math.max(1, ms / 60_000L);
        long days = mins / 1440, hours = (mins % 1440) / 60, m = mins % 60;
        if (days > 0) return days + (fr ? (days == 1 ? " jour " : " jours ") : (days == 1 ? " day " : " days "))
                + hours + (fr ? (hours == 1 ? " heure" : " heures") : (hours == 1 ? " hour" : " hours"));
        if (hours > 0) return hours + (fr ? " h " : " h ") + m + " min";
        return m + " min";
    }

    // ------------------------------------------------------------------ what's new

    private static void loadWhatsNew() {
        try (InputStream in = SocialService.class.getResourceAsStream("/whatsnew.json")) {
            if (in == null) return;
            JsonObject o = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            whatsNewVersion = o.get("version").getAsString();
            List<String> en = new ArrayList<>(), fr = new ArrayList<>();
            o.getAsJsonArray("en").forEach(e -> en.add(e.getAsString()));
            o.getAsJsonArray("fr").forEach(e -> fr.add(e.getAsString()));
            whatsNewEn = en;
            whatsNewFr = fr;
        } catch (Exception e) {
            SocialStore.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read whatsnew.json from the plugin jar.");
        }
    }

    private static void whatsNew(PlayerRef player, SocialStore.PlayerData d) {
        // batch 13 (item 7): shown on every login (Sam), not once per version
        if (!SocialConfig.get().whatsNewOnJoin || whatsNewVersion.isEmpty()) return;
        String lang = Lang.of(player);
        player.sendMessage(com.skyislands.social.Fr.raw(player, SocialStore.PREFIX + Lang.text(lang, "news.head", whatsNewVersion)).color(Tone.NEWS.hex));
        for (String line : Lang.FR.equals(lang) ? whatsNewFr : whatsNewEn) {
            player.sendMessage(com.skyislands.social.Fr.raw(player, "  - " + line).color(Tone.TEXT.hex));
        }
        d.lastWhatsNew = whatsNewVersion;
        SocialStore.savePlayers();
    }

    // ------------------------------------------------------------------ tick

    private static void tickSafe() {
        try {
            tick();
        } catch (Throwable t) {
            SocialStore.LOG.at(Level.FINE).withCause(t).log("[SkyIslands] Social tick failed");
        }
    }

    private static void tick() {
        ticks++;
        SocialConfig c = SocialConfig.get();
        List<PlayerRef> online = new ArrayList<>(Universe.get().getPlayers());
        long now = System.currentTimeMillis();
        // play time and AFK every 2 s
        Set<UUID> here = new HashSet<>();
        for (PlayerRef p : online) {
            here.add(p.getUuid());
            if (Afk.isAfk(p.getUuid())) continue;
            SocialStore.PlayerData d = SocialStore.player(p.getUuid().toString());
            d.playedMillis += TICK_MS;
        }
        if (ticks % 30 == 0) {
            SocialStore.savePlayers();   // play time once a minute
            for (PlayerRef p : online) com.skyislands.progress.SkyRanks.check(p);
        }
        Afk.tick(c);
        com.skyislands.progress.Founders.tick(online);   // draft 18: active minutes
        // tips
        if (c.tipsEnabled && !online.isEmpty() && now - lastTipAt >= c.tipMinutes * 60_000L) {
            lastTipAt = now;
            int i = tipIndex++;
            for (PlayerRef p : online) {
                List<String> tips = Lang.FR.equals(Lang.of(p)) ? c.tipsFr : c.tipsEn;
                if (tips.isEmpty()) continue;
                p.sendMessage(com.skyislands.social.Fr.raw(p, (Lang.FR.equals(Lang.of(p)) ? "[Astuce] " : "[Tip] ") + tips.get(i % tips.size())).color(Tone.HELP.hex));
            }
        }
        // sparkles and snow
        if (c.borderSparkles) sparkles(online);
        boolean snowing = c.holidaySnow && inSnowSeason(c);
        if (snowing && ticks % 2 == 0) snow(online);
        String falls = ticks % 2 == 0 ? com.skyislands.season.Seasons.particle() : null;   // Pull #62
        if (falls != null && !(snowing && falls.startsWith("Snow"))) fall(falls, falls.startsWith("Snow") ? 10 : 3, online);
        // daily restart
        if (c.dailyRestartEnabled) restartTimer(now);
    }

    // ------------------------------------------------------------------ border sparkles (item 5)

    /** A few twinkles along the edge of the owner's own protected square, only for the owner, only when near it. */
    @javax.annotation.Nullable
    static String sparkleSystem() {
        // Pull #14 (item 3): the first look ran before our asset pack was ready and gave up for good; now it
        // looks again every minute until the particle is there, and logs only the first miss and the find
        long nowMs = System.currentTimeMillis();
        if (sparkle == null && nowMs >= sparkleNextLook) {
            sparkleNextLook = nowMs + 60_000L;
            boolean first = !sparkleChecked;
            sparkleChecked = true;
            for (String s : SPARKLES) {
                if (ParticleSystem.getAssetMap().getAsset(s) != null) {
                    sparkle = s;
                    break;
                }
            }
            if (sparkle != null || first) SocialStore.LOG.at(Level.INFO).log(sparkle == null
                    ? "[SkyIslands] Border sparkles: no sparkle particle loaded yet (tried " + String.join(", ", SPARKLES) + "); looking again every minute."
                    : "[SkyIslands] Border sparkles use particle " + sparkle + ".");
        }
        return sparkle;
    }

    /** Pull #31: from this many blocks away the sparkles of a border show, from inside and from outside (Sam: seen from 15). */
    private static final double SPARKLE_FROM = 20;

    private static void sparkles(List<PlayerRef> online) {
        String sparkleId = sparkleSystem();
        boolean cubes = SocialConfig.get().borderWalls;
        if (sparkleId == null && !cubes) return;
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        for (PlayerRef p : online) {
            Vector3d pos;
            try {
                pos = p.getTransform().getPosition();
            } catch (RuntimeException e) {
                continue;
            }
            for (IslandPlot plot : Chat.islandsNear(p, (int) SPARKLE_FROM)) {
                if (plot.isStarter() || !IslandProtection.isMember(plot, p.getUuid().toString())) continue;
                int[] b = IslandProtection.claimBounds(plot);
                for (int edge = 0; edge < 4; edge++) {
                    double[] e = BorderWalls.closest(b, edge, pos.x, pos.z);
                    double far = Math.hypot(e[0] - pos.x, e[1] - pos.z);
                    if (far > SPARKLE_FROM) continue;
                    if (SPARKLE_LOGGED.add(p.getUuid())) {
                        SocialStore.LOG.at(Level.INFO).log("[SkyIslands] Border sparkles (" + sparkleId + (cubes ? " and small gold cubes" : "")
                                + ") showing for " + p.getUsername() + " at the edge of " + plot.id() + ", " + (int) far + " blocks away.");
                    }
                    if (cubes) BorderWalls.twinkle(p, b, edge >= 2, e[0], pos.y, e[1], far, rnd);   // seen without particles too
                    if (sparkleId == null) continue;
                    for (BorderWalls.Box glow : BorderWalls.twinkles(b, edge >= 2, e[0], pos.y, e[1], far, rnd).subList(0, 3)) {
                        sendParticle(sparkleId, glow.x(), glow.y(), glow.z(), 0.7f, List.of(p));
                    }
                }
            }
        }
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static void sendParticle(String system, double x, double y, double z, float scale, List<PlayerRef> to) {
        SpawnParticleSystem pkt = new SpawnParticleSystem(system, null, new Position(x, y, z),
                new Direction(0f, 0f, 0f), scale, null, 3f);
        for (PlayerRef p : to) {
            try {
                p.getPacketHandler().writeNoCache(pkt);
            } catch (RuntimeException ignored) {
                // left mid-tick
            }
        }
    }

    /** Pull #30: the last time each player asked for the border; an older showing stops when a new one starts. */
    private static final java.util.Map<UUID, Object> BORDERS = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * /island border and the menu's Show my border: for 10 seconds, walls of light on the four sides of the island's protected
     * area (Pull #30), with sparks on them and a turning gear on each corner. Only this player sees them. Returns null when
     * shown, else the reason.
     */
    @javax.annotation.Nullable
    public static String showBorder(@Nonnull PlayerRef p, @Nonnull IslandPlot plot) {
        int[] b = IslandProtection.claimBounds(plot);
        UUID id = p.getUuid(), world = p.getWorldUuid();
        Vector3d at = new Vector3d(p.getTransform().getPosition());
        String sys = sparkleSystem();
        Object run = new Object();
        if (BORDERS.put(id, run) != null) BorderWalls.clear(p);   // pressed again: the old walls go, or both would be seen
        int pieces = SocialConfig.get().borderWalls ? BorderWalls.show(p, b, at) : 0;
        SocialStore.LOG.at(Level.INFO).log("[SkyIslands] Border of " + plot.id() + " shown to " + p.getUsername() + ": " + pieces
                + " pieces of light, sparks " + (sys == null ? "off" : "on") + ".");
        if (pieces == 0 && sys == null) {
            BORDERS.remove(id, run);
            return "The border can't be shown on this server.";
        }
        java.util.concurrent.ScheduledExecutorService ex = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "SkyIslands-Border");
            t.setDaemon(true);
            return t;
        });
        int[] left = {BorderWalls.SECONDS};
        ex.scheduleAtFixedRate(() -> {
            try {
                boolean moved = !java.util.Objects.equals(world, p.getWorldUuid());
                if (left[0]-- <= 0 || BORDERS.get(id) != run || moved) {
                    if (BORDERS.remove(id, run) && moved) BorderWalls.clear(p);   // off to another world: the walls don't come along
                    ex.shutdown();
                    return;
                }
                if (sys != null) borderSparks(p, sys, b);
            } catch (RuntimeException e) {
                BORDERS.remove(id, run);
                ex.shutdown();
            }
        }, 0, 1, java.util.concurrent.TimeUnit.SECONDS);
        return null;
    }

    /** One second of sparks on the walls. Pull #30: at most about 64 (it was 160), up and down the wall instead of in one line. */
    private static void borderSparks(PlayerRef p, String sys, int[] b) {
        Vector3d me = p.getTransform().getPosition();
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        int w = b[2] + 1 - b[0], d = b[3] + 1 - b[1];
        double step = Math.max(4, (2.0 * (w + d)) / 64.0);
        for (double a = rnd.nextDouble(step); a <= w; a += step) {
            border(p, me, sys, b[0] + a, me.y + rnd.nextDouble(-1, 8), b[1], 1.0);
            border(p, me, sys, b[0] + a, me.y + rnd.nextDouble(-1, 8), b[3] + 1, 1.0);
        }
        for (double a = rnd.nextDouble(step); a <= d; a += step) {
            border(p, me, sys, b[0], me.y + rnd.nextDouble(-1, 8), b[1] + a, 1.0);
            border(p, me, sys, b[2] + 1, me.y + rnd.nextDouble(-1, 8), b[1] + a, 1.0);
        }
        // Pull #26: a turning gear on each corner
        if (ParticleSystem.getAssetMap().getAsset(com.skyislands.util.Bursts.CORNER) == null) return;
        for (int cx : new int[]{b[0], b[2] + 1}) for (int cz : new int[]{b[1], b[3] + 1}) {
            border(p, me, com.skyislands.util.Bursts.CORNER, cx, me.y + 1.5, cz, 1.6);
        }
    }

    /** Pull #28: a spark of the border, bigger the further away it is: from the middle of an island the edge is 100 to 400 blocks away. */
    private static void border(PlayerRef p, Vector3d me, String system, double x, double y, double z, double size) {
        sendParticle(system, x, y, z, borderScale(Math.hypot(x - me.x, z - me.z), size), List.of(p));
    }

    static float borderScale(double far, double size) {
        return (float) (size * clamp(far / 20, 1, 20));
    }

    /** Batch 13: staff test, /iadmin particle <name>: plays any particle system in front of them. */
    @javax.annotation.Nullable
    public static String testParticle(@Nonnull PlayerRef p, @Nonnull String name) {
        if (ParticleSystem.getAssetMap().getAsset(name) == null) return "No particle system named " + name + " on this server.";
        Vector3d pos = p.getTransform().getPosition();
        for (int i = 0; i < 5; i++) {
            sendParticle(name, pos.x + 2, pos.y + 1 + i * 0.5, pos.z, 1.5f, List.of(p));
        }
        return null;
    }

    // ------------------------------------------------------------------ snow (item 19)

    static boolean inSnowSeason(SocialConfig c) {
        try {
            MonthDay from = MonthDay.parse("--" + c.snowFrom), to = MonthDay.parse("--" + c.snowTo);
            MonthDay today = MonthDay.from(LocalDate.now());
            return from.isBefore(to) || from.equals(to)
                    ? !today.isBefore(from) && !today.isAfter(to)
                    : !today.isBefore(from) || !today.isAfter(to);   // wraps over New Year
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Falling snow around players standing on the Starter Lobby. */
    private static void snow(List<PlayerRef> online) {
        long nowMs = System.currentTimeMillis();
        if (snowSystem == null && nowMs >= snowNextLook) {   // Pull #14: keep looking, like the sparkles
            snowNextLook = nowMs + 60_000L;
            boolean first = !snowChecked;
            snowChecked = true;
            for (String s : SNOW_SYSTEMS) {
                if (ParticleSystem.getAssetMap().getAsset(s) != null) {
                    snowSystem = s;
                    break;
                }
            }
            if (snowSystem != null || first) SocialStore.LOG.at(Level.INFO).log(snowSystem == null
                    ? "[SkyIslands] Holiday snow: no snow particle found on this server (tried " + String.join(", ", SNOW_SYSTEMS) + "); snow is off."
                    : "[SkyIslands] Holiday snow on the Starter Lobby, using particle " + snowSystem + ".");
        }
        if (snowSystem != null) fall(snowSystem, 10, online);
    }

    /** This many of them above every player on the lobby. */
    private static void fall(String system, int many, List<PlayerRef> online) {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        for (PlayerRef p : online) {
            IslandPlot plot = Chat.islandUnder(p);
            if (plot == null || !plot.isStarter()) continue;
            Vector3d pos;
            try {
                pos = p.getTransform().getPosition();
            } catch (RuntimeException e) {
                continue;
            }
            // batch 13: more snow, spread wider and closer above the player (3 small systems were never seen)
            for (int i = 0; i < many; i++) {
                sendParticle(system, pos.x + rnd.nextDouble(-16, 16), pos.y + rnd.nextDouble(5, 10),
                        pos.z + rnd.nextDouble(-16, 16), 2f, List.of(p));
            }
        }
    }

    // ------------------------------------------------------------------ daily restart (item 23)

    private static long nextRestart(long now) {
        SocialConfig c = SocialConfig.get();
        LocalDateTime t = LocalDate.now().atTime(c.dailyRestartHour, c.dailyRestartMinute);
        long at = t.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
        if (at <= now + 20 * 60_000L) at += 86_400_000L;   // never within 20 min of starting up
        return at;
    }

    private static void restartTimer(long now) {
        if (restarting || restartAt <= 0) return;
        long left = restartAt - now;
        for (long mins : new long[]{15, 5, 1}) {
            if (left <= mins * 60_000L && left > (mins - 1) * 60_000L - 2_000L && RESTART_WARNED.add(mins)) {
                for (PlayerRef p : Universe.get().getPlayers()) {
                    p.sendMessage(com.skyislands.social.Fr.raw(p, SocialStore.PREFIX + Lang.t(p, "restart.warn", duration(mins * 60_000L, Lang.of(p))))
                            .color(Tone.NO.hex));
                }
            }
        }
        if (left > 0) return;
        restarting = true;
        SocialStore.LOG.at(Level.INFO).log("[SkyIslands] Daily restart: saving and stopping; the start script starts the server again.");
        try {
            Files.writeString(Path.of(RESTART_FLAG), "planned daily restart " + LocalDateTime.now());
        } catch (Exception e) {
            SocialStore.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not write " + RESTART_FLAG
                    + "; the server will stop but the start script may not start it again.");
        }
        try {
            var cm = com.hypixel.hytale.server.core.command.system.CommandManager.get();
            cm.handleCommand(com.hypixel.hytale.server.core.console.ConsoleSender.INSTANCE, "stop");
        } catch (Throwable t) {
            restarting = false;
            restartAt = nextRestart(System.currentTimeMillis());
            SocialStore.LOG.at(Level.WARNING).withCause(t).log("[SkyIslands] Daily restart failed to stop the server.");
        }
    }

    /** For /iadmin restart status. */
    public static String restartStatus() {
        SocialConfig c = SocialConfig.get();
        if (!c.dailyRestartEnabled) return "Daily restart is off (social.json).";
        return "Next daily restart in " + duration(restartAt - System.currentTimeMillis(), Lang.EN) + ".";
    }

    // ------------------------------------------------------------------ Discord status (item 8)

    /** Pull #22: each language in its own channel. Without a French link there's no French post. */
    private static void postStatus(boolean up) {
        SocialConfig c = SocialConfig.get();
        List<CompletableFuture<?>> sent = new ArrayList<>();
        postStatus(sent, "discordStatusWebhook", c.discordStatusWebhook, up ? ":green_circle: The Floating Isles is online. Come play!"
                : ":red_circle: The Floating Isles is going offline (restart or maintenance).");
        postStatus(sent, "discordStatusWebhookFr", c.discordStatusWebhookFr, up ? ":green_circle: The Floating Isles est en ligne. Viens jouer !"
                : ":red_circle: The Floating Isles va s'arrêter (redémarrage ou entretien).");
        if (up || sent.isEmpty()) return;
        try {
            CompletableFuture.allOf(sent.toArray(new CompletableFuture[0])).get(4, TimeUnit.SECONDS);   // shutting down: wait (max 4 s)
        } catch (Exception e) {
            SocialStore.LOG.at(Level.INFO).log("[SkyIslands] Discord status post failed (" + e.getClass().getSimpleName() + ").");
        }
    }

    private static void postStatus(List<CompletableFuture<?>> sent, String setting, String url, String text) {
        if (!DiscordNews.usable(url)) return;
        try {
            sent.add(HTTP.sendAsync(DiscordNews.request(url, text, 4), HttpResponse.BodyHandlers.discarding()).handle((r, e) -> {
                if (e != null || r.statusCode() / 100 != 2) {
                    SocialStore.LOG.at(Level.WARNING).log("[SkyIslands] Discord didn't take the online/offline post of " + setting
                            + " (" + (e != null ? e.getClass().getSimpleName() : "answer " + r.statusCode()) + "). Check that link in social.json.");
                }
                return null;
            }));
        } catch (Exception e) {
            // no address in the log: the message of an exception can hold it
            SocialStore.LOG.at(Level.INFO).log("[SkyIslands] Discord status post failed (" + e.getClass().getSimpleName() + ").");
        }
    }

    /**
     * Pull #21: the "what's new" of this version to the changelog channel. Pull #22: English and French each to their own
     * channel (see {@link DiscordNews}). Once per version and channel: it's marked as posted only after Discord accepted
     * every part, so a failed post is tried at the next start, and one channel never holds up the other.
     */
    private static void postNews() {
        SocialConfig c = SocialConfig.get();
        String version = whatsNewVersion;
        List<DiscordNews.Target> targets = DiscordNews.plan(c.discordNewsWebhook, c.discordNewsWebhookFr, c.discordNewsPosted, c.discordNewsPostedFr, version);
        if (targets.isEmpty()) return;
        List<String> en = newsPosts("**The Floating Isles " + version + ": what's new**", whatsNewEn);
        List<String> fr = newsPosts("**The Floating Isles " + version + " : quoi de neuf**", whatsNewFr);
        Thread t = new Thread(() -> {
            for (DiscordNews.Target target : targets) {
                List<String> posts = target.fr() ? fr : en;
                String which = target.fr() ? "French" : "English";
                try {
                    int code = DiscordNews.send(HTTP, target.link(), posts, target.from(), 1_000L, n -> {
                        // after every part, so a stop halfway never makes doubles
                        String upTo = n >= posts.size() ? version : DiscordNews.partly(version, n);
                        if (target.fr()) c.discordNewsPostedFr = upTo;
                        else c.discordNewsPosted = upTo;
                        SocialConfig.save();
                    });
                    if (code / 100 != 2) {
                        SocialStore.LOG.at(Level.WARNING).log("[SkyIslands] Discord refused the what's new post (" + which + ", answer " + code + "). Check "
                                + (target.fr() ? "discordNewsWebhookFr" : "discordNewsWebhook") + " in social.json. It's tried again at the next start.");
                        continue;
                    }
                    SocialStore.LOG.at(Level.INFO).log("[SkyIslands] What's new " + version + " posted to Discord (" + which + ").");
                } catch (Exception e) {
                    // no address in the log: the message of an exception can hold it
                    SocialStore.LOG.at(Level.WARNING).log("[SkyIslands] The what's new post to Discord failed (" + which + ", " + e.getClass().getSimpleName()
                            + "). It's tried again at the next start.");
                }
            }
        }, "SkyIslands-DiscordNews");
        t.setDaemon(true);
        t.start();
    }

    /** Pull #22: the feature list on Discord, edited in place when this version's texts differ from what's there. */
    private static void syncFeatures(Path dir) {
        try (InputStream in = SocialService.class.getResourceAsStream(FeaturePosts.RESOURCE)) {
            if (in == null) return;
            new FeaturePosts(dir.resolve(FeaturePosts.LINK_FILE), line -> SocialStore.LOG.at(Level.INFO).log("[SkyIslands] " + line))
                    .syncInBackground(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (Exception e) {
            SocialStore.LOG.at(Level.WARNING).withCause(e).log("[SkyIslands] Could not read discord-features.json from the plugin jar.");
        }
    }

    /** Title and lines as messages of at most 1,900 characters (Discord stops at 2,000). */
    static List<String> newsPosts(String title, List<String> lines) {
        List<String> out = new ArrayList<>();
        StringBuilder sb = new StringBuilder(title);
        for (String l : lines) {
            if (sb.length() + l.length() + 3 > 1_900) {
                out.add(sb.toString());
                sb.setLength(0);
            }
            sb.append(sb.isEmpty() ? "" : "\n").append("- ").append(l);
        }
        if (!sb.isEmpty()) out.add(sb.toString());
        return out;
    }

    @Nullable
    static IslandService service() {
        return service;
    }
}
