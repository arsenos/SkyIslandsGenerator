package com.skyislands.social;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Pull #22: keeps the player features on Discord the same as the ones in the mod. There are two channels, one English and
 * one French, each with one post per category in its own language.
 *
 * <p>The texts are in the jar, discord-features.json. When the server starts, each post that differs from what was posted
 * last is edited in place; one that was never posted is posted once and its message number is kept. So nothing is posted
 * twice, a change in one language only touches that post, and a start without changes sends nothing at all.
 *
 * <p>The channels' webhook links are secret (anyone who has one can write there). They're read from
 * discord-features-link.json in the plugin folder, never from the jar, and never written to the log. A channel without a
 * link is skipped. A webhook can only edit its own posts: posts made by the Discord setup file's bot have to be removed
 * when the links are put in.
 *
 * <p>Plain Java on purpose (no server classes), so it can be tested against a pretend Discord.
 */
final class FeaturePosts {

    static final String RESOURCE = "/discord-features.json";
    static final String LINK_FILE = "discord-features-link.json";
    static final Pattern WEBHOOK = Pattern.compile(
            "https://(?:(?:ptb|canary)\\.)?discord(?:app)?\\.com/api/(?:v\\d+/)?webhooks/\\d+/[A-Za-z0-9_-]+");
    static final String[] LANGS = {"en", "fr"};
    private static final int MAX_TRIES = 5;
    /** Not SocialStore's: that class needs the server's logger. */
    private static final com.google.gson.Gson PRETTY = new com.google.gson.GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final Path file;
    private final Consumer<String> log;
    private final Pattern allowed;
    private final long pauseMs;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

    FeaturePosts(Path linkFile, Consumer<String> log) {
        this(linkFile, log, WEBHOOK, 1_000L);
    }

    /** For tests: another address pattern and pause. */
    FeaturePosts(Path linkFile, Consumer<String> log, Pattern allowed, long pauseMs) {
        this.file = linkFile;
        this.log = log;
        this.allowed = allowed;
        this.pauseMs = pauseMs;
    }

    /** Category id -> the message to send in one language, in the file's order. "off" lines are left out, "soon" ones say so. */
    static Map<String, JsonObject> messages(JsonObject features, String lang) {
        Map<String, JsonObject> out = new LinkedHashMap<>();
        for (JsonElement ce : features.getAsJsonArray("categories")) {
            JsonObject c = ce.getAsJsonObject();
            StringBuilder sb = new StringBuilder();
            for (JsonElement le : c.getAsJsonArray("lines")) {
                JsonObject l = le.getAsJsonObject();
                String state = l.has("state") ? l.get("state").getAsString() : "ok";
                if (state.equals("off")) continue;
                JsonObject t = l.getAsJsonObject(lang);
                // the look Sam chose: emoji and name, the text below, an empty line before the next feature
                if (sb.length() > 0) sb.append("\n\n");
                sb.append(l.get("icon").getAsString()).append(" **").append(t.get("name").getAsString()).append("**");
                if (state.equals("soon")) sb.append("  \u00B7  *").append(features.getAsJsonObject("soon").get(lang).getAsString()).append('*');
                sb.append('\n').append(Lang.FR.equals(lang) ? com.skyislands.command.FrenchCommands.in(t.get("text").getAsString()) : t.get("text").getAsString());
            }
            if (sb.length() == 0) continue;   // every line is off
            JsonObject e = new JsonObject();
            e.addProperty("title", c.getAsJsonObject(lang).get("title").getAsString());
            e.addProperty("description", sb.toString());
            e.addProperty("color", c.get("color").getAsInt());
            JsonArray embeds = new JsonArray();
            embeds.add(e);
            JsonObject body = new JsonObject();
            body.add("embeds", embeds);
            JsonObject mentions = new JsonObject();
            mentions.add("parse", new JsonArray());
            body.add("allowed_mentions", mentions);
            out.put(c.get("id").getAsString(), body);
        }
        return out;
    }

    /** Runs {@link #sync} on its own thread, so a slow Discord never holds up the server. */
    void syncInBackground(String featuresJson) {
        Thread t = new Thread(() -> {
            try {
                sync(featuresJson);
            } catch (Exception e) {
                // only the kind of error: its message can hold the secret link
                log.accept("The feature list on Discord could not be updated (" + e.getClass().getSimpleName() + "). It's tried again at the next start.");
            }
        }, "SkyIslands-DiscordFeatures");
        t.setDaemon(true);
        t.start();
    }

    /** Sends what changed, each language to its own channel. Returns how many posts were made or edited. */
    int sync(String featuresJson) throws Exception {
        JsonObject state = readState();
        JsonObject features = JsonParser.parseString(featuresJson).getAsJsonObject();
        JsonObject posts = state.has("posts") && state.get("posts").isJsonObject() ? state.getAsJsonObject("posts") : new JsonObject();
        state.add("posts", posts);
        int sent = 0;
        for (String lang : LANGS) {
            try {
                sent += sync(state, posts, features, lang);
            } catch (InterruptedException e) {
                throw e;
            } catch (Exception e) {
                // one channel never holds up the other; only the kind of error: its message can hold the secret link
                log.accept("The feature list on Discord (" + lang + ") could not be updated (" + e.getClass().getSimpleName() + "). It's tried again at the next start.");
            }
        }
        return sent;
    }

    private int sync(JsonObject state, JsonObject posts, JsonObject features, String lang) throws Exception {
        String setting = "webhook_" + lang;
        String link = state.has(setting) && state.get(setting).isJsonPrimitive() ? state.get(setting).getAsString().strip() : "";
        if (link.isEmpty()) return 0;
        if (!allowed.matcher(link).matches()) {
            log.accept(setting + " in " + LINK_FILE + " isn't a Discord webhook link, so the feature list in that language isn't updated on Discord.");
            return 0;
        }
        int posted = 0, edited = 0;
        for (Map.Entry<String, JsonObject> m : messages(features, lang).entrySet()) {
            String key = lang + "." + m.getKey();
            String body = m.getValue().toString();
            String hash = hash(body);
            JsonObject known = posts.has(key) && posts.get(key).isJsonObject() ? posts.getAsJsonObject(key) : null;
            String id = known == null || !known.has("message") ? "" : known.get("message").getAsString();
            if (!id.matches("\\d*")) id = "";
            if (!id.isEmpty() && known.has("hash") && hash.equals(known.get("hash").getAsString())) continue;
            if (posted + edited > 0) Thread.sleep(pauseMs);
            HttpResponse<String> r = null;
            boolean fresh = id.isEmpty();
            if (!fresh) {
                r = send(link + "/messages/" + id, "PATCH", body);
                // someone deleted that post: put it back as a new one (10008 = unknown message; anything else is the link)
                if (r.statusCode() == 404 && code(r.body()) == 10008) fresh = true;
            }
            if (fresh) r = send(link + "?wait=true", "POST", body);
            if (r.statusCode() / 100 != 2) {
                log.accept("Discord refused the feature list (" + lang + ", answer " + r.statusCode() + "). Check " + setting + " in " + LINK_FILE
                        + ". It's tried again at the next start.");
                break;
            }
            if (fresh) {
                id = JsonParser.parseString(r.body()).getAsJsonObject().get("id").getAsString();
                posted++;
            } else {
                edited++;
            }
            JsonObject now = new JsonObject();
            now.addProperty("message", id);
            now.addProperty("hash", hash);
            posts.add(key, now);
            write(state);   // after every post: a stop halfway never makes doubles
        }
        if (posted + edited > 0) log.accept("The feature list on Discord (" + lang + ") is up to date: " + posted + " new, " + edited + " changed.");
        return posted + edited;
    }

    /** One request; waits and tries again when Discord says "too fast" or has a bad moment. */
    private HttpResponse<String> send(String url, String method, String body) throws Exception {
        HttpResponse<String> r = null;
        for (int i = 0; i < MAX_TRIES; i++) {
            r = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15))
                            .header("Content-Type", "application/json")
                            .method(method, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8)).build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            // a new post isn't sent again after a server error: it may have arrived, and that would make a double
            boolean again = r.statusCode() == 429 || r.statusCode() >= 500 && !method.equals("POST");
            if (!again) return r;
            Thread.sleep(Math.max(pauseMs, retryMs(r.body())));
        }
        return r;
    }

    static long retryMs(String body) {
        try {
            double s = JsonParser.parseString(body).getAsJsonObject().get("retry_after").getAsDouble();
            return (long) (Math.clamp(s, 0.0, 60.0) * 1000) + 100;
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private static int code(String body) {
        try {
            return JsonParser.parseString(body).getAsJsonObject().get("code").getAsInt();
        } catch (RuntimeException e) {
            return -1;
        }
    }

    private JsonObject readState() throws Exception {
        if (Files.exists(file)) {
            JsonObject good = readOrNull();
            if (good != null) return good;
            // Damaged (for example zeros left by a crash while it was written): keep it aside, start again with no links,
            // so nothing is posted twice. Paste the links again; the old posts are still in the .damaged file.
            Path aside = file.resolveSibling(file.getFileName() + ".damaged");
            Files.move(file, aside, StandardCopyOption.REPLACE_EXISTING);
            log.accept("The feature list's state file can't be read, so it was moved to " + aside.getFileName()
                    + ". Paste the webhook links again in " + file.getFileName() + ".");
        }
        JsonObject o = new JsonObject();
        o.addProperty("about", "Paste the webhook link of the English features channel between the quotes of webhook_en, and the French "
                + "channel's between those of webhook_fr. They're secret: never share them. The mod fills in posts by itself.");
        for (String lang : LANGS) o.addProperty("webhook_" + lang, "");
        o.add("posts", new JsonObject());
        write(o);
        return o;
    }

    /** The saved state, or null when the file is not a JSON object (empty, zeros, cut in the middle). */
    private JsonObject readOrNull() {
        try {
            JsonElement root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            return root != null && root.isJsonObject() ? root.getAsJsonObject() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private void write(JsonObject state) throws Exception {
        Files.createDirectories(file.toAbsolutePath().getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, PRETTY.toJson(state), StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    private static String hash(String s) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
    }
}
