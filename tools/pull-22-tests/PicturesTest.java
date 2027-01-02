package com.skyislands.cards;

import com.sun.net.httpserver.HttpServer;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pull #22, last session: avatar pictures (a pretend picture service, saving, never losing one), the queue of pictures to
 * a player's game, texts that fit, and the card layouts against their border pictures. No server needed.
 */
public class PicturesTest {

    private static int failures;

    static void check(String name, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + name);
        if (!ok) failures++;
    }

    static BufferedImage person(Color c) {
        BufferedImage i = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = i.createGraphics();
        g.setColor(c);
        g.fillRect(60, 10, 136, 246);
        g.setColor(Color.MAGENTA);
        g.fillRect(0, 215, 256, 41);   // the lower torso: must be cut off
        g.dispose();
        return i;
    }

    public static void main(String[] args) throws Exception {
        source();
        saving();
        queue();
        texts();
        layouts();
        staff();
        System.out.println(failures == 0 ? "ok   all" : "FAIL " + failures);
        System.exit(failures == 0 ? 0 : 1);
    }

    static void source() throws Exception {
        HttpServer h = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        List<String> asked = new ArrayList<>();
        byte[] good = AvatarPictures.png(person(Color.GREEN)), nothing = AvatarPictures.png(new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB));
        h.createContext("/", x -> {
            String path = x.getRequestURI().toString();
            asked.add(path + " " + x.getRequestHeaders().keySet());
            String kind = path.split("/")[1];
            if (!kind.equals("noskin")) x.getResponseHeaders().add("X-Crafthead-Has-Skin", "true");
            x.getResponseHeaders().add("X-Crafthead-Renderer", kind.equals("letter") ? "text-avatar-fallback" : "hytale-3d");
            byte[] out = switch (kind) {
                case "empty" -> nothing;
                case "text" -> "hello".getBytes();
                case "big" -> Arrays.copyOf(good, AvatarSource.MAX_BYTES + 10);
                default -> good;
            };
            x.sendResponseHeaders(kind.equals("down") ? 503 : 200, out.length);
            try (var o = x.getResponseBody()) {
                o.write(out);
            } catch (java.io.IOException ignored) {
                // the reader stopped early
            }
        });
        h.start();
        String base = "http://127.0.0.1:" + h.getAddress().getPort() + "/";
        UUID id = UUID.randomUUID();
        BufferedImage img = AvatarSource.fetch(AvatarSource.address(base + "ok/", id));
        check("a good picture is taken and made 128 x 128", img != null && img.getWidth() == 128 && img.getHeight() == 128);
        boolean lower = false;
        for (int y = 0; img != null && y < 128; y++) if ((img.getRGB(64, y) & 0xFF00FF) == 0xFF00FF) lower = true;
        check("zoomed in: the lower torso is cut off", img != null && !lower);
        check("only the player's id is in the address", asked.get(0).startsWith("/ok/" + id + "/256 "));
        for (String bad : new String[]{"noskin", "letter", "empty", "text", "big", "down"}) {
            check("no picture taken from: " + bad, AvatarSource.fetch(AvatarSource.address(base + bad + "/", id)) == null);
        }
        h.stop(0);
        check("service that isn't there: null, no error", AvatarSource.fetch(URI.create(base + "ok/" + id + "/256")) == null);
    }

    static String update(AvatarPictures a, UUID id, long now) throws Exception {
        CompletableFuture<String> f = new CompletableFuture<>();
        a.update(id, now, f::complete);
        return f.get(5, TimeUnit.SECONDS);
    }

    static boolean until(java.util.function.BooleanSupplier b) throws Exception {
        for (int i = 0; i < 200 && !b.getAsBoolean(); i++) Thread.sleep(10);
        return b.getAsBoolean();
    }

    /** Pull #27: the picture comes by itself, the next join tries again, and an open menu hears about it. */
    static void joining() throws Exception {
        Path d = Files.createTempDirectory("sky-avatars");
        AtomicInteger calls = new AtomicInteger(), told = new AtomicInteger();
        BufferedImage[] answer = {null};
        AvatarPictures a = new AvatarPictures(d, id -> {
            calls.incrementAndGet();
            return answer[0];
        }, 400);
        UUID p = UUID.randomUUID();
        java.util.Set<UUID> here = java.util.Set.of(p), empty = java.util.Set.of();
        a.online(here);
        a.whenSaved(p, told::incrementAndGet);
        check("join, service down: one try, no picture", until(() -> calls.get() == 1) && a.file(p) == null);
        a.online(empty);
        a.online(here);
        Thread.sleep(100);
        check("left and back at once: no extra try", calls.get() == 1);
        check("the planned second try comes", until(() -> calls.get() == 2) && a.file(p) == null && told.get() == 0);
        a.online(here);
        Thread.sleep(100);
        check("staying online: no more tries", calls.get() == 2);
        a.online(empty);
        answer[0] = person(Color.RED);
        a.online(here);
        check("the next join gets it", until(() -> a.file(p) != null) && calls.get() == 3);
        a.whenSaved(p, told::incrementAndGet);
        check("a menu that asks after it is there is told at once", until(() -> told.get() == 1));
        UUID q = UUID.randomUUID();
        a.whenSaved(q, told::incrementAndGet);
        a.online(java.util.Set.of(p, q));
        check("an open menu is told when the picture comes", until(() -> told.get() == 2) && a.file(q) != null);
        a.stop();
    }

    static void saving() throws Exception {
        Path d = Files.createTempDirectory("sky-avatars");
        AtomicInteger calls = new AtomicInteger();
        BufferedImage[] answer = {null};
        AvatarPictures a = new AvatarPictures(d, id -> {
            calls.incrementAndGet();
            if (answer[0] == null) throw new RuntimeException("down");
            return answer[0];
        }, 150);
        UUID p = UUID.randomUUID();
        a.seen(p);
        check("service down: one try", until(() -> calls.get() == 1) && a.file(p) == null);
        answer[0] = person(Color.RED);
        check("one retry later gets it", until(() -> a.file(p) != null) && calls.get() == 2);
        for (int i = 0; i < 5; i++) a.seen(p);
        Thread.sleep(200);
        check("a player with a picture isn't fetched again", calls.get() == 2);
        byte[] saved = Files.readAllBytes(a.file(p));
        long t = 10_000_000L;
        check("same picture: told so", update(a, p, t).startsWith("The picture is still the same."));
        check("again within 5 minutes: wait", update(a, p, t + 61_000).equals("You can update your picture again in 4 min."));
        answer[0] = null;
        check("service down: the answer says the card keeps its picture", update(a, p, t + 300_000).contains("keeps the picture it has"));
        check("... and the saved picture is untouched", Arrays.equals(saved, Files.readAllBytes(a.file(p))));
        answer[0] = person(Color.BLUE);
        check("a new look is saved", update(a, p, t + 700_000).equals("Your new picture is saved.") && !Arrays.equals(saved, Files.readAllBytes(a.file(p))));
        a.stop();
        joining();
        AvatarPictures b = new AvatarPictures(d, id -> null, 100);
        check("still there after a restart", b.file(p) != null);
        UUID q = UUID.randomUUID();
        b.unknown = id -> true;
        check("service answers, but doesn't know the player: said so", update(b, UUID.randomUUID(), t).startsWith("The picture service doesn't know your look yet"));
        b.unknown = id -> false;
        check("never had one, service down: no file", update(b, q, t).endsWith("Try again later.") && b.file(q) == null);
        b.stop();
        try (var files = Files.list(d)) {
            check("no half files left", files.allMatch(f -> f.toString().endsWith(".png")));
        }
    }

    static void queue() {
        PictureQueue q = new PictureQueue();
        List<String> ready = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            String n = "p" + i;
            q.add(new PictureQueue.Picture(n, new byte[1], 27_648), () -> ready.add(n));
        }
        q.add(new PictureQueue.Picture("p0", new byte[1], 27_648), () -> ready.add("p0 again"));
        check("the first batch goes at once", q.delay(50_000) == 0);
        var one = q.next(50_000);
        check("five sides and a face go together", PictureQueue.BATCH >= 6);
        check("not all at once", one.size() == PictureQueue.BATCH && ready.isEmpty());
        check("then a pause", q.delay(50_000) == PictureQueue.PAUSE_MS && q.delay(50_000 + PictureQueue.PAUSE_MS) == 0);
        q.arrived(one);
        check("told once it's there, everyone who asked", ready.equals(List.of("p0", "p0 again", "p1", "p2", "p3", "p4", "p5", "p6", "p7")));
        q.arrived(q.next(60_000));
        check("nothing waits any more", q.delay(60_000) == -1 && q.has("p9"));
        check("nobody waits, so nothing is in a hurry", !q.urgent());
        q.hurry();
        check("a hurry needs something to send", !q.urgent());
        q.add(new PictureQueue.Picture("now", new byte[1], 1), () -> { });
        q.hurry();
        check("a page about this very picture may go on", q.urgent());
        q.arrived(q.next(70_000));
        check("and the hurry is over then", !q.urgent());
        PictureQueue soon = new PictureQueue();
        soon.ahead(new PictureQueue.Picture("x", new byte[1], 1));
        check("sent ahead: nobody asked for it", !soon.asked());
        soon.add(new PictureQueue.Picture("x", new byte[1], 1), () -> { });
        check("now somebody does", soon.asked());
        for (int i = 0; i < 60; i++) soon.ahead(new PictureQueue.Picture("a" + i, new byte[1], 49_152));
        int sent = -1;   // the first one, x, is a single pixel
        while (soon.delay(100_000) >= 0) { var some = soon.next(100_000); sent += some.size(); soon.arrived(some); }
        check("pictures sent ahead leave room (" + sent + ")", sent * 49_152 <= PictureQueue.AHEAD_PIXELS && sent >= 12);
        check("room for what is asked for", soon.add(new PictureQueue.Picture("asked", new byte[1], 49_152), () -> { }));
        ready.clear();
        q.add(new PictureQueue.Picture("p5", new byte[1], 27_648), () -> ready.add("p5"));
        check("one that's there isn't sent again", ready.equals(List.of("p5")) && q.delay(60_000) == -1);
        int n = 11;
        while (q.add(new PictureQueue.Picture("x" + n, new byte[1], 27_648), () -> { })) n++;
        check("never more than the limit per login (" + n + ")", (n - 1) * 27_648 + 1 <= PictureQueue.MAX_PIXELS && n > 30);
    }

    static void texts() {
        String story = "Une vieille auberge accrochée au bord du ciel, où des marins racontent des histoires de baleines géantes et de tempêtes sans fin. On cherche encore qui a volé la lanterne sacrée du phare, et pourquoi les cloches sonnent seules la nuit tombée.".substring(0, 240);
        String line = "manger une soupe, jouer aux dés, dormir sous les étoiles, rire";   // Pull #36: four lines of up to 60 letters
        String roles = "À faire ici: " + line.substring(0, 60) + "\nRumeur: " + line.substring(0, 60) + "\nRègles: " + line.substring(0, 60) + "\nHabitants: " + line.substring(0, 60);
        check("a motto of 40 capitals fits its plate", TextFit.lines(CardArt.quoted(caps(40), true), 11, CardArt.PLATE_WIDTH - 24) == 1);
        // Pull #31: the card grows with its text, so nothing may be cut, whatever a player writes
        for (boolean pictured : new boolean[]{true, false}) for (String s : new String[]{story, caps(240), "a\nb\nc\nd\ne\nf\ng\nh"}) {
            CardArt.Plan p = CardArt.plan(s, roles, 1, true, pictured);
            check("island card, picture " + pictured + ": " + s.length() + " letters in " + p.height(), p.rolesTop() + p.rolesHeight() <= p.height() - 56 && TextFit.fits(s, p.tiny() ? 11 : 14, p.storyWidth(), p.storyHeight()));
        }
        CardArt.Plan c = CardArt.plan(caps(220), "", 2, false, true);
        check("character card: 220 capitals in " + c.height(), 80 + c.storyHeight() <= c.height() - 90);
        check("a short story gets the small card", CardArt.plan("Soup.", "", 1, true, true).step() == 0);
        check("a very long word is counted", TextFit.lines("a".repeat(200), 12, 376) >= 3);
        check("nothing takes no line", TextFit.lines(" ", 12, 376) == 0);
    }

    static String caps(int n) {
        return "UNE GRANDE AVENTURE NOUS ATTEND ".repeat(8).substring(0, n);
    }

    static void size(Path ui, String picture, int w, int h) throws Exception {
        BufferedImage img = ImageIO.read(ui.resolve(picture + ".png").toFile());
        if (img.getWidth() != 2 * w || img.getHeight() != 2 * h) check(picture + " is " + img.getWidth() + "x" + img.getHeight() + ", not twice " + w + "x" + h, false);
    }

    /** Pull #32: the frame is drawn for the lowest card, and the rows a taller card stretches are all the same. */
    static void stretches(Path ui, String layout, String picture, String group, int w) throws Exception {
        BufferedImage img = ImageIO.read(ui.resolve(picture + ".png").toFile());
        int h = CardArt.HEIGHTS[0], border = 148;
        boolean same = img.getWidth() == w && img.getHeight() == h;
        for (int y = border; same && y < h - border; y++) for (int x = 0; x < w; x++) same &= img.getRGB(x, y) == img.getRGB(x, border);
        boolean named = Files.readString(ui.resolve(layout)).contains("Group #" + group + " { Anchor: (Full: 0); Background: (TexturePath: \"" + picture + ".png\", HorizontalBorder: 30, VerticalBorder: " + border + "); Visible: false; }");
        if (!same || !named) check(picture + ": " + img.getWidth() + "x" + img.getHeight() + ", plain middle " + same + ", in " + layout + " " + named, false);
    }

    /** The pictures are twice the size they're shown at, they exist, and Java only names things that are in the layout. */
    static void layouts() throws Exception {
        Path ui = Path.of("src/main/resources/Common/UI/Custom/Pages/SkyIslands"), java = Path.of("src/main/java/com/skyislands");
        Pattern border = Pattern.compile("Group #(\\w+) \\{ Anchor: \\(Left: \\d, Top: \\d, Width: (\\d+), Height: (\\d+)\\); Background: \"([\\w.]+)\"; Visible: false; }");
        for (String f : new String[]{"CardHud.ui", "CharacterHud.ui", "CardsPage.ui"}) {
            String text = Files.readString(ui.resolve(f));
            Matcher m = border.matcher(text);
            int n = 0;
            boolean good = true;
            while (m.find()) {
                n++;
                BufferedImage img = ImageIO.read(ui.resolve(m.group(4)).toFile());
                int twice = f.equals("CardsPage.ui") ? 1 : 2;   // the ornaments are 64 x 64, shown as they are
                if (img.getWidth() != twice * Integer.parseInt(m.group(2)) || img.getHeight() != twice * Integer.parseInt(m.group(3))) {
                    good = false;
                    System.out.println("     " + m.group(4) + " is " + img.getWidth() + "x" + img.getHeight());
                }
            }
            check(f + ": " + n + " pictures at the right size", good && n == switch (f) {
                case "CardHud.ui" -> 13;       // the small cards; the big frames come from Java (below)
                case "CharacterHud.ui" -> 0;
                default -> 13;
            });
            check(f + ": brackets match", text.chars().filter(c -> c == '{').count() == text.chars().filter(c -> c == '}').count()
                    && text.chars().filter(c -> c == '(').count() == text.chars().filter(c -> c == ')').count());
        }
        // Pull #32: one frame per look that stretches in its plain middle, and a badge per mood
        for (CardLook.Mood m : CardLook.Mood.values()) {
            stretches(ui, "CardHud.ui", "CardBig_" + m, "Full" + m, CardArt.ISLAND_WIDTH);
            var badge = javax.imageio.ImageIO.read(ui.resolve("CardBadge_" + m + ".png").toFile());   // Pull #36: real size, its middle stretches
            check("badge " + m, badge.getWidth() == 220 && badge.getHeight() == 34 && badge.getRGB(40, 17) == badge.getRGB(180, 17));
        }
        for (CardLook.Mood m : CardLook.Mood.values()) {
            String hud = Files.readString(ui.resolve("CardHud.ui")), page = Files.readString(ui.resolve("CardsPage.ui"));
            if (!hud.contains("#Small" + m + " ") || !page.contains("#Orn" + m + " ")) check("mood " + m, false);
        }
        for (CardLook.Frame fr : CardLook.Frame.values()) {
            stretches(ui, "CharacterHud.ui", "CharFrame_" + fr, "Full" + fr, CardArt.CHARACTER_WIDTH);
        }
        names(java.resolve("cards/CardScreen.java"), ui.resolve("CardHud.ui"));
        names(java.resolve("cards/CharacterCard.java"), ui.resolve("CharacterHud.ui"));
        names(java.resolve("cards/CardsPage.java"), ui.resolve("CardsPage.ui"), ui.resolve("CardRow.ui"));
        names(java.resolve("social/ChatLine.java"), ui.resolve("ChatHud.ui"), ui.resolve("ChatHudFade1.ui"));
    }

    private static void names(Path code, Path... uis) throws Exception {
        StringBuilder text = new StringBuilder();
        for (Path u : uis) text.append(Files.readString(u));
        Matcher m = Pattern.compile("\"[^\"\n]*?#([A-Za-z]\\w*)[^\"\n]*\"").matcher(Files.readString(code));
        List<String> missing = new ArrayList<>();
        // a name that Java puts together ("#Big" + mood) counts when something in the layout starts with it
        while (m.find()) if (!Pattern.compile("#" + m.group(1)).matcher(text).find()) missing.add(m.group(1));
        check(code.getFileName() + ": every name is in its layout " + missing, missing.isEmpty());
    }

    static void staff() throws Exception {
        CardStore s = new CardStore(Files.createTempDirectory("sky-cards").resolve("cards.json"), t -> t);
        s.save(true, "i", null, new String[]{"A", "", "", ""}, null, null);
        s.save(true, "i", null, new String[]{"B", "", "", ""}, null, null);
        String id = s.cards(true, "i").get(1).id;
        s.ownPicture("i", id, "someone", "https://cdn.discordapp.com/x");
        int before = s.card(true, "i", id).revision;
        var gone = s.removeOwnPictures("i");
        CardStore.Card c = s.card(true, "i", id);
        check("staff remove a picture: only that card, back to the view from above", gone.size() == 1 && gone.get(0).id.equals(id)
                && c.picture == CardStore.Picture.TOP && c.pictureFrom.isEmpty() && c.revision > before);
        check("nothing left to remove", s.removeOwnPictures("i").isEmpty() && s.removeOwnPictures("none").isEmpty());
    }
}
