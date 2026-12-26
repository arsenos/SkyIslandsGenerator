package com.skyislands.cards;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

/**
 * Pull #22: the Character Cards of every player and the Island Cards of every island, in cards.json in the plugin
 * folder. A player can have up to 5 characters and an island up to 3 cards; one of them is in use, or none. Only the name
 * (or title) is needed. Also remembers which player has already seen a card on which island.
 *
 * <p>Plain Java on purpose (no server classes), so it can be tested outside the game. Methods that change something
 * answer null when it worked, else the reason in English (French is in fr-ui.txt).
 */
public final class CardStore {

    public static final int MAX_CHARACTERS = 5, MAX_ISLAND_CARDS = 3;

    /** The lines of a card and how long each may be. The first one is needed. */
    public static final int[] CHARACTER_MAX = {24, 40, 40, 220}, ISLAND_MAX = {32, 240, 80, 60, 60, 60, 60, 40};

    /** Pull #36: the places of an Island Card's lines. ROLES ("Roles wanted") stays saved but is never shown or changed. */
    public static final int ROLES = 2, FOUR = 3, MOTTO = 7;

    /** What an Island Card shows as its picture. OWN = the picture loaded from Discord. */
    public enum Picture { TOP, SIDE_1, SIDE_2, SIDE_3, SIDE_4, OWN }

    /**
     * One card. For a character: name, role, homeland, story. For an island: title, story, roles wanted (old, not shown), things
     * to do, rumor, house rules, who lives here, motto. A motto of null = made before Pull #36: the old mood's word shows.
     */
    public static final class Card {
        public String id = "";
        public String[] lines = {};
        /** Island Cards only: changes the whole look of the card. */
        public CardLook.Mood mood;
        /** Characters only. */
        public CardLook.Frame frame;
        /** Island Cards only. */
        public Picture picture;
        /** Island Cards only: who loaded the OWN picture, and from which Discord post, so staff can look it up. */
        public String pictureBy = "", pictureFrom = "";
        /** Goes up with every change, so a card that is on someone's screen is shown again. */
        public int revision;

        public String title() {
            return lines[0];
        }

        /** The owner's own words; "" = none, null = a card from before mottos. */
        public String motto() {
            return lines.length > MOTTO ? lines[MOTTO] : null;
        }

        Card copy() {
            Card c = new Card();
            c.id = id;
            c.lines = lines.clone();
            c.mood = mood;
            c.frame = frame;
            c.picture = picture;
            c.pictureBy = pictureBy;
            c.pictureFrom = pictureFrom;
            c.revision = revision;
            return c;
        }
    }

    /** The cards of one player or one island. */
    static final class Deck {
        /** Id of the card in use, or "" for none. */
        String active = "";
        List<Card> cards = new ArrayList<>();
    }

    private static final class Data {
        Map<String, Deck> players = new LinkedHashMap<>();
        Map<String, Deck> islands = new LinkedHashMap<>();
        /** Player uuid -> the islands whose card they have seen. */
        Map<String, Set<String>> seen = new LinkedHashMap<>();
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    /** A character's name shows in island chat, so only letters, numbers, spaces, ' and -. */
    private static final Pattern NAME_OK = Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N} '\\u2019\\-]*");

    private final Path file;
    /** The chat's word filter: a text it would change isn't accepted. */
    private final UnaryOperator<String> filter;
    private Data data = new Data();

    public CardStore(Path file, UnaryOperator<String> filter) {
        this.file = file;
        this.filter = filter;
    }

    // ------------------------------------------------------------------ file

    /** Reads the file. A broken one is kept as cards.json.broken and the cards start empty; then this throws. */
    public synchronized void load() throws IOException {
        data = new Data();
        if (!Files.exists(file)) return;
        try {
            Data d = GSON.fromJson(JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)), Data.class);
            if (d != null) data = d;
            if (data.players == null) data.players = new LinkedHashMap<>();
            if (data.islands == null) data.islands = new LinkedHashMap<>();
            if (data.seen == null) data.seen = new LinkedHashMap<>();
            data.seen.values().removeIf(java.util.Objects::isNull);
            data.players.values().removeIf(x -> !fix(x, false));
            data.islands.values().removeIf(x -> !fix(x, true));
        } catch (RuntimeException e) {
            data = new Data();
            Files.copy(file, file.resolveSibling(file.getFileName() + ".broken"), StandardCopyOption.REPLACE_EXISTING);
            throw new IOException("cards.json can't be read", e);
        }
    }

    /** Fills what's missing after a hand edit; false = nothing usable. */
    private static boolean fix(Deck d, boolean island) {
        if (d == null || d.cards == null) return false;
        d.cards.removeIf(c -> c == null || c.id == null || c.id.isEmpty() || c.lines == null || c.lines.length == 0 || c.lines[0] == null);
        for (Card c : d.cards) {
            int n = (island ? ISLAND_MAX : CHARACTER_MAX).length;
            if (c.lines.length != n) c.lines = java.util.Arrays.copyOf(c.lines, n);
            // a look that this version doesn't know is read as null
            c.mood = !island ? null : c.mood == null ? CardLook.Mood.NONE : c.mood;
            c.frame = island ? null : c.frame == null ? CardLook.Frame.GOLDEN : c.frame;
            for (int i = 0; i < n; i++) if (c.lines[i] == null && !(island && i == MOTTO)) c.lines[i] = "";
            if (c.pictureBy == null) c.pictureBy = "";
            if (c.pictureFrom == null) c.pictureFrom = "";
            if (island && c.picture == null) c.picture = Picture.TOP;
        }
        if (d.active == null || find(d, d.active) == null) d.active = "";
        return true;
    }

    /** Writes the file (temp file + move, so a stop halfway never breaks it). */
    public void save() throws IOException {
        String text;
        synchronized (this) {
            text = GSON.toJson(data);
        }
        synchronized (file) {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, text, StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        }
    }

    // ------------------------------------------------------------------ reading (copies: nobody changes the store by accident)

    private Map<String, Deck> decks(boolean island) {
        return island ? data.islands : data.players;
    }

    private static Card find(Deck d, String id) {
        if (d != null && id != null) for (Card c : d.cards) if (c.id.equals(id)) return c;
        return null;
    }

    /** Every card of this player ({@code island} false, a uuid) or island (true, a plot id). */
    public synchronized List<Card> cards(boolean island, String owner) {
        Deck d = decks(island).get(owner);
        List<Card> out = new ArrayList<>();
        if (d != null) for (Card c : d.cards) out.add(c.copy());
        return out;
    }

    /** The card in use, or null for none. */
    public synchronized Card active(boolean island, String owner) {
        Deck d = decks(island).get(owner);
        Card c = d == null ? null : find(d, d.active);
        return c == null ? null : c.copy();
    }

    public synchronized Card card(boolean island, String owner, String id) {
        Card c = find(decks(island).get(owner), id);
        return c == null ? null : c.copy();
    }

    // ------------------------------------------------------------------ changing

    /** One line, tidied: no line breaks or control characters, single spaces. */
    public static String tidy(String s) {
        return s == null ? "" : s.replaceAll("[\\p{Cntrl}\\p{Cf}\\p{Zl}\\p{Zp}\\u00A7]+", " ").replaceAll("\\s+", " ").strip();
    }

    /** Pull #29: how many lines a story keeps; the rest goes on the last one. */
    static final int STORY_LINES = 5;

    /** The story may have several lines: each is tidied, empty ones go. */
    public static String story(String s) {
        StringBuilder out = new StringBuilder();
        int n = 0;
        for (String l : (s == null ? "" : s).split("\\R")) {
            String t = tidy(l);
            if (t.isEmpty()) continue;
            if (n++ > 0) out.append(n <= STORY_LINES ? '\n' : ' ');
            out.append(t);
        }
        return out.toString();
    }

    private static String clean(boolean island, int line, String s) {
        return line == (island ? 1 : 3) ? story(s) : tidy(s);
    }

    /** Why these lines can't be a card, or null. */
    public String problem(boolean island, String[] lines) {
        String[] names = island ? new String[]{"title", "story", "", "things to do", "rumor", "house rules", "people who live here", "motto"} : new String[]{"name", "role", "homeland", "story"};
        int[] max = island ? ISLAND_MAX : CHARACTER_MAX;
        if (tidy(lines[0]).isEmpty()) return island ? "Give the card a title first." : "Give your character a name first.";
        if (!island && !NAME_OK.matcher(tidy(lines[0])).matches()) return "A name can have letters, numbers, spaces, ' and -.";
        for (int i = 0; i < Math.min(max.length, lines.length); i++) {
            if (island && i == ROLES) continue;
            String t = clean(island, i, lines[i]), flat = tidy(t);
            int n = t.codePointCount(0, t.length());
            if (n > max[i]) return "Too long: the " + names[i] + " can have " + max[i] + " characters, yours has " + n + ".";
            if (!t.isEmpty() && !filter.apply(flat).equals(flat)) return "Please pick other words for the " + names[i] + ".";
        }
        return null;
    }

    /**
     * Saves a card: a new one when {@code id} is null (the first card of a player or island is put in use right away),
     * else the changed lines of that one ({@code lines} may leave out the last ones: they stay as they were). {@code look}: a {@link CardLook.Mood} name for an island, a {@link CardLook.Frame}
     * name for a character; an unknown one becomes the plain look. {@code picture} is only for islands; null keeps what it was.
     */
    public synchronized String save(boolean island, String owner, String id, String[] lines, String look, Picture picture) {
        String no = problem(island, lines);
        if (no != null) return no;
        Deck d = decks(island).computeIfAbsent(owner, k -> new Deck());
        Card c = id == null ? null : find(d, id);
        if (id != null && c == null) return "That card is gone.";
        if (c == null) {
            int max = island ? MAX_ISLAND_CARDS : MAX_CHARACTERS;
            if (d.cards.size() >= max) {
                return island ? "An island can have " + max + " cards. Delete one first." : "You can have " + max + " characters. Delete one first.";
            }
            c = new Card();
            do {
                c.id = Integer.toString(ThreadLocalRandom.current().nextInt(36 * 36 * 36, 36 * 36 * 36 * 36), 36);
            } while (find(d, c.id) != null);
            if (island) c.picture = Picture.TOP;
            d.cards.add(c);
            if (d.cards.size() == 1) d.active = c.id;
        }
        String[] tidy = new String[(island ? ISLAND_MAX : CHARACTER_MAX).length];
        for (int i = 0; i < tidy.length; i++) {
            String had = i < c.lines.length ? c.lines[i] : "";
            if (island && i == ROLES) tidy[i] = had;
            else if (i >= lines.length) tidy[i] = had;
            else tidy[i] = island && i == MOTTO && lines[i] == null ? c.lines.length == 0 ? "" : had : clean(island, i, lines[i]);
        }
        c.lines = tidy;
        if (island) c.mood = CardLook.mood(look);
        else c.frame = CardLook.frame(look);
        if (island && picture != null && (picture != Picture.OWN || !c.pictureFrom.isEmpty())) c.picture = picture;
        c.revision++;
        return null;
    }

    /** Puts a card in use, or none ({@code id} null). False if that card doesn't exist. */
    public synchronized boolean use(boolean island, String owner, String id) {
        Deck d = decks(island).get(owner);
        if (id == null) {
            if (d != null) d.active = "";
            return true;
        }
        if (find(d, id) == null) return false;
        d.active = id;
        return true;
    }

    public synchronized boolean delete(boolean island, String owner, String id) {
        Deck d = decks(island).get(owner);
        Card c = find(d, id);
        if (c == null) return false;
        d.cards.remove(c);
        if (d.active.equals(id)) d.active = "";
        if (d.cards.isEmpty()) decks(island).remove(owner);
        return true;
    }

    /** The picture an owner loaded from Discord is saved: the card shows it from now on. */
    public synchronized boolean ownPicture(String plotId, String id, String byUuid, String from) {
        Card c = find(data.islands.get(plotId), id);
        if (c == null) return false;
        c.picture = Picture.OWN;
        c.pictureBy = byUuid;
        c.pictureFrom = from;
        c.revision++;
        return true;
    }

    /** Staff: no card of this island shows its owner's own picture any more. The cards as they were before. */
    public synchronized List<Card> removeOwnPictures(String plotId) {
        List<Card> out = new ArrayList<>();
        Deck d = data.islands.get(plotId);
        if (d != null) for (Card c : d.cards) {
            if (c.pictureFrom.isEmpty() && c.picture != Picture.OWN) continue;
            out.add(c.copy());
            c.picture = Picture.TOP;
            c.pictureBy = "";
            c.pictureFrom = "";
            c.revision++;
        }
        return out;
    }

    /** True the first time this player gets a card on this island; remembered from then on. */
    public synchronized boolean firstVisit(String playerUuid, String plotId) {
        return data.seen.computeIfAbsent(playerUuid, k -> new LinkedHashSet<>()).add(plotId);
    }

    /** The island was deleted: its cards go, and it's a new island for everyone. */
    public synchronized void forgetIsland(String plotId) {
        data.islands.remove(plotId);
        data.seen.values().forEach(s -> s.remove(plotId));
        data.seen.values().removeIf(Set::isEmpty);
    }
}
