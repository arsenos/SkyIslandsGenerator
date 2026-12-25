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
        ModBans.put(new ModBans.Ban("Sam", later, "Mod", ""));
        check("a Moderator's ban is found, in any case", ModBans.get("sam") != null);
        ModIO.flush();
        ModBans.install(dir);   // as after a restart
        check("the ban is still there after a restart", ModBans.get("Sam") != null);
        check("a name that only starts the same is not a match", ModBans.get("Sa") == null);
        ModBans.remove("Sam");
        check("removed: not found", ModBans.get("Sam") == null);
        ModBans.put(new ModBans.Ban("Old", System.currentTimeMillis() - 1, "Mod", ""));
        check("an ended ban is not kept", ModBans.get("Old") == null);
        check("a ban nobody gave is not found", ModBans.get("Nobody") == null);

        // last session, B2: an operator's new ban isn't the Moderator's to end
        long now = System.currentTimeMillis(), week = now + 7 * 86_400_000L;
        ModBans.Ban mine = new ModBans.Ban("Sam", week, "Mod", "");
        check("same end time: the Moderator may end it", ModBans.refusal(mine, week) == null && ModBans.refusal(mine, week + 900) == null);
        check("an operator gave 30 days: refused", ModBans.refusal(mine, now + 30 * 86_400_000L) != null);
        check("an operator made it shorter: refused", ModBans.refusal(mine, now + 86_400_000L) != null);
        check("an operator made it permanent: refused", ModBans.refusal(mine, ModBans.FOREVER) != null);
        check("the list can't be read: refused", ModBans.refusal(mine, null).contains("can't be read"));
        check("not banned any more: told so", ModBans.refusal(mine, ModBans.NOT_BANNED).contains("isn't banned any more"));
        check("no EssentialsPlus here: the end can't be read", ModBans.banEnd("Sam", "") == null);
        dir = Files.createTempDirectory("sky-mod-test2");   // its own folder: an earlier save may still be writing in the first
        Files.writeString(dir.resolve("mod-tempbans.json"), "{\"Lee\":{\"name\":\"Lee\",\"until\":" + week + ",\"by\":\"Mod\"}}");
        ModBans.install(dir);
        check("a list saved before the uuid was kept is still read", ModBans.get("lee") != null && ModBans.get("Lee").uuid().isEmpty());

        // B8: "Banned" only when it's true
        check("listed as banned", ModCommand.banWorked(true, true, false));
        check("listed as not banned", !ModCommand.banWorked(false, true, true));
        check("no answer and still here: not banned", !ModCommand.banWorked(null, true, false));
        check("no answer but gone: banned", ModCommand.banWorked(null, true, true));
        check("no answer and the command failed: not banned", !ModCommand.banWorked(null, false, true));
        // the reason, through Hytale's own command reader
        var words = com.hypixel.hytale.server.core.command.system.Tokenizer.parseArguments(
                "kick Sam" + ModCommand.reasonArgument(ModCommand.cleanReason("don't \"grief\", please")), null);
        check("the reason stays one piece: " + words, words.size() == 3 && words.get(2).equals("--reason=\"don't grief, please\""));
        check("no reason: nothing added", ModCommand.reasonArgument("").isEmpty());

        // B4: a timer that comes a few ms early is set again
        check("mute over: lift", VoiceMute.stillMuted(1_000L, 1_000L) == -1 && VoiceMute.stillMuted(null, 1_000L) == -1);
        check("clock 5 ms behind: again soon, never 0", VoiceMute.stillMuted(1_005L, 1_000L) > 5 && VoiceMute.stillMuted(1_005L, 1_000L) < 100);
        check("until unmuted: no timer", VoiceMute.stillMuted(Long.MAX_VALUE, 1_000L) == Long.MAX_VALUE);

        // B9: the name box
        check("quotes go", com.skyislands.social.Visits.withoutQuotes(" \"My  Island\" ").equals("My Island"));
        check("French and curly quotes go", com.skyislands.social.Visits.withoutQuotes("« L’Auberge »").equals("L'Auberge")
                && com.skyislands.social.Visits.withoutQuotes("\u201cSky\u201d").equals("Sky"));
        check("' inside a name stays, around it goes", com.skyislands.social.Visits.withoutQuotes("'Sam's Isle'").equals("Sam's Isle"));
        words = com.hypixel.hytale.server.core.command.system.Tokenizer.parseArguments("island name " + "Chez 'Bob d'Or".replace("'", "\\'"), null);
        check("a ' in front of a word is safe in the command", words != null && String.join(" ", words).equals("island name Chez 'Bob d'Or"));

        System.out.println(failures == 0 ? "all ok" : failures + " failed");
        if (failures != 0) System.exit(1);
    }
}
