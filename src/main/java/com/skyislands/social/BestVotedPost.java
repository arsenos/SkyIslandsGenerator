package com.skyislands.social;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayOutputStream;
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
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Pull #39: one post per language on Discord with the three best voted islands of the week and their pictures. It's edited in place, and
 * only when something changed. The secret webhook links are in discord-best-voted-link.json; a language without a link is skipped.
 * Plain Java like {@link FeaturePosts}, so BestVotedTest runs it against a pretend Discord.
 */
final class BestVotedPost {

    static final String LINK_FILE = "discord-best-voted-link.json";
    private static final Gson PRETTY = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final int[] COLORS = {0xD9A441, 0x4FD1D9, 0x7A4FE0};

    /** {@code picture}: a PNG or null. */
    record Place(String islandEn, String islandFr, String owner, int votes, byte[] picture) {
    }

    private final Path file;
    private final Consumer<String> log;
    private final Pattern allowed;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

    BestVotedPost(Path file, Consumer<String> log, Pattern allowed) {
        this.file = file;
        this.log = log;
        this.allowed = allowed;
    }

    /** Discord's own formatting signs in a name stay plain signs. */
    static String plain(String s) {
        return s.replaceAll("([\\\\*_~`|>\\[\\]()#@:<])", "\\\\$1");
    }

    static JsonObject message(String lang, List<Place> best, String theme) {
        boolean fr = Lang.FR.equals(lang);
        JsonArray embeds = new JsonArray(), files = new JsonArray();
        String[] medals = {"\uD83E\uDD47", "\uD83E\uDD48", "\uD83E\uDD49"};
        for (int i = 0; i < Math.min(3, best.size()); i++) {
            Place p = best.get(i);
            JsonObject e = new JsonObject();
            e.addProperty("title", medals[i] + " " + plain(fr ? p.islandFr() : p.islandEn()));
            e.addProperty("description", (fr ? "\u00CEle de " : "Island of ") + plain(p.owner()) + "  \u00B7  **" + p.votes() + (p.votes() == 1 ? " vote**" : " votes**"));
            e.addProperty("color", COLORS[i]);
            if (p.picture() != null) {
                JsonObject image = new JsonObject();
                image.addProperty("url", "attachment://island-" + (i + 1) + ".png");
                e.add("image", image);
                JsonObject a = new JsonObject();
                a.addProperty("id", i);
                a.addProperty("filename", "island-" + (i + 1) + ".png");
                files.add(a);
            }
            embeds.add(e);
        }
        JsonObject body = new JsonObject();
        body.addProperty("content", (fr ? "## Les \u00EEles les mieux vot\u00E9es de la semaine\nTh\u00E8me : " : "## This week's best voted islands\nTheme: ") + plain(theme)
                + (best.isEmpty() ? fr ? "\nAucun vote pour l'instant. Vote dans le jeu !" : "\nNo votes yet. Vote in the game!" : ""));
        body.add("embeds", embeds);
        body.add("attachments", files);   // an edit drops the pictures of before
        JsonObject mentions = new JsonObject();
        mentions.add("parse", new JsonArray());
        body.add("allowed_mentions", mentions);
        return body;
    }

    /** Returns how many posts were made or edited. Waits for the internet: never on a world thread. */
    int sync(List<Place> best, String themeEn, String themeFr) throws Exception {
        JsonObject state = read();
        int sent = 0;
        for (String lang : FeaturePosts.LANGS) {
            String link = text(state, "webhook_" + lang).strip();
            if (link.isEmpty()) continue;
            if (!allowed.matcher(link).matches()) {
                log.accept("webhook_" + lang + " in " + LINK_FILE + " isn't a Discord webhook link.");
                continue;
            }
            try {
                JsonObject body = message(lang, best, Lang.FR.equals(lang) ? themeFr : themeEn);
                String hash = hash(body.toString(), best);
                String id = text(state, "message_" + lang);
                if (!id.isEmpty() && hash.equals(text(state, "hash_" + lang))) continue;
                HttpResponse<String> r = null;
                boolean fresh = !id.matches("\\d+");
                if (!fresh) {
                    r = send(link + "/messages/" + id, "PATCH", body, best);
                    if (r.statusCode() == 404 && r.body().contains("10008")) fresh = true;   // somebody deleted the post
                }
                if (fresh) r = send(link + "?wait=true", "POST", body, best);
                if (r.statusCode() / 100 != 2) {
                    log.accept("Discord refused the best voted islands (" + lang + ", answer " + r.statusCode() + ").");
                    continue;
                }
                if (fresh) state.addProperty("message_" + lang, JsonParser.parseString(r.body()).getAsJsonObject().get("id").getAsString());
                state.addProperty("hash_" + lang, hash);
                write(state);
                sent++;
            } catch (InterruptedException e) {
                throw e;
            } catch (Exception e) {   // only its kind: the message can hold the secret link
                log.accept("The best voted islands could not go to Discord (" + lang + ", " + e.getClass().getSimpleName() + ").");
            }
        }
        return sent;
    }

    private HttpResponse<String> send(String url, String method, JsonObject body, List<Place> best) throws Exception {
        String edge = "SkyIslands" + Long.toHexString(System.nanoTime());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        part(out, edge, "name=\"payload_json\"", "application/json", body.toString().getBytes(StandardCharsets.UTF_8));
        for (int i = 0; i < Math.min(3, best.size()); i++) {
            if (best.get(i).picture() != null) part(out, edge, "name=\"files[" + i + "]\"; filename=\"island-" + (i + 1) + ".png\"", "image/png", best.get(i).picture());
        }
        out.write(("--" + edge + "--\r\n").getBytes(StandardCharsets.US_ASCII));
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30)).header("Content-Type", "multipart/form-data; boundary=" + edge)
                .method(method, HttpRequest.BodyPublishers.ofByteArray(out.toByteArray())).build();
        HttpResponse<String> r = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (r.statusCode() != 429) return r;
        Thread.sleep(Math.max(1_000, FeaturePosts.retryMs(r.body())));
        return http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static void part(ByteArrayOutputStream out, String edge, String name, String type, byte[] bytes) throws java.io.IOException {
        out.write(("--" + edge + "\r\nContent-Disposition: form-data; " + name + "\r\nContent-Type: " + type + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        out.write(bytes);
        out.write("\r\n".getBytes(StandardCharsets.US_ASCII));
    }

    private static String hash(String body, List<Place> best) throws Exception {
        MessageDigest d = MessageDigest.getInstance("SHA-256");
        d.update(body.getBytes(StandardCharsets.UTF_8));
        for (Place p : best) if (p.picture() != null) d.update(p.picture());
        return HexFormat.of().formatHex(d.digest());
    }

    private static String text(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || !e.isJsonPrimitive() ? "" : e.getAsString();
    }

    private JsonObject read() throws Exception {
        if (Files.exists(file)) {
            try {
                return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            } catch (RuntimeException e) {
                throw new java.io.IOException(LINK_FILE + " can't be read");   // never written over: the links are in it
            }
        }
        JsonObject o = new JsonObject();
        o.addProperty("about", "Paste the webhook link of the English best voted channel between the quotes of webhook_en, and the French channel's "
                + "between those of webhook_fr. They're secret: never share them. The mod keeps one post in each up to date.");
        for (String lang : FeaturePosts.LANGS) o.addProperty("webhook_" + lang, "");
        write(o);
        return o;
    }

    private void write(JsonObject state) throws Exception {
        Files.createDirectories(file.toAbsolutePath().getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, PRETTY.toJson(state), StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
    }
}
