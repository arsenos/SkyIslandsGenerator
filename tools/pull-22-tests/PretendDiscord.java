import com.sun.net.httpserver.*;
import java.io.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.KeyStore;
import java.util.*;
import java.util.regex.*;
import javax.net.ssl.*;

/**
 * A pretend Discord for a test server, on this PC only. The mod runs unchanged: the test server's Java is told that
 * discord.com is this PC and trusts a throwaway certificate. How to run: README.md.
 * It keeps each channel's messages in memory and writes every request to a file, one line each.
 * Args: certificate file, its throwaway password, log file, port.
 */
public class PretendDiscord {
    public static void main(String[] a) throws Exception {
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(Path.of(a[0]))) {
            ks.load(in, a[1].toCharArray());
        }
        KeyManagerFactory km = KeyManagerFactory.getInstance("PKIX");
        km.init(ks, a[1].toCharArray());
        SSLContext ssl = SSLContext.getInstance("TLS");
        ssl.init(km.getKeyManagers(), null, null);
        HttpsServer s = HttpsServer.create(new InetSocketAddress("127.0.0.1", Integer.parseInt(a[3])), 0);
        s.setHttpsConfigurator(new HttpsConfigurator(ssl));
        Path log = Path.of(a[2]);
        Map<String, String> messages = new LinkedHashMap<>();
        int[] next = {1000};
        s.createContext("/", x -> {
            String body = new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String path = x.getRequestURI().getPath(), method = x.getRequestMethod(), out = "{}";
            Matcher m = Pattern.compile("/api/webhooks/\\d+/([A-Za-z-]+)(?:/messages/(\\d+))?").matcher(path);
            int code = 404;
            String channel = "?";
            synchronized (messages) {
                if (m.matches()) {
                    channel = m.group(1);
                    if (method.equals("POST")) {
                        String id = "" + next[0]++;
                        messages.put(channel + "/" + id, body);
                        out = "{\"id\":\"" + id + "\"}";
                        code = 200;
                    } else if (method.equals("PATCH") && messages.containsKey(channel + "/" + m.group(2))) {
                        messages.put(channel + "/" + m.group(2), body);
                        code = 200;
                    } else {
                        out = "{\"code\":10008}";
                    }
                }
                Files.writeString(log, code + " " + method + " " + channel + " " + body + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            }
            byte[] o = out.getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(code, o.length);
            x.getResponseBody().write(o);
            x.close();
        });
        s.start();
        System.out.println("listening on 127.0.0.1:" + a[3]);
    }
}
