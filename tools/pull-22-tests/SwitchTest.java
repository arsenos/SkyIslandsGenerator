package com.skyislands.moderation;

import com.skyislands.protect.IslandFlags;
import com.skyislands.ui.Wanted;

import java.nio.file.*;

/** Pull #47: a key that switches something counts once, however often the game sends the press. */
public class SwitchTest {

    static int failures;

    static void check(String what, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) failures++;
    }

    public static void main(String[] args) throws Exception {
        check("a key asks for the other way than it is", Wanted.key("flag", "PVP", true).equals("flag:PVP:off") && Wanted.key("flag", "PVP", false).equals("flag:PVP:on"));
        check("read back, also with : in the name", new Wanted("a:1:2", true).equals(Wanted.read("tick", Wanted.key("tick", "a:1:2", false))));
        check("anything else is not a switch", Wanted.read("flag", "flag:PVP") == null && Wanted.read("flag", "flag:on") == null && Wanted.read("flag", "tab:perms") == null && Wanted.read("flag", "") == null && Wanted.read("flag", "tick:x:on") == null);

        Path dir = Files.createTempDirectory("switch");
        IslandFlags flags = IslandFlags.load(dir.resolve("flags.json"));
        boolean good = true;
        for (IslandFlags.Flag f : IslandFlags.Flag.values()) for (int times = 1; times <= 4; times++) for (int round = 0; round < 2; round++) {
            boolean now = flags.get("isle", f);
            String press = Wanted.key("flag", f.name(), now);
            for (int i = 0; i < times; i++) {
                Wanted w = Wanted.read("flag", press);
                flags.set("isle", IslandFlags.Flag.valueOf(w.what()), w.on());
            }
            good &= flags.get("isle", f) == !now;
        }
        check("every visitor switch, sent 1 to 4 times, on and off", good);

        IslandTrust.load(dir);
        IslandTrust.addChestPlayer("isle", "friend", "Friend");
        boolean chest = true;
        for (int times = 1; times <= 4; times++) for (boolean on : new boolean[]{true, false}) {
            for (int i = 0; i < times; i++) IslandTrust.setChest("isle", "friend", 1, 2, 3, on);
            chest &= IslandTrust.chestsOf("isle", "friend").size() == (on ? 1 : 0);
        }
        check("a chest tick, sent 1 to 4 times, on and off", chest);

        String src = "src/main/java/com/skyislands/";
        String music = Files.readString(Path.of(src + "music/MusicPage.java"));
        check("no page says 'the other way' any more", !music.contains("= !me.musicOff") && !Files.readString(Path.of(src + "command/IslandSettingsPage.java")).contains("= !IslandFlags") && !Files.readString(Path.of(src + "command/IslandChestsPage.java")).contains("toggleChest"));
        check("Island music: Off for me mutes, On for me brings it back", music.contains("\"#Quiet\", new EventData().append(Data.KEY_ACTION, \"quiet:me:on\")") && music.contains("\"#QuietOff\", new EventData().append(Data.KEY_ACTION, \"quiet:me:off\")")
                && Files.readString(Path.of("src/main/resources/Common/UI/Custom/Pages/SkyIslands/MusicPage.ui")).contains("#QuietOff { @Text = \"On for me\""));
        System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }
}
