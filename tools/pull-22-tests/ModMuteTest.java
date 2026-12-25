package com.skyislands.moderation;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/**
 * Pull #22, items 6 to 13: name checks, the reason clean-up, the chat mute as the voice's source, and the Moderator's
 * saved temporary bans (they survive a restart). No server needed.
 */
public class ModMuteTest {

    private static int failures;

    static void check(String name, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + name);
        if (!ok) failures++;
    }

    public static void main(String[] args) throws Exception {
        check("one plain name", ModCommand.plainName("Sam"));
        check("name with _ and digits", ModCommand.plainName("Sam_1"));
        check("name with accents", ModCommand.plainName("Éloïse"));
        check("name with a dot or a dash inside", ModCommand.plainName("a.b-c"));
        check("a space is refused", !ModCommand.plainName("Sam Smith"));
        check("quotes are refused", !ModCommand.plainName("\"Sam\""));
        check("a dash in front is refused", !ModCommand.plainName("-Sam"));
        check("a line break is refused", !ModCommand.plainName("Sam\nX"));
        check("empty is refused", !ModCommand.plainName(""));
        check("null is refused", !ModCommand.plainName(null));
        check("a name of 33 characters is refused", !ModCommand.plainName("a".repeat(33)));

        check("reason: quotes, backslash, < > and line breaks go",
                ModCommand.cleanReason("say \"hi\" \\ <b>\nthere\u0007").equals("say hi b there"));
        check("reason: nothing gives an empty text", ModCommand.cleanReason(null).isEmpty());
        check("reason: 120 characters at most", ModCommand.cleanReason("x".repeat(200)).length() <= 120);

        // chat mutes decide the voice's state: a running chat mute is seen by the voice timers
        UUID a = UUID.randomUUID();
        ChatFilter.mute(a.toString(), "Sam", 10);
        check("a timed chat mute is active", ChatFilter.muteActive(a.toString()));
        check("it is in the active list", ChatFilter.activeMutes().containsKey(a.toString()));
        ChatFilter.unmute(a.toString());
        check("unmuted: not active", !ChatFilter.muteActive(a.toString()));
        UUID b = UUID.randomUUID();
        ChatFilter.mute(b.toString(), "Lee", 0);
        check("a mute until unmuted is active", ChatFilter.muteActive(b.toString()));
        ChatFilter.unmute(b.toString());

        // the Moderator's temporary bans: kept in a file, and ended only when they're the Moderator's
        Path dir = Files.createTempDirectory("sky-mod-test");
        ModBans.install(dir);
        long later = System.currentTimeMillis() + 60_000L;
        ModBans.put(new ModBans.Ban("Sam", later, "Mod"));
        check("a Moderator's ban is found, in any case", ModBans.get("sam") != null);
        ModIO.flush();
        ModBans.install(dir);   // as after a restart
        check("the ban is still there after a restart", ModBans.get("Sam") != null);
        check("a name that only starts the same is not a match", ModBans.get("Sa") == null);
        ModBans.remove("Sam");
        check("removed: not found", ModBans.get("Sam") == null);
        ModBans.put(new ModBans.Ban("Old", System.currentTimeMillis() - 1, "Mod"));
        check("an ended ban is not kept", ModBans.get("Old") == null);
        check("a ban nobody gave is not found", ModBans.get("Nobody") == null);

        System.out.println(failures == 0 ? "all ok" : failures + " failed");
        if (failures != 0) System.exit(1);
    }
}
