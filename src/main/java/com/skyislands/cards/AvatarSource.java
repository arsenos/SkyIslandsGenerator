package com.skyislands.cards;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.UUID;

/**
 * Pull #22: gets the picture of a player's avatar from Crafthead (crafthead.net), a public service that draws Hytale
 * skins. Only the player's Hytale id (UUID) is sent, nothing else. Crafthead keeps a picture for up to a day.
 *
 * <p>Plain Java on purpose (no server classes), so it can be tested outside the game. {@link #fetch} waits for the
 * internet: never call it on a world thread.
 */
final class AvatarSource {

    static final String SERVICE = "https://crafthead.net/hytale/bust/";
    static final int MAX_BYTES = 1024 * 1024;
    /** The saved picture is this many pixels wide and high. */
    static final int SIZE = 128;
    /** Head and upper torso: this part of the height, from the top (Sam's wish: zoomed in, no full torso). */
    private static final double PART = 208 / 256.0;

    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    private AvatarSource() {
    }

    static URI address(String service, UUID player) {
        return URI.create(service + player + "/256");
    }

    /** What came back: the picture, or why there is none. {@code unknown}: the service answered, but has no look for this player. */
    record Answer(BufferedImage picture, boolean unknown, String why) {
        private static Answer no(String why) {
            return new Answer(null, false, why);
        }
    }

    /** The picture, cut and made small; null when there is none for this player or the service doesn't answer well. */
    static BufferedImage fetch(URI address) {
        return ask(address).picture();
    }

    static Answer ask(URI address) {
        try {
            HttpResponse<InputStream> r = HTTP.send(HttpRequest.newBuilder(address).timeout(Duration.ofSeconds(15)).GET().build(),
                    HttpResponse.BodyHandlers.ofInputStream());
            byte[] bytes;
            try (InputStream in = r.body()) {
                if (r.statusCode() != 200) return new Answer(null, r.statusCode() == 404, "answer code " + r.statusCode());
                // a player it doesn't know gets a picture of a letter: that isn't an avatar
                if (!"true".equalsIgnoreCase(r.headers().firstValue("X-Crafthead-Has-Skin").orElse(""))) return new Answer(null, true, "it has no look for this player");
                if (r.headers().firstValue("X-Crafthead-Renderer").orElse("").toLowerCase(Locale.ROOT).contains("fallback")) return new Answer(null, true, "it only has a stand-in for this player");
                bytes = DiscordPicture.readAtMost(in, MAX_BYTES + 1, System.nanoTime() + Duration.ofSeconds(20).toNanos());
            }
            if (bytes == null || bytes.length > MAX_BYTES) return Answer.no("the picture is too big or came too slowly");
            BufferedImage img = DiscordPicture.decode(bytes);
            return img == null || empty(img) ? Answer.no("the picture can't be read or is empty") : new Answer(upperTorso(img), false, "");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Answer.no("stopped");
        } catch (Exception e) {
            return Answer.no("no answer: " + e.getClass().getSimpleName());
        }
    }

    /** Cuts the head and the upper torso out of the picture and makes it {@link #SIZE} pixels. */
    static BufferedImage upperTorso(BufferedImage in) {
        int side = Math.max(1, Math.min(in.getWidth(), (int) Math.round(in.getHeight() * PART)));
        int x = (in.getWidth() - side) / 2;
        BufferedImage out = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(in, 0, 0, SIZE, SIZE, x, 0, x + side, side, null);
        g.dispose();
        return out;
    }

    /** True for a picture with nothing on it. */
    private static boolean empty(BufferedImage img) {
        for (int y = 0; y < img.getHeight(); y += 4) {
            for (int x = 0; x < img.getWidth(); x += 4) if (img.getRGB(x, y) >>> 24 > 32) return false;
        }
        return true;
    }
}
