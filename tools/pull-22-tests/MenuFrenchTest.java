import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/**
 * French inside the menu files. FrenchTest reads the Java; a text written in a .ui file only turns French when the Java
 * sets it again. This finds the ones it never sets, and the ones without a French line. Run from the repo's folder.
 */
public class MenuFrenchTest {
    /** Staff pages, in English on purpose. */
    static final Set<String> STAFF = Set.of("Checklist.ui", "ChecklistRow.ui", "ChecklistCat.ui");
    /** Both languages at once on purpose. */
    static final Set<String> BOTH = Set.of("LanguagePage.ui");

    /** Always set from Java with both languages side by side there, not through Fr (looked at by hand, Dec 25, 2026). */
    static final Set<String> INLINE = Set.of("#ScaleLabel", "#InfoTitle", "#Info", "#Tab0", "#Tab0On", "#Tab1", "#Tab1On", "#Tab2", "#Tab2On", "#ShopTitle");

    public static void main(String[] args) throws Exception {
        StringBuilder all = new StringBuilder();
        try (var s = Files.walk(Path.of("src/main/java"))) {
            for (Path p : s.filter(x -> x.toString().endsWith(".java")).toList()) all.append(Files.readString(p)).append('\n');
        }
        String java = all.toString();
        Set<String> french = new HashSet<>();
        for (String f : new String[]{"fr-ui.txt", "fr-messages.txt"}) {
            for (String l : Files.readAllLines(Path.of("src/main/resources/lang", f))) {
                int at = l.indexOf(" => ");
                if (at > 0) french.add(l.substring(0, at));
            }
        }
        Pattern text = Pattern.compile("(?:@Text = |(?<![@A-Za-z])(?:Placeholder)?Text: )\"([^\"]*\\p{L}{2}[^\"]*)\"");
        Pattern id = Pattern.compile("(#\\w+)\\s*\\{");
        int seen = 0, bad = 0;
        try (var s = Files.list(Path.of("src/main/resources/Common/UI/Custom/Pages/SkyIslands"))) {
            for (Path p : s.filter(x -> x.toString().endsWith(".ui")).sorted().toList()) {
                String name = p.getFileName().toString();
                if (STAFF.contains(name) || BOTH.contains(name)) continue;
                String ui = Files.readString(p).replaceAll("(?m)//.*$", "");
                Matcher m = text.matcher(ui);
                while (m.find()) {
                    if (name.startsWith("Chat") && Arrays.stream(com.skyislands.social.ChatTab.values()).anyMatch(c -> c.label.equals(m.group(1)) || ("[" + c.label + "]").equals(m.group(1)))) continue;   // the chat's tabs and tags: Java writes ChatTab.french (ChatTabsTest)
                    seen++;
                    // the nearest element that is still open where this text stands
                    int depth = 0, open = -1;
                    for (int i = m.start() - 1; i >= 0; i--) {
                        char c = ui.charAt(i);
                        if (c == '}') depth++;
                        else if (c == '{' && depth-- == 0) { open = i; break; }
                    }
                    String head = open < 0 ? "" : ui.substring(Math.max(0, open - 80), open + 1);
                    head = head.substring(Math.max(head.lastIndexOf(';'), Math.max(head.lastIndexOf('}'), head.lastIndexOf('{', head.length() - 2))) + 1);
                    Matcher i = id.matcher(head);
                    String who = i.find() ? i.group(1) : null, t = m.group(1), why = null;
                    String base = who == null ? null : who.replaceAll("On$", "").replaceAll("\\d$", "");   // #TabOn with #Tab; "#Tab" + i
                    if (who == null) why = "no id, so it can never change";
                    else if (!Pattern.compile("[\" ]" + base + "\\d?(On)?(\"|\\.(Placeholder)?Text\"| #Title\\.Text\")").matcher(java).find()) why = "never set from Java";
                    else if (!french.contains(t) && !((name.startsWith("IslandMap") || name.startsWith("Market")) && INLINE.contains(who)) && french.stream().noneMatch(f -> f.startsWith(t + ": ")) && !java.contains(": \"" + t + "\"")) why = "no French line";
                    if (why != null) {
                        bad++;
                        System.out.println("FAIL " + name + " " + who + " \"" + t + "\": " + why);
                    }
                }
            }
        }
        System.out.println((bad == 0 && seen > 100 ? "ok   " : "FAIL ") + seen + " menu texts checked, " + bad + " that stay English");
        System.exit(bad == 0 ? 0 : 1);
    }
}
