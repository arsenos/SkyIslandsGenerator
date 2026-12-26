package com.skyislands.social;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Pull #39: the best voted islands on a pretend Discord. */
public final class BestVotedTest {
    static final List<String> CALLS = new ArrayList<>(), BODIES = new ArrayList<>(), LOG = new ArrayList<>();
    static volatile int answer = 200;

    static void check(boolean ok, String what) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
    }

    public static void main(String[] a) throws Exception {
        HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        s.createContext("/", x -> {
            CALLS.add(x.getRequestMethod() + " " + x.getRequestURI());
            BODIES.add(new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] out = (answer == 200 || x.getRequestMethod().equals("POST") ? "{\"id\":\"" + (100 + CALLS.size()) + "\"}" : "{\"code\":10008}").getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(x.getRequestMethod().equals("PATCH") ? answer : 200, out.length);
            x.getResponseBody().write(out);
            x.close();
        });
        s.start();
        try {
            Path dir = Files.createTempDirectory("best"), file = dir.resolve(BestVotedPost.LINK_FILE);
            BestVotedPost post = new BestVotedPost(file, LOG::add, Pattern.compile("http://127\\.0\\.0\\.1:\\d+/hook-\\w+"));
            List<BestVotedPost.Place> one = List.of(new BestVotedPost.Place("Sam*s", "L'\u00eele", "A_b", 1, new byte[]{1, 2, 3}), new BestVotedPost.Place("Two", "Deux", "Bob", 3, null));
            check(post.sync(one, "Harbor", "Port") == 0 && CALLS.isEmpty() && Files.exists(file), "without links nothing is sent, and the file to fill in is there");
            JsonObject o = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            for (String l : FeaturePosts.LANGS) o.addProperty("webhook_" + l, "http://127.0.0.1:" + s.getAddress().getPort() + "/hook-" + l);
            Files.writeString(file, o.toString());
            check(post.sync(one, "Harbor", "Port") == 2 && CALLS.stream().allMatch(c -> c.startsWith("POST")), "one new post per language");
            check(BODIES.get(0).contains("Harbor") && !BODIES.get(0).contains("Port") && BODIES.get(1).contains("Port") && !BODIES.get(1).contains("Harbor"), "never both languages in one channel");
            check(BODIES.get(0).contains("filename=\"island-1.png\"") && !BODIES.get(0).contains("filename=\"island-2.png\""), "only the pictures there are");
            check(BODIES.get(0).contains("Sam\\\\*s") && BODIES.get(0).contains("A\\\\_b"), "a name can't change how the post looks");
            check(post.sync(one, "Harbor", "Port") == 0 && CALLS.size() == 2, "no change, nothing sent");
            List<BestVotedPost.Place> other = List.of(new BestVotedPost.Place("Sam*s", "L'\u00eele", "A_b", 1, new byte[]{9}), one.get(1));
            check(post.sync(other, "Harbor", "Port") == 2 && CALLS.get(2).equals("PATCH /hook-en/messages/101"), "a new picture edits the same post");
            answer = 404;
            check(post.sync(one, "Harbor", "Port") == 2 && CALLS.stream().filter(c -> c.startsWith("POST")).count() == 4, "a deleted post comes back");
            answer = 200;
            check(post.sync(List.of(), "Harbor", "Port") == 2 && BODIES.getLast().contains("Aucun vote"), "a new week without votes says so");
            check(LOG.stream().noneMatch(l -> l.contains("http")), "the log never holds a link");
            Files.writeString(file, "{broken");
            boolean told = false;
            try {
                post.sync(one, "x", "y");
            } catch (java.io.IOException e) {
                told = true;
            }
            check(told && Files.readString(file).equals("{broken"), "a broken file is never written over");
        } finally {
            s.stop(0);
        }
    }
}
