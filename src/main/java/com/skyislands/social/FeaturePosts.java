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
 * Pull #22: keeps the player features on Discord (channel features-and-commands) the same as the ones in the mod.
 *
 * <p>The texts are in the jar, discord-features.json, English and French, one post per category. When the server starts,
 * each category that differs from what was posted last is edited in place; one that was never posted is posted once and
 * its message number is kept. So nothing is posted twice, and a start without changes sends nothing at all.
 *
 * <p>The channel's webhook link is a secret (anyone who has it can write there). It's read from discord-features-link.json
 * in the plugin folder, never from the jar, and never written to the log. A webhook can only edit its own posts: posts
 * made by the Discord setup file's bot have to be removed when the link is put in.
 *
 * <p>Plain Java on purpose (no server classes), so it can be tested against a pretend Discord.
 */
final class FeaturePosts {

    static final String RESOURCE = "/discord-features.json";
    static final String LINK_FILE = "discord-features-link.json";
    static final Pattern WEBHOOK = Pattern.compile(
            "https://(?:(?:ptb|canary)\\.)?discord(?:app)?\\.com/api/(?:v\\d+/)?webhooks/\\d+/[A-Za-z0-9_-]+");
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

    /** Category id -> the message to send, in the file's order. Lines marked "off" are left out, "soon" ones say so. */
    static Map<String, JsonObject> messages(JsonObject features) {
        Map<String, JsonObject> out = new LinkedHashMap<>();
        for (JsonElement ce : features.getAsJsonArray("categories")) {
            JsonObject c = ce.getAsJsonObject();
            JsonArray embeds = new JsonArray();
            for (String lang : new String[]{"en", "fr"}) {
                StringBuilder sb = new StringBuilder();
                for (JsonElement le : c.getAsJsonArray("lines")) {
                    JsonObject l = le.getAsJsonObject();
                    String state = l.has("state") ? l.get("state").getAsString() : "ok";
                    if (state.equals("off")) continue;
                    JsonObject t = l.getAsJsonObject(lang);
                    if (sb.length() > 0) sb.append('\n');
                    sb.append("**").append(t.get("name").getAsString());
                    if (state.equals("soon")) sb.append(" (").append(features.getAsJsonObject("soon").get(lang).getAsString()).append(')');
                    sb.append(":** ").append(t.get("text").getAsString());
                }
                if (sb.length() == 0) continue;
                JsonObject e = new JsonObject();
                e.addProperty("title", c.getAsJsonObject(lang).get("title").getAsString());
                e.addProperty("description", sb.toString());
                e.addProperty("color", c.get("color").getAsInt());
                embeds.add(e);
            }
            if (embeds.isEmpty()) continue;   // every line is off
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

    /** Sends what changed. Returns how many posts were made or edited. */
    int sync(String featuresJson) throws Exception {
        JsonObject state = readState();
        String link = state.has("webhook") && state.get("webhook").isJsonPrimitive() ? state.get("webhook").getAsString().strip() : "";
        if (link.isEmpty()) return 0;
        if (!allowed.matcher(link).matches()) {
            log.accept("The link in " + LINK_FILE + " isn't a Discord webhook link, so the feature list on Discord isn't updated.");
            return 0;
        }
        JsonObject posts = state.has("posts") && state.get("posts").isJsonObject() ? state.getAsJsonObject("posts") : new JsonObject();
        state.add("posts", posts);
        int posted = 0, edited = 0;
        for (Map.Entry<String, JsonObject> m : messages(JsonParser.parseString(featuresJson).getAsJsonObject()).entrySet()) {
            String body = m.getValue().toString();
            String hash = hash(body);
            JsonObject known = posts.has(m.getKey()) && posts.get(m.getKey()).isJsonObject() ? posts.getAsJsonObject(m.getKey()) : null;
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
                log.accept("Discord refused the feature list (answer " + r.statusCode() + "). Check the link in " + LINK_FILE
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
            posts.add(m.getKey(), now);
            write(state);   // after every post: a stop halfway never makes doubles
        }
        if (posted + edited > 0) log.accept("The feature list on Discord is up to date: " + posted + " new, " + edited + " changed.");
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

    private static long retryMs(String body) {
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
        if (!Files.exists(file)) {
            JsonObject o = new JsonObject();
            o.addProperty("about", "Paste the webhook link of the Discord channel features-and-commands between the quotes of webhook. "
                    + "It's a secret: never share it. The mod fills in posts by itself.");
            o.addProperty("webhook", "");
            o.add("posts", new JsonObject());
            write(o);
            return o;
        }
        return JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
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
