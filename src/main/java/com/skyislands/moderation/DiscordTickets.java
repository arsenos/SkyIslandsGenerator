package com.skyislands.moderation;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Pull #38: private tickets on Discord. A small bot of our own: one post per language with two buttons, Report a player and
 * Report a bug. A button opens a form; what comes back goes in a private thread that only the sender, the moderators and the
 * admins can read, with a key to close it. Off until there is a bot token in discord-tickets.json. The token is a secret: it is
 * never written in the log, and it stays out of GitHub.
 *
 * <p>The bot finds its channels by their names (Sam's Discord setup made them), so nothing else has to be filled in. It listens
 * to nothing but its own buttons: no messages, no members (intents 0). Plain Java, so {@code TicketsTest} runs it against a
 * pretend Discord.
 */
final class DiscordTickets {

    static final String API = "https://discord.com/api/v10", GATEWAY = "wss://gateway.discord.gg/?v=10&encoding=json";
    static final String FILE = "discord-tickets.json", STATE = "discord-tickets-state.json";
    /** View channels, send, embed links, history, mention the staff, private threads, talk in them, manage them. */
    static final long PERMISSIONS = 1L << 10 | 1L << 11 | 1L << 14 | 1L << 16 | 1L << 17 | 1L << 34 | 1L << 36 | 1L << 38;
    private static final int TICKETS_AN_HOUR = 5;
    /** Discord closes with these when a new try can't help: wrong token, or an order it will never take. */
    private static final List<Integer> FINAL = List.of(4004, 4010, 4011, 4012, 4013, 4014);
    private static final List<String> LANGS = List.of("en", "fr");
    /** The channel with the buttons, and the staff's channel that hears of a player report. */
    private static final Map<String, String> BUTTONS = Map.of("en", "bug-reports", "fr", "bugs"), STAFF = Map.of("en", "player-reports", "fr", "signalements");
    private static final List<String> STAFF_ROLES = List.of("moderator", "admin");

    /** One question of a form. */
    private record Field(String id, boolean needed, boolean big, String en, String fr, String hintEn, String hintFr) {
        String label(boolean french) {
            return french ? fr : en;
        }
    }

    private static final Map<String, List<Field>> FORMS = Map.of(
            "player", List.of(
                    new Field("who", true, false, "Who is it about?", "De qui s'agit-il ?", "Their name in the game", "Son nom dans le jeu"),
                    new Field("what", true, true, "What happened?", "Que s'est-il passé ?", "", ""),
                    new Field("when", true, false, "When and where?", "Quand et où ?", "Today around 8 pm, at the market", "Aujourd'hui vers 20 h, au marché"),
                    new Field("more", false, false, "Video link or anything else (optional)", "Lien vidéo ou autre chose (facultatif)", "", "")),
            "bug", List.of(
                    new Field("what", true, true, "What happened?", "Que s'est-il passé ?", "", ""),
                    new Field("expected", true, true, "What did you expect?", "Qu'est-ce qui devait se passer ?", "", ""),
                    new Field("again", true, true, "How can we make it happen again?", "Comment le reproduire ?", "1. I opened... 2. I pressed...", "1. J'ai ouvert... 2. J'ai appuyé..."),
                    new Field("when", true, false, "When did it happen?", "Quand est-ce arrivé ?", "Today around 8 pm", "Aujourd'hui vers 20 h"),
                    new Field("more", false, false, "World, coordinates, video link (optional)", "Monde, coordonnées, vidéo (facultatif)", "", "")));

    private final Path dir;
    private final String api, gateway;
    private final Consumer<String> log, told;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "SkyIslands-Tickets");
        t.setDaemon(true);
        return t;
    });
    private final Map<String, Deque<Long>> sent = new HashMap<>();
    private final Map<String, String> staffChannel = new HashMap<>();
    private final List<String> staffRoles = new ArrayList<>();
    private String token = "";
    private JsonObject config = new JsonObject(), state = new JsonObject();
    private volatile boolean stopped;
    // the connection; only touched on the timer's thread
    private WebSocket socket;
    private ScheduledFuture<?> beat;
    private int connection, tries;
    private long seq = -1;
    private boolean answered;

    /** {@code told} hears of each new ticket, for the staff in the game. */
    DiscordTickets(@Nonnull Path dir, @Nonnull String api, @Nonnull String gateway, @Nonnull Consumer<String> log, @Nonnull Consumer<String> told) {
        this.dir = dir;
        this.api = api;
        this.gateway = gateway;
        this.log = log;
        this.told = told;
    }

    /** Reads the settings (writes the empty file the first time) and connects when there is a token. True when it does. */
    boolean start() {
        config = read(FILE);
        if (config == null) {
            config = new JsonObject();
            config.addProperty("_help", "Private tickets on Discord (Report a player, Report a bug). Paste the token of your bot at botToken and restart the server. "
                    + "Keep it secret: whoever has it can use the bot. The bot looks for the channels bug-reports and bugs for its buttons, and "
                    + "player-reports and signalements for the staff. To use another channel, put its id below.");
            for (String k : List.of("botToken", "buttonsChannelEn", "buttonsChannelFr", "staffChannelEn", "staffChannelFr")) config.addProperty(k, "");
            write(FILE, config);
        }
        JsonObject s = read(STATE);
        if (s != null) state = s;
        token = text(config, "botToken").strip().replaceFirst("(?i)^bot\\s+", "");
        if (token.isEmpty()) {
            stop();
            return false;
        }
        timer.execute(this::connect);
        return true;
    }

    void stop() {
        stopped = true;
        WebSocket s = socket;
        if (s != null) s.sendClose(WebSocket.NORMAL_CLOSURE, "").exceptionally(e -> null);
        timer.shutdownNow();
    }

    // ------------------------------------------------------------------ the connection

    private void later(Runnable r, long ms) {
        if (stopped) return;
        try {
            timer.schedule(() -> {
                try {
                    r.run();
                } catch (RuntimeException e) {
                    log.accept("Discord tickets: " + e.getClass().getSimpleName());
                }
            }, ms, TimeUnit.MILLISECONDS);
        } catch (java.util.concurrent.RejectedExecutionException e) {
            // stopping
        }
    }

    private void connect() {
        if (stopped) return;
        int mine = ++connection;
        seq = -1;
        answered = true;
        http.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(20)).buildAsync(URI.create(gateway), new Listener(mine)).whenComplete((s, e) -> later(() -> {
            if (e != null) lost(mine, 0);
            else if (mine == connection) socket = s;
        }, 0));
    }

    /** The line is gone: a new one after a while, longer each time. Timer thread. */
    private void lost(int which, int code) {
        if (stopped || which != connection) return;
        connection++;   // what still comes from the old line doesn't count
        if (beat != null) beat.cancel(false);
        if (socket != null) socket.abort();
        socket = null;
        if (FINAL.contains(code)) {
            log.accept(code == 4004 ? "Discord tickets are off: Discord says the bot token in " + FILE + " is wrong."
                    : "Discord tickets are off: Discord closed the line with code " + code + ".");
            return;
        }
        long wait = Math.min(300, 5L << Math.min(6, tries++));
        if (tries == 3) log.accept("Discord tickets: no connection. Trying again every few minutes.");
        later(this::connect, wait * 1000);
    }

    private final class Listener implements WebSocket.Listener {
        private final int mine;
        private final StringBuilder part = new StringBuilder();

        Listener(int mine) {
            this.mine = mine;
        }

        @Override
        public CompletionStage<?> onText(WebSocket s, CharSequence data, boolean last) {
            part.append(data);
            if (last) {
                String all = part.toString();
                part.setLength(0);
                later(() -> {
                    if (mine == connection) heard(s, JsonParser.parseString(all).getAsJsonObject());
                }, 0);
            }
            s.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket s, int code, String reason) {
            later(() -> lost(mine, code), 0);
            return null;
        }

        @Override
        public void onError(WebSocket s, Throwable error) {
            later(() -> lost(mine, 0), 0);
        }
    }

    /** Timer thread. */
    private void heard(WebSocket s, JsonObject m) {
        if (m.has("s") && !m.get("s").isJsonNull()) seq = m.get("s").getAsLong();
        switch (m.get("op").getAsInt()) {
            case 10 -> {   // hello: how often we have to say that we are still there, and who we are
                long every = m.getAsJsonObject("d").get("heartbeat_interval").getAsLong();
                int mine = connection;
                if (beat != null) beat.cancel(false);
                beat = timer.scheduleAtFixedRate(() -> {
                    if (mine != connection) return;
                    if (!answered) lost(mine, 0);   // the last one was never answered
                    else {
                        answered = false;
                        beat(s);
                    }
                }, (long) (every * Math.random()), every, TimeUnit.MILLISECONDS);
                JsonObject who = new JsonObject(), about = new JsonObject();
                about.addProperty("os", "windows");
                about.addProperty("browser", "tickets");
                about.addProperty("device", "tickets");
                who.addProperty("token", token);
                who.addProperty("intents", 0);
                who.add("properties", about);
                send(s, 2, who);
            }
            case 1 -> beat(s);
            case 11 -> answered = true;
            case 7, 9 -> lost(connection, 0);
            case 0 -> {
                JsonObject d = m.get("d").isJsonObject() ? m.getAsJsonObject("d") : new JsonObject();
                switch (text(m, "t")) {
                    case "READY" -> {
                        tries = 0;
                        Thread.startVirtualThread(() -> quietly(this::posts));
                    }
                    case "INTERACTION_CREATE" -> Thread.startVirtualThread(() -> quietly(() -> pressed(d)));
                    default -> {
                    }
                }
            }
            default -> {
            }
        }
    }

    private void beat(WebSocket s) {
        send(s, 1, seq < 0 ? com.google.gson.JsonNull.INSTANCE : new com.google.gson.JsonPrimitive(seq));
    }

    private static void send(WebSocket s, int op, JsonElement d) {
        JsonObject m = new JsonObject();
        m.addProperty("op", op);
        m.add("d", d);
        s.sendText(ModJson.GSON.toJson(m), true).exceptionally(e -> null);   // a broken line is noticed by its next heartbeat
    }

    private interface Work {
        void run() throws Exception;
    }

    private void quietly(Work w) {
        try {
            w.run();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            if (!stopped) log.accept("Discord tickets: " + (e instanceof Refused ? e.getMessage() : e.getClass().getSimpleName()));
        }
    }

    // ------------------------------------------------------------------ the posts with the buttons

    /** Finds the channels and the staff's roles, and puts the post with the two buttons up (or changes it when its text changed). */
    private synchronized void posts() throws Exception {
        Map<String, String> buttons = new HashMap<>(), before = new HashMap<>();
        staffChannel.clear();
        staffRoles.clear();
        for (JsonElement g : call("GET", "/users/@me/guilds", null).getAsJsonArray()) {
            String guild = text(g.getAsJsonObject(), "id");
            for (JsonElement e : call("GET", "/guilds/" + guild + "/channels", null).getAsJsonArray()) {
                JsonObject c = e.getAsJsonObject();
                if (c.get("type").getAsInt() != 0) continue;
                if (plain(text(c, "name")).equals("bogues")) before.putIfAbsent("fr", text(c, "id"));   // its name before Pull #46
                for (String l : LANGS) {
                    if (plain(text(c, "name")).equals(BUTTONS.get(l))) buttons.putIfAbsent(l, text(c, "id"));
                    if (plain(text(c, "name")).equals(STAFF.get(l))) staffChannel.putIfAbsent(l, text(c, "id"));
                }
            }
            for (JsonElement e : call("GET", "/guilds/" + guild + "/roles", null).getAsJsonArray()) {
                if (STAFF_ROLES.contains(text(e.getAsJsonObject(), "name").strip().toLowerCase(java.util.Locale.ROOT))) staffRoles.add(text(e.getAsJsonObject(), "id"));
            }
        }
        before.forEach(buttons::putIfAbsent);
        for (String l : LANGS) {
            String up = Character.toUpperCase(l.charAt(0)) + l.substring(1);
            if (!text(config, "buttonsChannel" + up).isBlank()) buttons.put(l, text(config, "buttonsChannel" + up).strip());
            if (!text(config, "staffChannel" + up).isBlank()) staffChannel.put(l, text(config, "staffChannel" + up).strip());
        }
        int up = 0;
        for (String l : LANGS) {
            String channel = buttons.get(l);
            if (channel == null) {
                log.accept("Discord tickets: no channel called " + BUTTONS.get(l) + ", so there are no buttons in " + (l.equals("fr") ? "French" : "English") + ".");
                continue;
            }
            try {
                post(l, channel);
                up++;
            } catch (Refused e) {   // one language that can't be posted never stops the other
                log.accept("Discord tickets: the buttons can't be put in the channel " + BUTTONS.get(l) + " (" + e.getMessage() + "). Does the bot have its permissions?");
            }
        }
        if (up > 0) log.accept("Discord tickets are on: buttons in " + up + " channel(s).");
    }

    private void post(String l, String channel) throws Exception {
        JsonObject body = buttons(l.equals("fr"));
        String mark = Integer.toHexString(body.toString().hashCode());
        JsonObject old = state.has(l) ? state.getAsJsonObject(l) : null;
        if (old != null && text(old, "channel").equals(channel)) {
            if (text(old, "mark").equals(mark) && exists(channel, text(old, "message"))) return;
            try {
                call("PATCH", "/channels/" + channel + "/messages/" + text(old, "message"), body);
                old.addProperty("mark", mark);
                write(STATE, state);
                return;
            } catch (Refused e) {
                if (e.code != 404) throw e;   // somebody deleted it: a new one
            }
        }
        JsonObject now = new JsonObject();
        now.addProperty("channel", channel);
        now.addProperty("message", text(call("POST", "/channels/" + channel + "/messages", body).getAsJsonObject(), "id"));
        now.addProperty("mark", mark);
        state.add(l, now);
        write(STATE, state);
    }

    private boolean exists(String channel, String message) throws Exception {
        try {
            call("GET", "/channels/" + channel + "/messages/" + message, null);
            return true;
        } catch (Refused e) {
            if (e.code == 404) return false;
            throw e;
        }
    }

    static JsonObject buttons(boolean fr) {
        JsonObject body = new JsonObject();
        body.add("embeds", list(embed(fr ? "Ouvre un billet privé" : "Open a private ticket", fr
                ? "Un bug, ou un problème avec un joueur ? Appuie sur un bouton et réponds à quelques questions.\n\nSeuls toi, les modérateurs et les admins voient ton billet. Tu peux y ajouter des images ou une vidéo."
                : "Found a bug, or trouble with a player? Press a button and answer a few questions.\n\nOnly you, the moderators and the admins can see your ticket. You can add pictures or a video in it.", 0xD9A441)));
        body.add("components", row(button(1, "bug:" + (fr ? "fr" : "en"), fr ? "Signaler un bug" : "Report a bug", "🐛"),
                button(4, "player:" + (fr ? "fr" : "en"), fr ? "Signaler un joueur" : "Report a player", "🚨")));
        return body;
    }

    // ------------------------------------------------------------------ what people press

    private void pressed(JsonObject i) throws Exception {
        JsonObject data = i.has("data") ? i.getAsJsonObject("data") : new JsonObject();
        String[] id = text(data, "custom_id").split(":");
        if (id.length != 3 || !id[0].equals("sky")) return;
        boolean fr = id[2].equals("fr");
        int type = i.get("type").getAsInt();
        if (type == 3 && FORMS.containsKey(id[1])) answer(i, 9, form(id[1], fr));
        else if (type == 3 && id[1].equals("close")) close(i, fr);
        else if (type == 5 && FORMS.containsKey(id[1])) ticket(i, id[1], fr);
    }

    static JsonObject form(String kind, boolean fr) {
        JsonObject d = new JsonObject();
        d.addProperty("custom_id", "sky:" + kind + ":" + (fr ? "fr" : "en"));
        d.addProperty("title", kind.equals("bug") ? (fr ? "Signaler un bug" : "Report a bug") : fr ? "Signaler un joueur" : "Report a player");
        JsonArray rows = new JsonArray();
        for (Field f : FORMS.get(kind)) {
            JsonObject t = new JsonObject();
            t.addProperty("type", 4);
            t.addProperty("custom_id", f.id());
            t.addProperty("label", f.label(fr));
            t.addProperty("style", f.big() ? 2 : 1);
            t.addProperty("required", f.needed());
            t.addProperty("max_length", f.big() ? 1000 : 200);
            String hint = fr ? f.hintFr() : f.hintEn();
            if (!hint.isEmpty()) t.addProperty("placeholder", hint);
            JsonObject r = new JsonObject();
            r.addProperty("type", 1);
            r.add("components", list(t));
            rows.add(r);
        }
        d.add("components", rows);
        return d;
    }

    private void ticket(JsonObject i, String kind, boolean fr) throws Exception {
        JsonObject user = i.has("member") ? i.getAsJsonObject("member").getAsJsonObject("user") : i.getAsJsonObject("user");
        String who = text(user, "id"), name = text(user, "username"), channel = text(i, "channel_id");
        JsonObject hidden = new JsonObject();
        hidden.addProperty("flags", 64);   // only the sender sees the answer
        if (!mayOpen(who)) {
            hidden.addProperty("content", fr ? "Tu as ouvert beaucoup de billets. Attends un peu avant le prochain." : "You opened a lot of tickets. Wait a bit before the next one.");
            answer(i, 4, hidden);
            return;
        }
        answer(i, 5, hidden);
        String says;
        try {
            int n;
            synchronized (this) {
                n = state.has("next") ? state.get("next").getAsInt() : 1;
                state.addProperty("next", n + 1);
                write(STATE, state);
            }
            JsonObject t = new JsonObject();
            t.addProperty("name", (kind.equals("bug") ? (fr ? "bug" : "bug") : fr ? "joueur" : "player") + "-" + n + "-" + name);
            t.addProperty("type", 12);   // private: who isn't in it can't see it, except those who manage threads
            t.addProperty("invitable", false);
            t.addProperty("auto_archive_duration", 10080);
            String thread = text(call("POST", "/channels/" + channel + "/threads", t).getAsJsonObject(), "id");
            call("PUT", "/channels/" + thread + "/thread-members/" + who, null);
            call("POST", "/channels/" + thread + "/messages", opened(kind, fr, n, who, answers(i)));
            if (kind.equals("player")) tellStaff(fr, n, thread);
            told.accept("New Discord ticket #" + n + ": " + (kind.equals("bug") ? "a bug" : "a player report") + ", from " + name + ".");
            says = (fr ? "Merci ! Ton billet est ici : " : "Thank you! Your ticket is here: ") + "<#" + thread + ">";
        } catch (Refused e) {
            log.accept("Discord tickets: a ticket of " + name + " couldn't be made (" + e.getMessage() + "). Does the bot have its permissions?");
            says = fr ? "Ton billet n'a pas pu être créé. Écris à un modérateur, s'il te plaît." : "Your ticket couldn't be made. Please write to a moderator.";
        }
        JsonObject out = new JsonObject();
        out.addProperty("content", says);
        call("PATCH", "/webhooks/" + text(i, "application_id") + "/" + text(i, "token") + "/messages/@original", out);
    }

    /** The staff's own channel hears of a player report. When the bot can't write there, the ticket is there all the same. */
    private void tellStaff(boolean fr, int n, String thread) throws Exception {
        String channel = staffChannel.get(fr ? "fr" : "en");
        if (channel == null) return;
        JsonObject b = new JsonObject();
        b.addProperty("content", (fr ? "Nouveau signalement de joueur n° " : "New player report #") + n + ": <#" + thread + ">");
        b.add("allowed_mentions", mentions(List.of(), List.of()));
        try {
            call("POST", "/channels/" + channel + "/messages", b);
        } catch (Refused e) {
            log.accept("Discord tickets: the staff's channel " + STAFF.get(fr ? "fr" : "en") + " refused the bot (" + e.getMessage() + ").");
        }
    }

    private static Map<String, String> answers(JsonObject i) {
        Map<String, String> out = new HashMap<>();
        for (JsonElement r : i.getAsJsonObject("data").getAsJsonArray("components")) {
            for (JsonElement e : r.getAsJsonObject().getAsJsonArray("components")) out.put(text(e.getAsJsonObject(), "custom_id"), text(e.getAsJsonObject(), "value"));
        }
        return out;
    }

    /** The first message of a ticket: who, and every answer of the form. */
    private JsonObject opened(String kind, boolean fr, int n, String who, Map<String, String> answers) {
        JsonObject e = embed((kind.equals("bug") ? (fr ? "Bug" : "Bug") : fr ? "Signalement de joueur" : "Player report") + " #" + n, null, kind.equals("bug") ? 0x4FD1D9 : 0xA82239);
        JsonArray fields = new JsonArray();
        for (Field f : FORMS.get(kind)) {
            String a = answers.getOrDefault(f.id(), "").strip();
            if (a.isEmpty()) continue;
            JsonObject o = new JsonObject();
            o.addProperty("name", f.label(fr).replace(" (optional)", "").replace(" (facultatif)", ""));
            o.addProperty("value", a.length() > 1000 ? a.substring(0, 1000) : a);
            fields.add(o);
        }
        e.add("fields", fields);
        StringBuilder call = new StringBuilder("<@" + who + ">");
        for (String r : staffRoles) call.append(" <@&").append(r).append(">");
        JsonObject b = new JsonObject();
        b.addProperty("content", call + "\n" + (fr ? "Ajoute ici des images ou une vidéo, si tu en as." : "Add pictures or a video right here, if you have any."));
        b.add("allowed_mentions", mentions(List.of(who), staffRoles));
        b.add("embeds", list(e));
        b.add("components", row(button(2, "close:" + (fr ? "fr" : "en"), fr ? "Fermer le billet" : "Close the ticket", "🔒")));
        return b;
    }

    private void close(JsonObject i, boolean fr) throws Exception {
        JsonObject user = i.has("member") ? i.getAsJsonObject("member").getAsJsonObject("user") : i.getAsJsonObject("user");
        JsonObject say = new JsonObject();
        say.addProperty("content", (fr ? "Billet fermé par " : "Ticket closed by ") + "<@" + text(user, "id") + ">.");
        say.add("allowed_mentions", mentions(List.of(), List.of()));
        answer(i, 4, say);
        JsonObject shut = new JsonObject();
        shut.addProperty("archived", true);
        shut.addProperty("locked", true);
        call("PATCH", "/channels/" + text(i, "channel_id"), shut);
    }

    private boolean mayOpen(String who) {
        long now = System.currentTimeMillis();
        synchronized (sent) {
            Deque<Long> t = sent.computeIfAbsent(who, k -> new ArrayDeque<>());
            while (!t.isEmpty() && now - t.peekFirst() > 3_600_000L) t.pollFirst();
            if (t.size() >= TICKETS_AN_HOUR) return false;
            t.addLast(now);
            return true;
        }
    }

    // ------------------------------------------------------------------ Discord's web side

    /** Discord said no. The message has the code only: never the address, which can hold a secret. */
    private static final class Refused extends Exception {
        final int code;

        Refused(int code) {
            super("Discord answered " + code);
            this.code = code;
        }
    }

    private void answer(JsonObject i, int type, JsonObject data) throws Exception {
        JsonObject b = new JsonObject();
        b.addProperty("type", type);
        b.add("data", data);
        call("POST", "/interactions/" + text(i, "id") + "/" + text(i, "token") + "/callback", b);
    }

    private JsonElement call(String method, String path, @Nullable JsonObject body) throws Exception {
        HttpRequest.Builder r = HttpRequest.newBuilder(URI.create(api + path)).timeout(Duration.ofSeconds(20))
                .header("Authorization", "Bot " + token).header("User-Agent", "DiscordBot (https://discord.com/developers, 1.0)");
        if (body != null) r.header("Content-Type", "application/json");
        r.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(ModJson.GSON.toJson(body)));
        for (int t = 0; ; t++) {
            HttpResponse<String> a = http.send(r.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (a.statusCode() == 429 && t < 5) {
                double wait = 1;
                try {
                    wait = JsonParser.parseString(a.body()).getAsJsonObject().get("retry_after").getAsDouble();
                } catch (RuntimeException e) {
                    // no number in it: a second
                }
                Thread.sleep((long) (Math.clamp(wait, 0.05, 60) * 1000) + 50);
                continue;
            }
            if (a.statusCode() / 100 != 2) throw new Refused(a.statusCode());
            return a.body() == null || a.body().isBlank() ? new JsonObject() : JsonParser.parseString(a.body());
        }
    }

    // ------------------------------------------------------------------ small things

    /** Channel names carry an emoji and a dot in front ("🐛・bug-reports"). */
    static String plain(String name) {
        return name.substring(name.lastIndexOf('\u30fb') + 1).strip();
    }

    private static String text(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
    }

    private static JsonArray list(JsonObject... all) {
        JsonArray a = new JsonArray();
        for (JsonObject o : all) a.add(o);
        return a;
    }

    private static JsonArray row(JsonObject... buttons) {
        JsonObject r = new JsonObject();
        r.addProperty("type", 1);
        r.add("components", list(buttons));
        return list(r);
    }

    private static JsonObject button(int style, String id, String label, String emoji) {
        JsonObject b = new JsonObject(), e = new JsonObject();
        e.addProperty("name", emoji);
        b.addProperty("type", 2);
        b.addProperty("style", style);
        b.addProperty("custom_id", "sky:" + id);
        b.addProperty("label", label);
        b.add("emoji", e);
        return b;
    }

    private static JsonObject embed(String title, @Nullable String text, int color) {
        JsonObject e = new JsonObject();
        e.addProperty("title", title);
        if (text != null) e.addProperty("description", text);
        e.addProperty("color", color);
        return e;
    }

    private static JsonObject mentions(List<String> users, List<String> roles) {
        JsonObject m = new JsonObject();
        m.add("parse", new JsonArray());
        JsonArray u = new JsonArray(), r = new JsonArray();
        users.forEach(u::add);
        roles.forEach(r::add);
        if (!users.isEmpty()) m.add("users", u);
        if (!roles.isEmpty()) m.add("roles", r);
        return m;
    }

    @Nullable
    private JsonObject read(String name) {
        try {
            Path f = dir.resolve(name);
            return Files.exists(f) ? JsonParser.parseString(Files.readString(f, StandardCharsets.UTF_8)).getAsJsonObject() : null;
        } catch (Exception e) {
            log.accept("Discord tickets: could not read " + name + "; is a comma or a quote missing?");
            return new JsonObject();   // never written over: Sam can repair it
        }
    }

    private synchronized void write(String name, JsonObject o) {
        try {
            Files.createDirectories(dir);
            Path f = dir.resolve(name), tmp = dir.resolve(name + ".tmp");
            Files.writeString(tmp, ModJson.GSON.toJson(o), StandardCharsets.UTF_8);
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            log.accept("Discord tickets: could not save " + name);
        }
    }

    /** Apart from ModIO, which needs the server. */
    private static final class ModJson {
        static final com.google.gson.Gson GSON = new com.google.gson.GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    }
}
