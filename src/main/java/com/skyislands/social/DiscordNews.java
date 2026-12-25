package com.skyislands.social;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * Pull #22: which channel gets which language of a new version's "what's new", and sending it. Every Discord channel
 * exists twice, one per language, and a channel never gets both. Without a link for a language nothing is posted in it.
 *
 * <p>Plain Java on purpose (no server classes), so it can be tested outside the game.
 */
final class DiscordNews {

    private static final int MAX_TRIES = 5;

    /** One channel to post to: its link, whether it's the French one, and how many messages it already got. */
    record Target(String link, boolean fr, int from) {
    }

    private DiscordNews() {
    }

    /** What still has to be posted for {@code version}. {@code postedEn}, {@code postedFr}: see {@link #partly}. */
    static List<Target> plan(String linkEn, String linkFr, String postedEn, String postedFr, String version) {
        List<Target> out = new ArrayList<>();
        if (version.isEmpty()) return out;
        if (usable(linkEn) && !version.equals(postedEn)) out.add(new Target(linkEn, false, from(postedEn, version)));
        if (usable(linkFr) && !version.equals(postedFr)) out.add(new Target(linkFr, true, from(postedFr, version)));
        return out;
    }

    static boolean usable(String link) {
        return link != null && link.startsWith("https://");
    }

    /** What's remembered when only the first {@code parts} messages went out ("0.14.0+2"); the whole news is "0.14.0". */
    static String partly(String version, int parts) {
        return version + "+" + parts;
    }

    private static int from(String posted, String version) {
        if (posted == null || !posted.startsWith(version + "+")) return 0;
        try {
            return Math.max(0, Integer.parseInt(posted.substring(version.length() + 1)));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * Sends the messages in order, from number {@code from} on. {@code done} hears how many are out after each one, so a
     * later try goes on from there and never posts one twice. Waits when Discord says "too fast".
     *
     * @return the first answer that isn't OK, else the last one
     */
    static int send(HttpClient http, String url, List<String> posts, int from, long pauseMs, IntConsumer done) throws Exception {
        int code = 200;
        for (int i = from; i < posts.size(); i++) {
            for (int t = 0; t < MAX_TRIES; t++) {
                HttpResponse<String> r = http.send(request(url, posts.get(i), 10), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                code = r.statusCode();
                if (code != 429) break;
                Thread.sleep(Math.max(pauseMs, FeaturePosts.retryMs(r.body())));
            }
            if (code / 100 != 2) return code;
            done.accept(i + 1);
            Thread.sleep(pauseMs);   // keeps the parts in order, well under Discord's limit
        }
        return code;
    }

    /** A plain message to a webhook. */
    static HttpRequest request(String url, String text, int seconds) {
        JsonObject body = new JsonObject();
        body.addProperty("content", text);
        body.add("allowed_mentions", JsonParser.parseString("{\"parse\":[]}"));
        return HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(seconds))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8)).build();
    }
}
