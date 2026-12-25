package com.skyislands.cards;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Iterator;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pull #22: loads the picture of an Island Card from a Discord link. Players type this link, so it's checked hard: only
 * Discord's own picture addresses, over https, no redirects, a PNG or JPG of at most 8 MB, and it's drawn again to a small
 * PNG, so nothing of the original file is kept or passed on. Discord's links stop working after a while, that's why the
 * mod keeps its own copy.
 *
 * <p>Plain Java on purpose (no server classes). {@link #load} waits for the internet: never call it on a world thread.
 */
public final class DiscordPicture {

    static final Set<String> HOSTS = Set.of("cdn.discordapp.com", "media.discordapp.net");
    static final int MAX_BYTES = 8 * 1024 * 1024;
    static final int MAX_SIDE = 6000;
    /** /attachments/channel/message/file */
    private static final Pattern PATH = Pattern.compile("/attachments/(\\d{15,21})/(\\d{15,21})/([A-Za-z0-9._%-]{1,200})");

    /** Either the picture, or the reason in English. {@code from}: the link without its secret part, for staff. */
    public record Result(BufferedImage image, String from, String problem) {
        static Result no(String why) {
            return new Result(null, "", why);
        }
    }

    private static final String WRONG_LINK = "That isn't a Discord picture link. Post your picture on Discord, right click it and pick Copy Link.";
    private static final String GONE = "Discord doesn't have that picture any more. Copy its link again.";

    /** One client, no redirects: Discord's picture addresses answer directly. */
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    private DiscordPicture() {
    }

    /** The link as a safe address, or null when it isn't one of Discord's picture links (or not from {@code channelId}). */
    static URI check(String link, String channelId) {
        if (link == null || link.length() > 600) return null;
        URI u;
        try {
            u = new URI(link.strip());
        } catch (java.net.URISyntaxException e) {
            return null;
        }
        if (!"https".equalsIgnoreCase(u.getScheme()) || u.getHost() == null || u.getRawUserInfo() != null || u.getPort() != -1
                || u.getRawFragment() != null || !HOSTS.contains(u.getHost().toLowerCase(Locale.ROOT))) return null;
        Matcher m = PATH.matcher(u.getRawPath() == null ? "" : u.getRawPath());
        if (!m.matches()) return null;
        if (channelId != null && !channelId.isBlank() && !channelId.strip().equals(m.group(1))) return null;
        return u;
    }

    /** {@code channelId}: only pictures from this Discord channel; empty = any. */
    public static Result load(String link, String channelId) {
        URI u = check(link, "");
        if (u == null) return Result.no(WRONG_LINK);
        if (check(link, channelId) == null) return Result.no("Post your picture in the pictures channel of our Discord, then copy its link from there.");
        return fetch(u, "https://" + u.getHost().toLowerCase(Locale.ROOT) + u.getRawPath());
    }

    /** The part after the link check, on its own so tests can point it at a pretend Discord. */
    static Result fetch(URI u, String from) {
        byte[] bytes;
        try {
            HttpResponse<InputStream> r = HTTP.send(HttpRequest.newBuilder(u).timeout(Duration.ofSeconds(15)).GET().build(),
                    HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream in = r.body()) {
                if (r.statusCode() == 403 || r.statusCode() == 404 || r.statusCode() == 410) return Result.no(GONE);
                if (r.statusCode() != 200) return Result.no("Discord didn't answer. Try again in a minute.");
                bytes = readAtMost(in, MAX_BYTES + 1, System.nanoTime() + Duration.ofSeconds(30).toNanos());
            }
            if (bytes == null) return Result.no("Discord didn't answer. Try again in a minute.");
            if (bytes.length > MAX_BYTES) return Result.no("That picture is too big. It can be 8 MB at most.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Result.no("Discord didn't answer. Try again in a minute.");
        } catch (Exception e) {
            return Result.no("Discord didn't answer. Try again in a minute.");
        }
        BufferedImage img = decode(bytes);
        if (img == null) return Result.no("That file isn't a PNG or JPG picture the server can read.");
        return new Result(IslandViews.fit(img, IslandViews.WIDTH, IslandViews.HEIGHT), from, null);
    }

    /** Null when it takes too long. */
    private static byte[] readAtMost(InputStream in, int max, long deadline) throws java.io.IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while (out.size() < max && (n = in.read(buf, 0, Math.min(buf.length, max - out.size()))) > 0) {
            out.write(buf, 0, n);
            if (System.nanoTime() > deadline) return null;
        }
        return out.toByteArray();
    }

    /** Looks at the kind and the size before opening it: a small file can hold a picture that fills the memory. */
    static BufferedImage decode(byte[] b) {
        boolean png = b.length > 8 && (b[0] & 255) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
        boolean jpg = b.length > 3 && (b[0] & 255) == 0xFF && (b[1] & 255) == 0xD8 && (b[2] & 255) == 0xFF;
        if (!png && !jpg) return null;
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(b))) {
            Iterator<ImageReader> it = ImageIO.getImageReadersByFormatName(png ? "png" : "jpeg");
            if (in == null || !it.hasNext()) return null;
            ImageReader r = it.next();
            try {
                r.setInput(in, true, true);
                int w = r.getWidth(0), h = r.getHeight(0);
                if (w < 1 || h < 1 || w > MAX_SIDE || h > MAX_SIDE) return null;
                // big ones are read with rows and columns left out: the result is small anyway
                int step = Math.max(1, Math.min(w / (2 * IslandViews.WIDTH), h / (2 * IslandViews.HEIGHT)));
                var p = r.getDefaultReadParam();
                p.setSourceSubsampling(step, step, 0, 0);
                return r.read(0, p);
            } finally {
                r.dispose();
            }
        } catch (Exception | OutOfMemoryError e) {
            return null;
        }
    }
}
