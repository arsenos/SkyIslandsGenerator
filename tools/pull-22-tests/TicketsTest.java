// Pull #38: the Discord ticket bot against a pretend Discord on this PC. Every line it prints must start with "ok".
package com.skyislands.moderation;

import com.google.gson.*;
import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;

public class TicketsTest {
    static final String TOKEN = "SECRETTOKEN";
    static final List<String[]> calls = new CopyOnWriteArrayList<>();
    static final List<String> logs = new CopyOnWriteArrayList<>(), told = new CopyOnWriteArrayList<>();
    static final BlockingQueue<JsonObject> heard = new LinkedBlockingQueue<>();
    static final Set<String> messages = ConcurrentHashMap.newKeySet();
    static volatile Socket line;
    static volatile int connections, closeWith, refuseThreads, slow;
    static int next = 100;

    static void ok(String n, boolean b) {
        System.out.println((b ? "ok   " : "FAIL ") + n);
    }

    static boolean soon(Callable<Boolean> c) throws Exception {
        for (int i = 0; i < 400; i++) {
            if (c.call()) return true;
            Thread.sleep(25);
        }
        return false;
    }

    static List<String[]> to(String method, String path) {
        return calls.stream().filter(c -> c[0].equals(method) && c[1].matches(path)).toList();
    }

    public static void main(String[] a) throws Exception {
        HttpServer web = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        web.createContext("/", x -> {
            String body = new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8), p = x.getRequestURI().getPath(), m = x.getRequestMethod(), out = "{}";
            int code = 200;
            if (!("Bot " + TOKEN).equals(x.getRequestHeaders().getFirst("Authorization"))) code = 401;
            else if (slow > 0) {
                slow--;
                code = 429;
                out = "{\"retry_after\":0.05}";
            } else if (p.equals("/users/@me/guilds")) out = "[{\"id\":\"1\"}]";
            else if (p.equals("/guilds/1/channels")) out = "[{\"id\":\"9\",\"type\":4,\"name\":\"bug-reports\"},{\"id\":\"11\",\"type\":0,\"name\":\"🐛・bug-reports\"},{\"id\":\"12\",\"type\":0,\"name\":\"🐛・bogues\"},"
                    + "{\"id\":\"13\",\"type\":0,\"name\":\"🚨・player-reports\"},{\"id\":\"14\",\"type\":0,\"name\":\"🚨・signalements\"}]";
            else if (p.equals("/guilds/1/roles")) out = "[{\"id\":\"1\",\"name\":\"@everyone\"},{\"id\":\"21\",\"name\":\"Moderator\"},{\"id\":\"22\",\"name\":\"Admin\"},{\"id\":\"23\",\"name\":\"Player\"}]";
            else if (p.matches("/channels/\\d+/threads")) {
                if (refuseThreads > 0) {
                    refuseThreads--;
                    code = 403;
                } else out = "{\"id\":\"777\"}";
            } else if (m.equals("POST") && p.matches("/channels/\\d+/messages")) {
                String id = "" + next++;
                messages.add(p + "/" + id);
                out = "{\"id\":\"" + id + "\"}";
            } else if (p.matches("/channels/\\d+/messages/\\d+") && !messages.contains(p)) code = 404;
            else if (p.endsWith("/callback") || m.equals("PUT")) {
                code = 204;
                out = "";
            }
            if (code != 429) calls.add(new String[]{m, p, body, "" + code});
            byte[] o = out.getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(code, o.length == 0 ? -1 : o.length);
            if (o.length > 0) x.getResponseBody().write(o);
            x.close();
        });
        web.start();
        ServerSocket gate = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
        Thread.startVirtualThread(() -> {
            while (true) {
                try {
                    Socket s = gate.accept();
                    Thread.startVirtualThread(() -> serve(s));
                } catch (IOException e) {
                    return;
                }
            }
        });
        String api = "http://127.0.0.1:" + web.getAddress().getPort(), gw = "ws://127.0.0.1:" + gate.getLocalPort();
        Path dir = Files.createTempDirectory("tickets");
        Path file = dir.resolve(DiscordTickets.FILE);

        ok("no token: off, and the file to fill in is there", !new DiscordTickets(dir, api, gw, logs::add, told::add).start() && Files.readString(file).contains("\"botToken\": \"\""));
        ok("nothing was sent", calls.isEmpty() && connections == 0);

        Files.writeString(file, Files.readString(file).replace("\"botToken\": \"\"", "\"botToken\": \" Bot " + TOKEN + " \""));
        slow = 1;
        DiscordTickets t = new DiscordTickets(dir, api, gw, logs::add, told::add);
        ok("with a token: starts", t.start());
        JsonObject hello = heard.poll(10, TimeUnit.SECONDS);
        while (hello != null && hello.get("op").getAsInt() != 2) hello = heard.poll(10, TimeUnit.SECONDS);
        ok("says who it is, and listens to nothing", hello != null && hello.getAsJsonObject("d").get("token").getAsString().equals(TOKEN) && hello.getAsJsonObject("d").get("intents").getAsInt() == 0);
        ok("one post per language, in the channels with the right names (after a 'too fast')", soon(() -> to("POST", "/channels/1[12]/messages").size() == 2 && List.copyOf(logs).stream().anyMatch(l -> l.contains("on: buttons in 2"))));
        String en = to("POST", "/channels/11/messages").get(0)[2], fr = to("POST", "/channels/12/messages").get(0)[2];
        ok("the post has the two buttons, each in its language", en.contains("Report a bug") && en.contains("Report a player") && !en.contains("Signaler") && fr.contains("Signaler un bogue") && fr.contains("Signaler un joueur") && !fr.contains("Report"));
        ok("still there: heartbeats", soon(() -> heard.stream().anyMatch(h -> h.get("op").getAsInt() == 1)));

        press("sky:bug:en", 3, "11", "501", "sam", null);
        ok("a button opens its form", soon(() -> to("POST", "/interactions/.*").size() == 1));
        JsonObject form = JsonParser.parseString(to("POST", "/interactions/.*").get(0)[2]).getAsJsonObject();
        ok("the form is one Discord takes", form.get("type").getAsInt() == 9);
        for (String k : new String[]{"bug", "player"}) for (boolean f : new boolean[]{false, true}) {
            JsonObject d = DiscordTickets.form(k, f);
            boolean fits = d.get("title").getAsString().length() <= 45 && d.getAsJsonArray("components").size() <= 5;
            for (JsonElement r : d.getAsJsonArray("components")) {
                JsonObject q = r.getAsJsonObject().getAsJsonArray("components").get(0).getAsJsonObject();
                fits &= q.get("label").getAsString().length() <= 45 && (!q.has("placeholder") || q.get("placeholder").getAsString().length() <= 100);
            }
            ok("form " + k + (f ? " fr" : " en") + ": at most 5 questions, each within Discord's 45 letters", fits);
        }

        calls.clear();
        press("sky:player:fr", 5, "12", "502", "lea", Map.of("who", "Tomo", "what", "A brisé mon pont", "when", "Hier", "more", ""));
        ok("a sent form ends in an answer", soon(() -> to("PATCH", "/webhooks/.*").size() == 1));
        JsonObject th = JsonParser.parseString(to("POST", "/channels/12/threads").get(0)[2]).getAsJsonObject();
        ok("a private thread that nobody can invite others to", th.get("type").getAsInt() == 12 && !th.get("invitable").getAsBoolean() && th.get("name").getAsString().equals("joueur-1-lea"));
        ok("the sender is let in", to("PUT", "/channels/777/thread-members/502").size() == 1);
        String first = to("POST", "/channels/777/messages").get(0)[2];
        ok("the ticket has the answers and calls the staff, no empty ones", first.contains("Tomo") && first.contains("A brisé mon pont") && first.contains("<@&21>") && first.contains("<@&22>") && !first.contains("<@&23>") && !first.contains("Lien vidéo"));
        ok("only the staff and the sender can be pinged", first.contains("\"parse\": []"));
        ok("the staff's channel of that language hears of it", to("POST", "/channels/14/messages").size() == 1 && to("POST", "/channels/13/messages").isEmpty());
        ok("the answer is only for the sender, with a link", to("POST", "/interactions/.*").get(0)[2].contains("64") && to("PATCH", "/webhooks/.*").get(0)[2].contains("<#777>"));
        ok("the staff in the game hears of it", told.size() == 1 && told.get(0).contains("#1") && told.get(0).contains("lea"));

        calls.clear();
        press("sky:bug:en", 5, "11", "501", "sam", Map.of("what", "@everyone it broke", "expected", "no", "again", "jump", "when", "now", "more", ""));
        ok("a bug: a ticket, but not in the staff's player channel", soon(() -> to("PATCH", "/webhooks/.*").size() == 1) && to("POST", "/channels/1[34]/messages").isEmpty() && to("POST", "/channels/11/threads").get(0)[2].contains("bug-2-sam"));
        calls.clear();
        press("sky:close:en", 3, "777", "501", "sam", null);
        ok("close: locked and put away", soon(() -> to("PATCH", "/channels/777").size() == 1) && to("PATCH", "/channels/777").get(0)[2].contains("\"locked\": true"));
        calls.clear();
        refuseThreads = 1;
        press("sky:bug:fr", 5, "12", "503", "max", Map.of("what", "x", "expected", "y", "again", "z", "when", "w", "more", ""));
        ok("Discord refuses the ticket: the sender hears it", soon(() -> to("PATCH", "/webhooks/.*").size() == 1) && to("PATCH", "/webhooks/.*").get(0)[2].contains("pu être créé") && logs.get(logs.size() - 1).contains("403"));
        calls.clear();
        for (int i = 0; i < 7; i++) press("sky:bug:en", 5, "11", "504", "spam", Map.of("what", "x", "expected", "y", "again", "z", "when", "w", "more", ""));
        ok("five tickets an hour each, then a kind no", soon(() -> to("POST", "/interactions/.*").size() == 7) && soon(() -> to("PATCH", "/webhooks/.*").size() == 5) && to("POST", "/channels/11/threads").size() == 5);
        press("other:thing", 3, "11", "501", "sam", null);

        calls.clear();
        int before = connections;
        line.close();
        ok("the line breaks: it comes back by itself", soon(() -> connections == before + 1) && soon(() -> to("GET", "/channels/12/messages/\\d+").size() == 1));
        ok("...without a second post", to("POST", "/channels/1[12]/messages").isEmpty());
        t.stop();

        calls.clear();
        DiscordTickets again = new DiscordTickets(dir, api, gw, logs::add, told::add);
        again.start();
        ok("next start: the same posts, no new ones", soon(() -> to("GET", "/channels/12/messages/\\d+").size() == 1) && to("POST", ".*").isEmpty());
        again.stop();
        calls.clear();
        messages.removeIf(k -> k.startsWith("/channels/11/"));
        DiscordTickets third = new DiscordTickets(dir, api, gw, logs::add, told::add);
        third.start();
        ok("a deleted post comes back, once", soon(() -> to("GET", "/channels/12/messages/\\d+").size() == 1) && to("POST", "/channels/1[12]/messages").size() == 1);
        third.stop();

        closeWith = 4004;
        int c = connections;
        DiscordTickets wrong = new DiscordTickets(dir, api, gw, logs::add, told::add);
        wrong.start();
        ok("a wrong token: says so", soon(() -> logs.stream().anyMatch(l -> l.contains("is wrong"))));
        Thread.sleep(6000);
        ok("...and doesn't keep trying", connections == c + 1);
        wrong.stop();
        ok("the token is never in the log", logs.stream().noneMatch(l -> l.contains(TOKEN)));
        System.exit(0);
    }

    static void press(String id, int type, String channel, String who, String name, Map<String, String> answers) throws IOException {
        JsonObject d = new JsonObject(), data = new JsonObject(), member = new JsonObject(), user = new JsonObject(), m = new JsonObject();
        data.addProperty("custom_id", id);
        if (answers != null) {
            JsonArray rows = new JsonArray();
            answers.forEach((k, v) -> {
                JsonObject q = new JsonObject(), r = new JsonObject();
                q.addProperty("custom_id", k);
                q.addProperty("value", v);
                JsonArray one = new JsonArray();
                one.add(q);
                r.add("components", one);
                rows.add(r);
            });
            data.add("components", rows);
        }
        user.addProperty("id", who);
        user.addProperty("username", name);
        member.add("user", user);
        d.addProperty("id", "900");
        d.addProperty("token", "itok");
        d.addProperty("application_id", "800");
        d.addProperty("type", type);
        d.addProperty("channel_id", channel);
        d.add("member", member);
        d.add("data", data);
        m.addProperty("op", 0);
        m.addProperty("s", 5);
        m.addProperty("t", "INTERACTION_CREATE");
        m.add("d", d);
        frame(line, 1, m.toString().getBytes(StandardCharsets.UTF_8));
    }

    /** A WebSocket server for one line, just enough of it. */
    static void serve(Socket s) {
        try {
            DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream()));
            String key = "";
            for (String l; !(l = read(in)).isEmpty(); ) if (l.toLowerCase().startsWith("sec-websocket-key:")) key = l.substring(18).trim();
            String accept = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes()));
            s.getOutputStream().write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: " + accept + "\r\n\r\n").getBytes());
            line = s;
            connections++;
            frame(s, 1, "{\"op\":10,\"d\":{\"heartbeat_interval\":300}}".getBytes());
            while (true) {
                int op = in.readUnsignedByte() & 15, n = in.readUnsignedByte() & 127;
                if (n == 126) n = in.readUnsignedShort();
                byte[] mask = in.readNBytes(4), b = in.readNBytes(n);
                for (int i = 0; i < n; i++) b[i] ^= mask[i & 3];
                if (op != 1) {
                    if (op == 8) s.close();
                    continue;
                }
                JsonObject m = JsonParser.parseString(new String(b, StandardCharsets.UTF_8)).getAsJsonObject();
                heard.add(m);
                if (m.get("op").getAsInt() == 1) frame(s, 1, "{\"op\":11}".getBytes());
                if (m.get("op").getAsInt() == 2) {
                    if (closeWith > 0) frame(s, 8, new byte[]{(byte) (closeWith >> 8), (byte) closeWith});
                    else frame(s, 1, "{\"op\":0,\"s\":1,\"t\":\"READY\",\"d\":{}}".getBytes());
                }
            }
        } catch (Exception e) {
            // the line is closed
        }
    }

    static String read(InputStream in) throws IOException {
        StringBuilder b = new StringBuilder();
        for (int c; (c = in.read()) >= 0 && c != '\n'; ) if (c != '\r') b.append((char) c);
        return b.toString();
    }

    static synchronized void frame(Socket s, int op, byte[] b) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(128 | op);
        if (b.length < 126) o.write(b.length);
        else {
            o.write(126);
            o.write(b.length >> 8);
            o.write(b.length & 255);
        }
        o.write(b);
        s.getOutputStream().write(o.toByteArray());
        s.getOutputStream().flush();
    }
}
