import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;

/**
 * Pictures of every other menu (Pull #24) with example rows, in English and in French, and a list of texts that don't fit.
 * java -cp [classes of the three tools] PagePreviews [folder] [page, or all] [scale]
 */
public class PagePreviews {

    static final Path UI = Path.of("src/main/resources/Common/UI/Custom/Pages/SkyIslands"), LANG = Path.of("src/main/resources/lang");
    static final String P = "Pages/SkyIslands/";
    static final Map<String, String> FR = new HashMap<>();
    static boolean fr;
    static UiPreview ui;
    static Path out;
    static double scale = 1;

    static String t(String en) {
        return fr ? FR.getOrDefault(en, en) : en;
    }

    /** Opens a page; in French every fixed text of the file that has an id is swapped, and named if it has no French. */
    static void open(String page) throws IOException {
        ui = new UiPreview(List.of(Path.of("src/main/resources/Common")), page.equals("CardsPage") || page.equals("MusicPage") ? 1440 : page.equals("IslandMenuPage") || page.equals("IslandListPage") ? 1500 : 1240, 1080);
        ui.append(P + page + ".ui");
        if (fr) french(page, "");
    }

    static void french(String file, String row) throws IOException {
        Matcher m = Pattern.compile("(?<!TextColor: )(#\\w+)[^\"{]*\\{[^{}\"]*?(?:@Text = |Text: )\"([^\"]{3,})\"").matcher(Files.readString(UI.resolve(file + ".ui")).replaceAll("//[^\n]*", ""));
        while (m.find()) {
            if (m.group(1).matches("#[0-9A-F]{6}")) continue;   // a color, not a part
            if (m.group(2).matches("\\[?(FR|EN|PARTY|ISLAND|PSST!|WORLD|ADMIN)]?") || m.group().contains("TooltipText")) continue;   // Pull #51: the same in both languages
            String f = FR.get(m.group(2));
            if (f == null) System.out.println("  " + file + " " + m.group(1) + " has no French: " + m.group(2));
            else ui.set(row + m.group(1) + (m.group(1).endsWith("Plate") ? " #Title" : "") + ".Text", f);
        }
    }

    static String row(String in, int i, String file) throws IOException {
        ui.append(in, P + file + ".ui");
        String r = in + "[" + i + "] ";
        if (fr) french(file, r);
        return r;
    }

    static void tab(String id, boolean on) {
        ui.set(id + ".Visible", !on).set(id + "On.Visible", on);
    }

    static void gear(String r, boolean on) {
        ui.set(r + "#Online.Visible", on).set(r + "#Away.Visible", !on);
    }

    static void key(String r, String id, String text, boolean red) {
        ui.set(r + id + (red ? "Red" : "") + ".Text", t(text)).set(r + id + (red ? "Red" : "") + ".Visible", true);
    }

    static void save(String name) throws IOException {
        String file = name + (fr ? " (French)" : "") + ".png";
        ui.save(out.resolve(file), scale, Previews.sky(1240, 1080));
        new LinkedHashSet<>(ui.problems).forEach(p -> System.out.println("  " + file + ": " + p));
        if (fr) new LinkedHashSet<>(ui.tight).forEach(p -> System.out.println("  small letters, " + file + ": " + p));
    }

    // ---------------------------------------------------------------- the pages
    static void settings() throws IOException {
        open("IslandSettingsPage");
        tab("#TabPerms", true);
        ui.set("#Title.Text", t("Permissions And Allies")).set("#Where.Text", "Puffrise Isle").set("#Hint.Text", t("What visitors can do here. Trusted players can always open doors and chests."));
        String[][] f = {{"Doors", "Visitors can open doors"}, {"Chests", "Visitors can open chests and other containers"}, {"PvP", "Players can hurt each other on this island"},
                {"Furniture", "Visitors can use lamps, switches and other furniture (seats always work)"}, {"Pick up items", "Visitors can pick up items dropped on this island"},
                {"Visits", "Anyone can /island visit (off: only players you trusted, at any level)"}};
        for (int i = 0; i < f.length; i++) {
            String r = row("#Rows", i, "IslandSettingsRow");
            boolean on = i == 0 || i == 3 || i == 5;
            ui.set(r + "#Name.Text", f[i][0]).set(r + "#Info.Text", t(f[i][1])).set(r + "#Value.Text", t(on ? "ON" : "OFF"));
            gear(r, on);
            key(r, "#A", on ? "Turn off" : "Turn on", on);
        }
        ui.set("#StatusText.Text", "Chests: OFF");
        save("settings 1 permissions");

        open("IslandSettingsPage");
        tab("#TabPerms", false);
        tab("#TabTrust", true);
        ui.set("#Title.Text", t("Permissions And Allies")).set("#Where.Text", "Puffrise Isle").set("#Hint.Text", t("Build = can build and open everything. Visit = can visit when the island is closed. Chests = only the chests you tick."));
        String[][] who = {{"Miri", "Trusted", "build"}, {"SableQuinn", "Trusted", "chests"}, {"Tomo", "Trusted", "visit"}, {"CloudBaker", "Online, not trusted", ""}, {"Pim", "Online, not trusted", ""}};
        for (int i = 0; i < who.length; i++) {
            String r = row("#Rows", i, "IslandSettingsRow");
            ui.set(r + "#Name.Text", who[i][0]).set(r + "#Info.Text", t(who[i][1])).set(r + "#Value.Text", who[i][2]);
            gear(r, i != 1);
            if (i < 3) {
                key(r, "#A", "Remove", true);
                key(r, "#B", i == 0 ? "Visit only" : "Build", i == 0);
                if (i > 0) key(r, "#C", "Chests", false);
            } else {
                key(r, "#A", "Build", false);
                key(r, "#B", "Visit", false);
                key(r, "#C", "Chests", false);
            }
        }
        save("settings 2 trusted");

        open("IslandSettingsPage");
        ui.set("#Tabs.Visible", false).set("#Frame.Anchor", java.util.Map.of("Width", 760.0, "Height", 500.0));
        ui.set("#Title.Text", t("Change name")).set("#Where.Text", "Puffrise Isle").set("#Hint.Text", t("The name shows to visitors. Remove name clears it."));
        ui.set("#NamePanel.Visible", true).set("#NameLabel.Text", t("Island name")).set("#NameInput.Value", "Puffrise Isle");
        save("settings 3 name");

        open("IslandSettingsPage");
        ui.set("#Tabs.Visible", false);
        ui.set("#Title.Text", t("Visitors")).set("#Where.Text", "Puffrise Isle").set("#Hint.Text", t("Kick sends someone to the Starter Lobby. Ban also keeps them away."));
        String[][] v = {{"h", "Here now"}, {"Miri", "On this island now"}, {"SableQuinn", "Kick them: are you sure?"}, {"h", "Last visits"}, {"Pim", "2 hours ago"}, {"h", "Banned"}, {"Tomo", "Banned from this island"}, {"h", "Online, not here"}, {"CloudBaker", "Online"}};
        for (int i = 0; i < v.length; i++) {
            if (v[i][0].equals("h")) {
                ui.set(row("#Rows", i, "SheetHead") + "#Title.Text", t(v[i][1]));
                continue;
            }
            String r = row("#Rows", i, "IslandSettingsRow");
            ui.set(r + "#Name.Text", v[i][0]).set(r + "#Info.Text", t(v[i][1]));
            gear(r, i != 4 && i != 6);
            if (i == 2) {
                key(r, "#A", "Yes, kick", true);
                key(r, "#B", "Cancel", false);
            } else if (i == 6) {
                key(r, "#A", "Unban", false);
            } else {
                if (i == 1) key(r, "#A", "Kick", true);
                key(r, "#B", "Ban", true);
            }
        }
        ui.set("#StatusText.Text", fr ? "Lark a été renvoyé à l'île de départ." : "Lark was sent to the Starter Lobby.");
        save("settings 4 visitors");
    }

    /** Pull #28: the pages for what could only be typed. */
    static void typed() throws IOException {
        open("StallPage");
        ui.set("#PageTitle.Text", fr ? "Mon kiosque n°4" : "My stall #4").set("#Tools.Visible", true).set("#PriceBar.Visible", true).set("#Unclaim.Visible", true);
        ui.set("#Hint.Text", fr ? "Ton kiosque n°4 : x 512 à 523, z -300 à -289 (à 24 blocs au nord-est de toi), à n'importe quelle hauteur." : "Your stall #4: x 512 to 523, z -300 to -289 (24 blocks north-east of you), any height.");
        ui.set("#ChestText.Text", t("Put what you sell in your chest, type a price, then press Set price next to the item.")).set("#PriceInput.Value", "25");
        ui.set("#MoneyText.Text", fr ? "Pour toi : 1 240 pièces" : "Waiting for you: 1,240 coins");
        String[][] it = {{"Copper Lantern", "12", "25", "Furniture_Village_Lantern"}, {"Wheat Bread", "64", "", "Food_Bread"}, {"Iron Pickaxe", "0", "120", "Tool_Pickaxe_Iron"}};
        for (int i = 0; i < it.length; i++) {
            String r = row("#Rows", i, "StallRow");
            ui.set(r + "#Name.Text", it[i][0]).set(r + "#Stock.Text", i == 2 ? t("Sold out") : "x" + it[i][1]).set(r + "#Icon.ItemId", it[i][3]);
            ui.set(r + "#Price.Text", i == 1 ? t("Not for sale") : it[i][2] + (fr ? " pièces" : " coins")).set(r + "#Stop.Visible", i != 1);
        }
        ui.set("#StatusText.Text", t("Your stall and its prices go. Press the red button again if you are sure."));
        save("my stall");

        open("StallPage");
        ui.set("#Claim.Visible", true).set("#PageTitle.Text", t("My stall"));
        ui.set("#Hint.Text", fr ? "Tu n'as pas de kiosque. Le plus proche de libre : n°7." : "You don't have a stall. Nearest free one: #7 at x 512 to 523, z -300 to -289 (24 blocks north-east of you). /market claim takes the nearest free stall.");
        save("my stall none");

        open("TitlesPage");
        ui.set("#Hint.Text", t("Titles show in front of your name in the chat. You can show two at once.")).set("#Clear.Visible", true);
        String[][] ti = fr ? new String[][]{{"Insulaire", "Fais apparaître ta première île"}, {"Explorateur", "Visite 10 îles différentes"}, {"Pilleur", "Sois le premier à battre un boss de survie"}}
                : new String[][]{{"Islander", "Summon your first island"}, {"Explorer", "Visit 10 different islands"}, {"Raider", "Be first to beat a survival boss"}};
        for (int i = 0; i < ti.length; i++) {
            String r = row("#Rows", i, "IslandSettingsRow");
            ui.set(r + "#Name.Text", ti[i][0]).set(r + "#Info.Text", ti[i][1]);
            gear(r, i < 2);
            key(r, "#A", i < 2 ? "Hide" : "Show", i < 2);
        }
        ui.set("#StatusText.Text", fr ? "Titres affichés : [Insulaire] [Explorateur]" : "Titles shown: [Islander] [Explorer]");
        save("titles");

        open("ReportPage");
        tab("#TabPlayer", true);
        ui.set("#Hint.Text", t("Only the staff sees it. Pick a player, or type the name of someone who left.")).set("#NameInput.Value", "Tomo").set("#ReasonInput.Value", fr ? "A cassé ma ferme" : "Broke my farm");
        String[] on = {"CloudBaker", "Miri", "Tomo"};
        for (int i = 0; i < on.length; i++) {
            String r = row("#Rows", i, "IslandSettingsRow");
            ui.set(r + "#Name.Text", on[i]).set(r + "#Info.Text", t("Online"));
            gear(r, true);
            key(r, "#A", "Pick", false);
        }
        save("report");

        open("RideSkipPage");
        save("skip");
    }

    /** Pull #39: the words over a film, the guest book, island music, and Island info with its new keys. */
    static void new39() throws IOException {
        for (int k = 0; k < 2; k++) {
            open("FilmPage");
            ui.set("#Dark4.Visible", false).set("#Skip.Text", t("Skip"));
            // Pull #40: the sign of a top island, and the trailer's last screen
            if (k == 0) ui.set("#Sign.Visible", true).set("#Place.Text", t("First place")).set("#Name.Text", "Cloudhaven").set("#By.Text", (fr ? "Île de Miri" : "Island of Miri") + "  |  12 votes")
                    .set("#One.Text", fr ? "un rêve de bâtisseur," : "a builder's dream, roleplayed to life.").set("#Two.Text", fr ? "où chaque rôle prend vie." : "");
            else ui.set("#Card.Visible", true).set("#Slogan.Text", fr ? "Le rêve des bâtisseurs, où chaque rôle prend vie." : "A Builder's Dream, Roleplayed to Life.").set("#Question.Text", fr ? "Et toi, qui seras-tu ?" : "Who Will You Be?");
            save(k == 0 ? "40 trailer island" : "40 trailer end");
        }
        open("GuestBookPage");
        ui.set("#PageTitle.Text", t("Guest book") + ": Cloudhaven").set("#NoteLabel.Text", t("Your note")).set("#Write.Visible", true).set("#Save.Visible", true).set("#Save.Text", t("Change my note"));
        ui.set("#Hint.Text", t("One note each, up to 140 letters. You can change yours any time.")).set("#NoteInput.Value", fr ? "Superbe pont !" : "Lovely bridge!");
        String[][] notes = {{"CloudBaker  |  2026-12-26", fr ? "Superbe pont !" : "Lovely bridge!"}, {"Tomo  |  2026-12-25", fr ? "J'ai passé une heure ici à regarder les baleines. La tour avec les engrenages est ma préférée de tout le ciel, merci de nous laisser entrer !"
                : "I spent an hour here watching the whales. The tower with the gears is my favorite of the whole sky, thank you for letting us in!"}, {"TheVeryLongPlayerName  |  2026-12-24", fr ? "Bonjour de l'île voisine" : "Hello from the island next door"}};
        for (int i = 0; i < notes.length; i++) {
            String r = row("#Notes", i, "GuestBookNote");
            ui.set(r + "#Name.Text", notes[i][0]).set(r + "#Text.Text", notes[i][1]).set(r + "#Delete.Visible", i == 0).set(r + "#Delete.Text", t("Delete"));
        }
        save("39 guest book");
        String[][] both = {{"The Floating Isles", "Clockwork Waltz", "Gears Turning", "Carousel", "Golden Morning Full", "Lantern Night Full"}, {"By the Campfire", "Morning Breeze", "Journeyman's Quest", "Stars Above the Campfire"}};
        open("IslandMusicPage");
        ui.set("#PageTitle.Text", t("My island's music")).set("#Now.Text", t("Now playing:") + " Clockwork Waltz").set("#Hint.Text", t("First song: everyone who visits your island hears it once, when they arrive."))
                .set("#Hint2.Text", t("Playlist: the songs that are On follow in random order, with a pause in between."));
        for (int l = 0; l < 2; l++) for (int i = 0; i < both[l].length; i++) song(row(l == 0 ? "#Isles" : "#Hytale", i, "IslandSongRow"), both[l][i], l == 0, l == 0 && i == 1, l == 0 && i == 0);
        save("57 my island");
        open("MusicPage");   // draft 16: one menu, both kinds of songs
        ui.set("#Now.Text", t("Now playing:") + " Clockwork Waltz").set("#Hint.Text", t("What you hear while you play. Only for your ears."))
                .set("#Hint2.Text", t("Elsewhere: the song takes turns away from islands. On an island you hear what its owner picked.")).set("#VolumeText.Text", "100%");
        for (int l = 0; l < 2; l++) for (int i = 0; i < both[l].length; i++) {
            String r = row(l == 0 ? "#Isles" : "#Hytale", i, "MusicSongRow");
            ui.set(r + "#Name.Text", both[l][i]).set(r + "#On.Visible", i != 3).set(r + "#Off.Visible", i == 3).set(r + "#ElseOn.Visible", l == 0).set(r + "#ElseOff.Visible", l != 0);
            if (l == 0 && i == 1) ui.set(r + "#Now.Visible", true).set(r + "#Gear.Visible", true);
        }
        ui.set("#IslesElseOn.Visible", false).set("#IslesElseOff.Visible", true);
        save("59 music menu");
        chat();
        open("OurSongsPage");   // Pull #43
        ui.set("#PageTitle.Text", t("Our own songs")).set("#Hint.Text", t("Players hear only the songs that are on. They take turns, with a pause in between.")).set("#Status.Text", t("Only you hear it now. You can close this menu.")).set("#Folder.Text", t("New song: put the .ogg file in this folder, then restart the server.") + "\n" + "C:\\HytaleServerTest\\Songs" + "\n" + t("Can't be played:") + " My_Song.mp3");
        String[][] ours = {{"The Floating Isles", "2:17", "Everywhere"}, {"Clockwork Waltz", "2:10", "Everywhere"}, {"Gears Turning", "2:02", "Lobby"}, {"Carousel", "2:00", "Market"}, {"Golden Morning Full", "1:55", "Everywhere"}, {"Lantern Night Full", "2:24", "Everywhere"}, {"Midnight Gate Full", "2:05", "Everywhere"}, {"Open Sky Full", "2:26", "Everywhere"}};
        for (int i = 0; i < ours.length; i++) {
            String r = row("#Rows", i, "IslandSettingsRow");
            ui.set(r + "#Name.Text", ours[i][0]).set(r + "#Info.Text", ours[i][1] + "  |  " + t("Plays:") + " " + t(ours[i][2]));
            gear(r, i == 0 || i == 3);
            key(r, "#A", i == 1 ? "Stop" : "Listen", false);
            key(r, "#B", "Other place", false);
            key(r, "#C", i == 0 || i == 3 ? "Turn off" : "Turn on", i == 0 || i == 3);
        }
        save("43 our songs");
        for (boolean own : new boolean[]{true, false}) {
            open("IslandInfoPage");
            ui.set("#PageTitle.Text", "Cloudhaven").set("#Book.Visible", true).set("#Film.Visible", true).set("#Who.Visible", own).set("#Vote.Visible", !own);
            for (String[] x : new String[][]{{"#Book", "Guest book"}, {"#Film", "Watch the film"}, {"#Who", "Visitors"}, {"#Vote", "Vote"}}) ui.set(x[0] + ".Text", t(x[1]));
            save(own ? "39 info own" : "39 info other");
        }
    }

    static void chests() throws IOException {
        open("IslandChestsPage");
        ui.set("#Friend.Text", fr ? "Pour SableQuinn" : "For SableQuinn").set("#OtherFriend.Visible", true).set("#PageLabel.Text", "Page 1 / 2");
        gear("", true);
        ui.set("#Hint.Text", t("Tick the chests this friend may open. They can't open the others."));
        String[] n = {"Small wooden chest", "Large wooden chest", "Barrel", "Small wooden chest", "Crystal chest"};
        for (int i = 0; i < 10; i++) {
            String r = row("#Rows", i, "IslandChestRow");
            boolean on = i == 0 || i == 3 || i == 4;
            ui.set(r + "#Name.Text", n[i % 5]).set(r + "#Where.Text", (512 + i * 7) + ", 128, " + (-300 - i * 3)).set(r + "#Tick.Text", t("No")).set(r + "#TickOn.Text", t("Yes"));
            tab(r + "#Tick", on);
            gear(r, on);
        }
        save("chests");
    }

    static void language() throws IOException {
        if (fr) return;
        open("LanguagePage");
        save("language");
    }

    /** Pull #38: the egg shop, a bug report, the weekly contest. */
    static void new38() throws IOException {
        for (boolean here : new boolean[]{true, false}) {
            open("EggShopPage");
            String[][] egg = {{"Chicken Egg", "40"}, {"Rabbit Egg", "40"}, {"Goat Egg", "80"}, {"Pig Egg", "80"}, {"Sheep Egg", "80"}, {"Cow Egg", "100"}, {"Horse Egg", "200"}};
            ui.set("#Hint.Text", t("Right click with an egg on your island, and the animal comes out.")).set("#Money.Text", fr ? "Ton solde : 135 pièces" : "Your balance: 135 coins");
            ui.set("#StatusText.Text", here ? "" : t("Go to the Sky Market to buy an egg.")).set("#Go.Visible", !here);
            for (int i = 0; i < egg.length; i++) {
                String r = row("#Rows", i, "MarketOfferRow");
                ui.set(r + "#Name.Text", t(egg[i][0])).set(r + "#Price.Text", egg[i][1] + (fr ? " pièces" : " coins")).set(r + "#Stock.Text", i == 1 ? "2" : "").set(r + "#Icon.ItemId", "Food_Egg").set(r + "#Buy.Text", t("Buy 1"));
                if (!here) ui.state(r + "#Buy", "Disabled");
            }
            save(here ? "38 eggs" : "38 eggs from afar");
        }
        open("ReportPage");
        tab("#TabBug", true);
        ui.set("#Player.Visible", false).set("#Bug.Visible", true).set("#Send.Visible", false).set("#SendBug.Visible", true);
        ui.set("#Hint.Text", t("Something in the game is broken? Tell us. Where you stand and the time go along by themselves."));
        ui.set("#WhatInput.Value", fr ? "Mon ballon a traversé l'île" : "My balloon flew through the island");
        save("38 bug");
        open("SheetPage");
        ui.set("#PageTitle.Text", t("Weekly contest")).set("#Hint.Visible", true).set("#Hint.Text", t("A new theme every week. Vote for the island that shows it best.")).set("#Go.Visible", true).set("#Go.Text", t("Islands to visit")).set("#SignTrophy.Visible", true);
        String[][] rows = {{"H", "This week's theme"}, {"G", fr ? "Ville mécanique" : "Clockwork city", fr ? "finit dans 3 jours" : "ends in 3 days"},
                {"R", fr ? "Des engrenages, des tuyaux et des tours qui ne dorment jamais." : "Gears, pipes and towers that never sleep.", ""}, {"H", "Ahead right now"},
                {"P", "1. Miri", "4 votes"}, {"P", "2. Tomo", "2 votes"}, {"H", "Last winner"}, {"G", fr ? "Miri (île n° 1) a gagné la semaine 2026-W51 avec 3 votes." : "Miri's island #1 won 2026-W51 with 3 votes.", ""}, {"R", fr ? "Son thème : Port hanté" : "Its theme: Haunted harbor", ""}};
        for (int i = 0; i < rows.length; i++) {
            String[] x = rows[i];
            if (x[0].equals("H")) ui.set(row("#Rows", i, "SheetHead") + "#Title.Text", t(x[1]));
            else if (x[0].equals("P")) {
                String r = row("#Rows", i, "SheetPerson");
                ui.set(r + "#Name.Text", x[1]).set(r + "#Right.Text", x[2]);
            } else {
                String r = row("#Rows", i, "SheetRow");
                ui.set(r + "#Text.Text", x[1]).set(r + "#Right.Visible", true).set(r + "#Right.Text", x[2]);
                if (x[0].equals("G")) ui.set(r + "#GemTeal.Visible", false).set(r + "#GemGold.Visible", true);
            }
        }
        save("38 contest");
    }

    /** Pull #61: the ten shops, one shelf, the notice board. */
    static void new61() throws IOException {
        com.skyislands.market.SkyShops all = com.skyislands.market.SkyShops.load(null);
        String money = fr ? " pièces" : " coins";
        open("ShopsPage");
        ui.set("#PageTitle.Text", t("The ten shops")).set("#Hint.Text", t("Each one sells its own things, and buys some of yours.")).set("#Money.Text", fr ? "Ton solde : 135 pièces" : "Your balance: 135 coins");
        for (int i = 0; i < all.shops.size(); i++) {
            var s = all.shops.get(i);
            String r = row(i % 2 == 0 ? "#ShopsLeft" : "#ShopsRight", i / 2, "ShopCard");
            ui.set(r + "#Name.Text", s.name(fr)).set(r + "#Line.Text", s.line(fr)).set(r + "#Icon.ItemId", s.icon()).set(r + "#Look.Text", t("Look inside"));
        }
        ui.set("#StatusText.Text", fr ? "Les boutiques te paient encore jusqu'à 100 pièces aujourd'hui." : "The shops still pay you up to 100 coins today.");
        save("61 shops");
        var s = all.shop("greenhouse");
        open("ShopsPage");
        ui.set("#PageTitle.Text", s.name(fr)).set("#Hint.Text", s.line(fr)).set("#Money.Text", fr ? "Ton solde : 135 pièces" : "Your balance: 135 coins").set("#Shops.Visible", false).set("#Columns.Visible", true).set("#Rows.Visible", true);
        for (int i = 0; i < s.goods().size(); i++) {
            var g = s.goods().get(i);
            String r = row("#Rows", i, "ShopRow");
            ui.set(r + "#Name.Text", (g.amount() == 1 ? "" : g.amount() + " x ") + g.item().replace('_', ' ')).set(r + "#Icon.ItemId", g.item()).set(r + "#Stock.Text", i == 1 ? "12" : "");
            ui.set(r + "#Buy.Visible", g.buy() > 0).set(r + "#Buy.Text", g.buy() + money).set(r + "#Sell.Visible", g.sell() > 0).set(r + "#Sell.Text", "+ " + g.sell() + money);
        }
        save("61 shelf");
        open("SheetPage");
        ui.set("#PageTitle.Text", t("Notice board")).set("#Hint.Visible", true).set("#Hint.Text", t("What is new, what we are repairing, and what comes next."));
        int i = 0;
        for (var p : com.skyislands.social.NoticeBoard.parts(fr)) {
            ui.set(row("#Rows", i++, "SheetHead") + "#Title.Text", p.title());
            for (String l : p.lines().isEmpty() ? List.of(t("Nothing that we know of.")) : p.lines()) ui.set(row("#Rows", i++, "SheetRow") + "#Text.Text", fr ? com.skyislands.command.FrenchCommands.in(l) : l);
        }
        save("61 notice board");
        for (int keys = 0; keys < 2; keys++) {
            open("MountsPage");
            ui.set("#Hint.Text", t("Your first mount. It is a gift. Pick one. You can't change it later."));
            String[][] m = {{"Clocksheet Ghost", "Fantôme au drap"}, {"Pendulum Bat", "Chauve-souris pendule"}, {"Crystal Coffin Kite", "Cerf-volant cercueil"}, {"Gear Zombie Balloon", "Ballon zombie"}, {"Ghost Pirate Boat", "Bateau pirate"}, {"Toy Train Whale", "Baleine-train"}};
            for (int k = 0; k < 6; k++) {
                String r = row("#Rows", k, "MountRow");
                ui.set(r + "#Name.Text", m[k][fr ? 1 : 0]).set(r + "#Info.Text", t(k < 3 ? "Free gift: pick one" : "Ready")).set(r + "#Picked.Visible", k == 0).set(r + "#Plain.Visible", k != 0).set(r + "#Star.Visible", false);
            }
            ui.set("#PickedName.Text", m[0][fr ? 1 : 0]).set("#Stats.Visible", keys == 0).set("#Keys.Visible", keys == 1).set("#ShowStats.Visible", keys == 1).set("#ShowKeys.Visible", keys == 0);
            String[][] st = {{"Speed", "8"}, {"Boost", "14"}, {"Turning", "90"}, {"Gliding", "6 / 10"}, {"Energy", "300"}, {"Seats", "1"}};
            for (String[] one : st) ui.set(row("#Stats", java.util.Arrays.asList(st).indexOf(one), "MountStat") + "#Name.Text", t(one[0])).set("#Stats[" + java.util.Arrays.asList(st).indexOf(one) + "] #Value.Text", one[1]);
            String[][] q = {{"W key", "Fly forward"}, {"Mouse", "Steer: the mount turns to where you look"}, {"A and D", "Go sideways"}, {"Space", "Go up"}, {"Ctrl", "Go down"}, {"Shift", "Boost: faster, but it gets tired sooner"}, {"Alt in a turn", "Drift: slide through the turn"}, {"Wheel", "Camera closer or further"}, {"F key", "Get off your mount"}};
            for (int k = 0; k < q.length; k++) {
                String r = row("#Keys", k, "MountKey");
                ui.set(r + "#Key.Text", t(q[k][0])).set(r + "#Does.Text", t(q[k][1]));
            }
            for (String off : new String[]{"#Favorite", "#FavoriteOff", "#Home", "#Call", "#CallOff", "#Settings"}) ui.set(off + ".Visible", false);
            ui.set("#Gift.Visible", true).set("#StatusText.Text", "");
            save(keys == 0 ? "61 mounts" : "61 mounts keys");
        }
    }

    /** Pull #62: /i rank, for a Skyfarer on the way to Storm Rider. */
    static void new62() throws IOException {
        open("SheetPage");
        var all = com.skyislands.progress.RankRules.ALL;
        int at = 3;
        var n = all.get(at + 1);
        ui.set("#PageTitle.Text", t("My rank")).set("#SignTrophy.Visible", true).set("#Hint.Visible", true).set("#Hint.Text", t("You earn ranks by playing. Nobody can buy one, and you never lose yours."));
        ui.set("#Goal.Visible", true).set("#Goal #Progress #Bar.Value", (at + 1) / 10.0).set("#GoalText.Text", at + 1 + " / 10");
        String[][] f = {{"Trophy", "Your rank", fr ? all.get(at).fr() : all.get(at).en()}, {"", "For the next rank", ""}, {"Star", "Next rank", fr ? n.fr() : n.en()}, {"Log", "Hours of play", "14 / " + n.hours()}, {"Map", "Islands you visited", "5 / " + n.islands()},
                {"", "What you can have now", ""}, {"Home", "Widest island", "1000"}, {"Home", "How many islands", "4"}, {"Market", "Market stalls", "2"}, {"", "The ten ranks", ""}};
        int i = 0;
        for (String[] x : f) {
            if (x[0].isEmpty()) {
                ui.set(row("#Rows", i++, "SheetHead") + "#Title.Text", t(x[1]));
                continue;
            }
            String r = row("#Rows", i++, "SheetFact");
            ui.set(r + "#Icon" + x[0] + ".Visible", true).set(r + "#Text.Text", t(x[1])).set(r + "#Right.Text", x[2]);
        }
        for (int k = 0; k < all.size(); k++) {
            String r = row("#Rows", i++, "SheetRow");
            ui.set(r + "#Text.Text", fr ? all.get(k).fr() : all.get(k).en());
            if (k >= at) ui.set(r + "#GemTeal.Visible", false).set(r + (k == at ? "#GemGold.Visible" : "#GemOff.Visible"), true);
            if (all.get(k).hours() > 0) ui.set(r + "#Right.Text", all.get(k).hours() + " h").set(r + "#Right.Visible", true);
        }
        save("62 my rank");
    }

    static void market() throws IOException {
        open("MarketGuidePage");
        tab("#Tab0", true);
        String[] l = fr ? new String[]{"1. Va au Marché du ciel avec /i market.", "2. Clique sur l'affiche d'un kiosque libre. /market claim prend plutôt le plus proche pour toi.",
                "3. Le kiosque est à toi : toi seul peux y construire. /market where te dit où il est.", "4. Fini ? Vide son coffre, puis /market unclaim."}
                : new String[]{"1. Go to the Sky Market with /i market.", "2. Click the sign of a free stall. /market claim takes the nearest one for you instead.",
                "3. The stall is yours: only you can build there. /market where tells you where it is.", "4. Done with it? Empty its chest, then /market unclaim."};
        for (int i = 0; i < l.length; i++) ui.set(row("#Rows", i, "WelcomeRow") + "#Text.Text", l[i]);
        save("market guide");

        open("MarketShopPage");
        ui.set("#ShopTitle.Text", fr ? "Kiosque n°4 de Miri" : "Miri's stall #4").set("#PageLabel.Text", "Page 1 / 2");
        ui.set("#ShopHint.Text", fr ? "Prix à l'unité. Les ventes restent ouvertes même quand le vendeur est absent.  Ton solde : 1 240 pièces." : "Prices are per item. Sales are open even when the owner is away.  Your balance: 1,240 coins.");
        String[][] it = {{"Copper Lantern", "25", "12", "Furniture_Village_Lantern"}, {"Wheat Bread", "4", "64", "Food_Bread"}, {"Purple Crystal Block", "18", "7", "Rock_Crystal_Purple_Block"},
                {"Iron Pickaxe", "120", "1", "Tool_Pickaxe_Iron"}, {"Village Wall Lamp", "15", "0", "x"}};
        for (int i = 0; i < it.length; i++) {
            String r = row("#Rows", i, "MarketOfferRow");
            boolean gone = it[i][2].equals("0");
            ui.set(r + "#Name.Text", it[i][0]).set(r + "#Price.Text", it[i][1] + (fr ? " pièces" : " coins")).set(r + "#Stock.Text", gone ? (fr ? "Épuisé" : "Sold out") : it[i][2]);
            ui.set(r + "#Icon.ItemId", it[i][3]).set(r + "#Buy.Text", gone ? (fr ? "Épuisé" : "Sold out") : fr ? "Acheter 1" : "Buy 1");
            if (gone) ui.state(r + "#Buy", "Disabled");
        }
        ui.set("#StatusText.Text", fr ? "Tu as acheté 1 lanterne de cuivre." : "You bought 1 Copper Lantern.");
        save("market stall");
    }

    static void welcome() throws IOException {
        for (int p = 0; p < 3; p += 2) {
            open("WelcomePage");
            for (int i = 0; i < 3; i++) ui.set("#On" + i + ".Visible", i == p).set("#Off" + i + ".Visible", i != p);
            ui.set("#HeadingPlate #Title.Text", p == 0 ? (fr ? "Ta propre île dans le ciel" : "Your own island in the sky") : fr ? "Règles du serveur" : "Server rules").set("#StepLabel.Text", (p + 1) + " / 3");
            String[] l = fr ? new String[]{"The Floating Isles est un monde d'îles flottantes bien au-dessus des nuages.",
                    "Crée ta propre île et regarde-la se construire. Elle est à toi : seuls toi et les amis à qui tu fais confiance pouvez y construire.",
                    "Visite les îles des autres joueurs avec la carte des îles ou /island visit, et vote pour ta préférée chaque semaine.", "Tu es sur l'île de départ. /island lobby te ramène toujours ici."}
                    : new String[]{"The Floating Isles is a world of floating islands high above the clouds.", "Design your own island and watch it being built. It's yours: only you and the friends you trust can build on it.",
                    "Visit other players' islands from the island map or with /island visit, and vote for your favourite each week.", "You're standing on the Starter Lobby. /island lobby always brings you back here."};
            for (int i = 0; i < l.length; i++) ui.set(row("#Rows", i, "WelcomeRow") + "#Text.Text", l[i]);
            ui.set("#Back.Visible", p > 0).set("#Next.Visible", p == 0).set("#Later.Visible", p > 0).set("#Create.Visible", p > 0);
            save("welcome " + (p + 1));
        }
    }

    static void creator() throws IOException {
        String[] tabs = {"Spawn area", "Shape & Scale", "Mountains", "Terrain & Underground", "Biomes & Nature", "Water & lava", "Boulders", "Ruins & structures"};
        // every row and title of the real page, read from its Java
        List<Object[]> all = new ArrayList<>();
        Matcher m = Pattern.compile("new Control\\(Field\\.\\w+, (\\d), Kind\\.(\\w+), \"([^\"]+)\"").matcher(Files.readString(Path.of("src/main/java/com/skyislands/ui/IslandCreatorPage.java")));
        while (m.find()) all.add(new Object[]{Integer.parseInt(m.group(1)), m.group(2).equals("SLIDER"), m.group(3)});
        for (int part = 0; part < 5; part++) {   // the page scrolls: one picture for each stretch of rows
            open("IslandCreatorPage");
            ui.set("#LicenceInfo.Text", fr ? "Tu as 1 licence d'île." : "You have 1 island licence.");
            int n = 0, last = -1;
            for (int i = part * 11; i < Math.min(all.size(), part * 11 + 11); i++) {
                Object[] c = all.get(i);
                if ((Integer) c[0] != last) {
                    last = (Integer) c[0];
                    ui.set(row("#Rows", n++, "SectionHeader") + "#Title.Text", t(tabs[last]));
                }
                String r = row("#Rows", n, (Boolean) c[1] ? "SliderRow" : "DropdownRow");
                n++;
                ui.set(r + "#Label.Text", t((String) c[2])).set(r + "#Help.Visible", true);
                if ((Boolean) c[1]) ui.set(r + "#Input.Value", (i * 37 % 100) / 100.0).set(r + "#ValueLabel.Text", i == 4 ? "160" : i * 37 % 100 + "%");
                else ui.set(r + "#Input.Text", t("Random"));
                if (i == 1) ui.set(r + "#HelpBox.Visible", true).set(r + "#HelpText.Text", fr ? "Où se trouve la clairière où tu arrives." : "Where the clearing you arrive in goes.");
            }
            if (part == 1) ui.set("#StatusText.Visible", true).set("#StatusText.Text", fr ? "Exemple de message." : "Example message.");
            save("creator " + (part + 1));
        }
    }

    static void map() throws IOException {
        for (int ask = 0; ask < 2; ask++) {
            open("IslandMapPage");
            String w = row("#WidthRow", 0, "SliderRow");
            ui.set(w + "#Label.Text", t("Island width")).set(w + "#ValueLabel.Text", fr ? "160 blocs" : "160 blocks").set(w + "#Input.Value", 0.4);
            String[][] l = {{"3f7f78", "Open sky"}, {"2f4170", "Protected area (owner builds only)"}, {"6b3940", "No-build zone around islands"}, {"e0b84a", "Your pick (dim gold: its size)"},
                    {"e0524a", "Red pick: too close, can't build"}, {"ff2f2f", "! where the pick runs into a no-build zone"}, {"3f7fd8", "Your islands, numbered"}, {"5d6573", "Other players' islands"},
                    {"f2ede0", "Starter lobby (L)"}, {"d98a3a", "Sky Market (T)"}, {"0d1322", "@ marks where you stand"}};
            for (int i = 0; i < l.length; i++) {
                String r = row("#Legend", i, "LegendItem");
                ui.set(r + "#Swatch.Background", new UiPreview.Argb(0xFF000000 | Integer.parseInt(l[i][0], 16))).set(r + "#Text.Text", t(l[i][1]));
            }
            Random rnd = new Random(3);
            int[][] isles = {{12, 14, 5}, {33, 10, 4}, {30, 34, 6}, {10, 36, 3}, {24, 24, 3}};
            for (int y = 0; y < 49; y++) {
                ui.append("#Map", P + "LegendItem.ui");
                String line = "#Map[" + y + "]";
                ui.clear(line);
                ui.set(line + ".Anchor", Map.of("Height", 10.0));
                for (int x = 0; x < 49; x++) {
                    ui.append(line, P + "MapCell.ui");
                    int c = 0x3F7F78;
                    for (int[] s : isles) {
                        double d = Math.hypot(x - s[0], y - s[1]);
                        if (d < s[2]) c = s[2] == 3 && s[0] == 24 ? 0xF2EDE0 : 0x5D6573;
                        else if (d < s[2] + 2 && c == 0x3F7F78) c = 0x2F4170;
                        else if (d < s[2] + 4 && c == 0x3F7F78) c = 0x6B3940;
                    }
                    if (Math.hypot(x - 41, y - 24) < 3) c = x == 41 && y == 24 ? 0xE0B84A : 0x8A7840;
                    ui.set(line + "[" + x + "] #Fill.Background", new UiPreview.Argb(0xFF000000 | c));
                }
            }
            ui.set("#ViewLabel.Text", fr ? "Le nord est en haut" : "North is at the top").set("#ScaleLabel.Text", fr ? "1 case = 50 blocs" : "1 square = 50 blocks");
            ui.set("#Back.Text", t("Back to creator"));
            if (ask == 1) ui.set("#BuildButtons.Visible", false).set("#WatchButtons.Visible", true).set("#StatusText.Visible", true).set("#StatusText.Text", fr ? "Veux-tu regarder l'île se construire ?" : "Would you like to watch the island being built?");
            save("map " + (ask + 1));
            if (ask == 1) {   // Pull #29: the same page, only to look around
                ui.set("#WatchButtons.Visible", false).set("#BuildButtons.Visible", true).set("#Build.Visible", false).set("#AutoPlace.Visible", false).set("#StatusText.Visible", false).set("#WidthRow.Visible", false).set("#Back.Text", t("Back")).set("#PageTitle.Text", t("Island map"));
                for (int i : new int[]{3, 4, 5}) ui.set("#Legend[" + i + "].Visible", false);
                ui.set("#PickPlate #Title.Text", t("Clicked island")).set("#InfoTitle.Text", fr ? "L'île de Miri" : "Miri's island").set("#Info.Text", fr ? "Propriétaire : Miri. 300 blocs de large." : "Owner: Miri. 300 blocks wide.").set("#Way.Visible", true).set("#Arrow1.Visible", true).set("#WayText.Text", fr ? "1240 blocs, nord-est" : "1240 blocks, north-east").set("#Visit.Visible", true);
                save("map 3 look");
            }
        }
    }

    /** A card as cards/CardArt lays it out; its numbers are asked from there. */
    static final String[] FOUR_NAMES = {"Things to do", "Rumor", "House rules", "Who lives here"}, FOUR = {"eat soup, tell a story, play dice", "the cellar door hums when it rains", "boots off, no fire, feed the cat", "Mira Windborne, Old Tobble"};

    static String motto() {
        return fr ? "Personne ne repart d'ici le ventre vide" : "Nobody leaves here with an empty belly!!";   // 39 and 40 letters
    }

    static String quoted() {
        return fr ? "\u00ab\u00a0" + motto() + "\u00a0\u00bb" : '"' + motto() + '"';
    }

    static void card(String at, boolean island, String title, String story, int step) throws IOException {
        String[] four = fr ? new String[]{"manger une soupe, jouer aux dés", "la porte de la cave fredonne", "bottes dehors, pas de feu", "Mira Windborne, Old Tobble"} : FOUR;
        String roles = "";
        if (island) for (int i = 0; i < 4; i++) roles += (i > 0 ? "\n" : "") + t(FOUR_NAMES[i]) + ": " + (story.length() > 200 ? (four[i] + ", and so much more to see and hear here").substring(0, 60) : four[i]);
        int[] p = com.skyislands.cards.CardLayout.of(story, roles, island ? 1 : 2, island, true);
        double w = island ? 520 : 440, high = p[0], left = island ? 0 : 40;
        String look = island ? "COZY" : "GOLDEN";
        ui.set(at + (island ? "#CardRoot" : "#CharRoot") + ".Anchor", box(left, 8, w, high)).set(at + "#Words.Visible", true).set(at + "#Pictured.Visible", true);
        if (island) ui.set(at + "#Big.Visible", true).set(at + "#Big.Anchor", box(0, 0, w, high));
        ui.set(at + (island ? "#BigFrame" : "#CharFrame") + ".Anchor", box(0, 0, w, high)).set(at + "#Full" + look + ".Visible", true);
        ui.set(at + (island ? "#BigTitle" : "#CharName") + ".Text", title);
        ui.set(at + "#Story.Text", story).set(at + "#Story.Anchor", box(p[2], island ? 86 : 80, p[3], p[4]));
        if (island) {
            ui.set(at + "#Roles.Text", roles).set(at + "#Roles.Anchor", box(p[2], p[5], p[3], p[6]));
            ui.set(at + "#Badge.Visible", true).set(at + "#PlateCOZY.Visible", true).set(at + "#BadgeText.Text", quoted()).set(at + "#Badge.Anchor", box(50, high - 56, 420, 34));
        } else {
            ui.set(at + "#Home.Visible", true).set(at + "#HomeText.Text", t("From") + ": Puffrise Isle").set(at + "#Home.Anchor", box(26, high - 56, 388, 30));
            ui.set(at + "#Role.Visible", true).set(at + "#RoleText.Text", t("Role") + ": Sky sailor").set(at + "#Role.Anchor", box(26, high - 90, 388, 30));
        }
    }

    static java.util.Map<String, Double> box(double left, double top, double width, double height) {
        return java.util.Map.of("Left", left, "Top", top, "Width", width, "Height", height);
    }

    /** Pull #31: admins: where the lobby, market and landing are. */
    static void spots() throws IOException {
        String[] names = {"Lobby", "Market", "Landing of new players"};
        for (int k = 0; k < 2; k++) {
            open("SpotsPage");
            ui.set("#PageTitle.Text", t("Lobby, market and landing")).set("#Hint.Text", k == 0 ? t("Stand where you want it, look the way players should look, then press Set it here.") : "");
            for (int i = 0; i < 3; i++) ui.set("#Name" + i + ".Text", t(names[i])).set("#Where" + i + ".Text", i == 0 ? (fr ? "Île d'Arseno, à 412 blocs, ouest" : "Arseno's island, 412 blocks, west") : t("The usual spot")).set("#Undo" + i + ".Visible", i == 0).set("#Undo" + i + ".Text", t("Undo")).set("#Go" + i + ".Text", t("Go there")).set("#Set" + i + ".Text", t("Set it here"));
            ui.set("#Rows.Visible", k == 0).set("#Ask.Visible", k == 1).set("#AskKeys.Visible", k == 1).set("#Yes.Text", t("Yes, do it")).set("#No.Text", t("No"));
            if (k == 1) ui.set("#Ask.Text", t("Return to lobby brings players to the first lobby again. Are you sure?") + "\n" + t("{} gets this island back.").replace("{}", "Miri"));
            save("spots " + (k + 1));
        }
        String lose = t("{} loses this island. It becomes the server's, and only admins can build on it. Its animals are removed.").replace("{}", "Miri"), back = t("Undo gives the island back, but not the animals.");
        for (int k = 0; k < 2; k++) {   // Pull #58: the red window
            open("SpotsPage");
            ui.set("#PageTitle.Text", t("Lobby, market and landing"));
            ask(true, k == 0 ? "Make this island the lobby?" : "Make this island the market?", "", "Yes, do it", null, "No");
            ui.set("#AskText.Text", lose + "\n\n" + (k == 0 ? t("Every player comes right here from now on, new players too. The lobby you have now stays and stays protected.")
                    : t("The Sky Market button will bring every player right here, where you stand. Are you sure?") + "\n" + t("{} stalls are rented. They stay on the market you have now, and so do their goods.").replace("{}", "3")) + "\n\n" + back);
            save("spots red " + (k + 1));
        }
    }

    /** Pull #31: the island's own page, who visited, and the stalls. */
    static void people() throws IOException {
        open("IslandInfoPage");
        ui.set("#PageTitle.Text", fr ? "Île d'Arseno" : "Arseno's island").set("#WaitText.Text", t("The picture is being drawn...")).set("#Badge.Visible", true).set("#PlateCOZY.Visible", true).set("#BadgeText.Text", quoted());
        String[][] f = {{"Visitor", "Owner", "Arseno"}, {"Map", "Size", fr ? "800 blocs" : "800 blocks"}, {"Log", "Made on", fr ? "21 déc. 2026" : "Dec 21 2026"}, {"Star", "Votes this week", "12"}, {"Check", "Visitors", t("Trusted players only")}};
        for (int i = 0; i < f.length; i++) {
            String r = row("#Rows", i, "SheetFact");
            ui.set(r + "#Icon" + f[i][0] + ".Visible", true).set(r + "#Text.Text", t(f[i][1])).set(r + "#Right.Text", f[i][2]);
        }
        ui.append("#CodeHolder", P + "CodeField.ui");
        ui.set("#CodeBox.Visible", true).set("#CodeLabel.Text", t("Island code: whoever has it can copy your island")).set("#Copy.Text", t("Copy")).set("#CodeHolder #Code.Value", "K7M2QX").set("#Who.Visible", true).set("#Who.Text", t("Visitors"));
        ui.set("#StyleTitle.Text", t("Style")).set("#StyleText.Text", fr ? "Rond\nPlaines + Cristal mystique\nRivières, Lacs, Étangs, Mer" : "Round\nPlains + Crystal mystic\nRivers, Lakes, Ponds, Sea").set("#Turn.Visible", true).set("#Turn.Text", t("Seen from the north"));
        save("people 1 island");

        String[][] v = {{"Miri", "5 minutes ago"}, {"SableQuinn", "3 hours ago"}, {"Tomo", "4 days ago"}};
        for (int k = 0; k < 2; k++) {
            open("SheetPage");
            ui.set("#Frame.Anchor", java.util.Map.of("Width", 900.0, "Height", k == 0 ? 530.0 : 440.0)).set("#SignVisitor.Visible", true).set("#PageTitle.Text", t("Who visited"));
            if (k == 0) ui.set("#Hint.Visible", true).set("#Hint.Text", fr ? "Derniers visiteurs de l'île d'Arseno :" : "Latest visitors of Arseno's island:");
            for (int i = 0; i < (k == 0 ? 3 : 0); i++) {
                String r = row("#Rows", i, "SheetPerson");
                ui.set(r + "#Name.Text", v[i][0]).set(r + "#Small.Text", t(v[i][1]));
            }
            if (k == 1) ui.set(row("#Rows", 0, "SheetEmpty") + "#Text.Text", t("Nobody has visited yet. Invite a friend to come and see your island!")).set("#Rows[0] #IconVisitor.Visible", true);
            save(k == 0 ? "people 2 visitors" : "people 3 nobody");
        }
        open("SheetPage");
        ui.set("#Frame.Anchor", java.util.Map.of("Width", 900.0, "Height", 486.0)).set("#SignStar.Visible", true).set("#PageTitle.Text", t("Top islands")).set("#Go.Visible", true).set("#Go.Text", t("Vote for this island"));
        for (int i = 0; i < 3; i++) {
            String r = row("#Rows", i, "SheetPerson");
            ui.set(r + "#Name.Text", (i + 1) + ". " + new String[]{"Puffrise Isle", "The Lantern Tavern", "Moss Harbor"}[i]).set(r + "#Small.Text", t("Owner") + ": " + v[i][0]).set(r + "#Right.Visible", true).set(r + "#Right.Text", (9 - i) + " votes").set(r + "#GoPurple.Visible", true).set(r + "#GoPurple.Text", t("Visit"));
        }
        save("people 4 top");

        open("StallsPage");
        ui.set("#PageTitle.Text", t("Market stalls")).set("#Count.Text", t("4 of 12 stalls rented")).set("#Go.Text", t("Go to the market")).set("#Rent.Visible", true).set("#Rent.Text", t("Rent a stall"));
        String[] who = {"Arseno", "Miri", "SableQuinn", "Tomo"};
        for (int i = 0; i < 4; i++) {
            if (i % 3 == 0) ui.append("#Rows", P + "StallsLine.ui");
            String at = "#Rows[" + i / 3 + "]";
            ui.append(at, P + "StallCard.ui");
            at += "[" + i % 3 + "] ";
            ui.set(at + "#Owner.Text", who[i]).set(at + "#View.Text", t("View")).set(at + "#GoThere.Text", t("Go there")).set(at + "#Far.Text", t((40 + 13 * i) + " blocks, north-east")).set(at + "#RoofMine.Visible", i == 0);
            ui.set(at + "#Nothing.Visible", i == 2).set(at + "#NothingText.Text", t("Nothing for sale")).set(at + "#More.Text", i == 0 ? t("+2 more") : "");
            for (int k = 0; k < (i == 2 ? 0 : i == 1 ? 1 : 3); k++) ui.set(at + "#Good" + k + ".Visible", true).set(at + "#Icon" + k + ".ItemId", "Food_Bread").set(at + "#GoodName" + k + ".Text", new String[]{"Bread", "Cobblestone Stairs", "Iron Pickaxe"}[k]).set(at + "#Price" + k + ".Text", (25 * (k + 1)) + " $");
        }
        save("people 5 stalls");

        for (int n : new int[]{2, 0}) {   // Pull #36: My stalls
            open("StallsPage");
            ui.set("#PageTitle.Text", t("My stalls")).set("#Count.Text", t(n == 0 ? "No money is waiting for you" : "Waiting for you: 1,240 $")).set("#Go.Text", t("Go to the market")).set("#Mine.Visible", true).set("#Mine.Text", t("All stalls")).set("#Rent.Visible", true).set("#Rent.Text", t(n == 0 ? "Rent a stall" : "Rent another stall"));
            ui.set("#Empty.Visible", n == 0).set("#Empty.Text", t("You have no stall yet. Rent one and sell your things, even while you are away."));
            if (n > 0) ui.append("#Rows", P + "StallsLine.ui");
            for (int i = 0; i < n; i++) {
                ui.append("#Rows[0]", P + "StallCard.ui");
                String at = "#Rows[0][" + i + "] ";
                ui.set(at + "#Owner.Text", t("Stall #" + (i == 0 ? 2 : 5))).set(at + "#View.Text", t("My items")).set(at + "#GoThere.Text", t("Go there")).set(at + "#Far.Text", t((40 + 13 * i) + " blocks, north-east")).set(at + "#RoofMine.Visible", true).set(at + "#More.Text", i == 0 ? t("+2 more") : "").set(at + "#Nothing.Visible", false);
                for (int k = 0; k < (i == 1 ? 1 : 3); k++) ui.set(at + "#Good" + k + ".Visible", true).set(at + "#Icon" + k + ".ItemId", "Food_Bread").set(at + "#GoodName" + k + ".Text", new String[]{"Bread", "Cobblestone Stairs", "Iron Pickaxe"}[k]).set(at + "#Price" + k + ".Text", (25 * (k + 1)) + " $");
            }
            save(n == 0 ? "people 7 no stall" : "people 6 my stalls");
        }
    }

    static void cards() throws IOException {
        for (int k = 0; k < 2; k++) {   // 0 a character, 1 an island
            open("CardsPage");
            ui.set("#PageTitle.Text", t(k == 1 ? "Cards of Arseno's island #2" : "Character Cards")).set("#Hint.Text", t(k == 1 ? "These cards are only for this island. Visitors see the one in use."
                    : "Players see the card that is in use when they look at you and press the Use key (F)."));
            String[][] c = k == 1 ? new String[][]{{"The Lantern Tavern", quoted()}, {"Old Clock Tower", t("Mysterious")}} : new String[][]{{"Mira Windborne", "Sky sailor"}, {"Old Tobble", "Clock mender"}, {"Pim", "Lost apprentice"}};
            for (int i = 0; i < c.length; i++) {
                String r = row("#Rows", i, "CardRow");
                ui.set(r + "#Name.Text", c[i][0]).set(r + "#Info.Text", t(c[i][1])).set(r + "#InUse.Text", i == 0 ? t("In use") : "").set(r + "#Use.Visible", i > 0);
                ui.set(r + "#Plain.Visible", i > 0).set(r + "#Bright.Visible", i == 0).set(r + "#Use.Text", t("Use")).set(r + "#Edit.Text", t("Change")).set(r + "#Delete.Text", t("Delete"));
                gear(r, i == 0);
            }
            String at = "#CardSpot ";
            ui.append("#CardSpot", P + (k == 1 ? "CardHud" : "CharacterHud") + ".ui");
            card(at, k == 1, c[0][0], k == 1 ? "Warm soup and wild stories.\nThe fire never goes out.\nMind the cat." : "She looks for the lost clock.\nNever without her spyglass.", 0);
            save("cards " + (k + 1) + " list");
            ui.clear("#CardSpot");
            ui.append("#CardSpot", P + (k == 1 ? "CardHud" : "CharacterHud") + ".ui");
            card(at, k == 1, c[0][0], "The tavern hangs under the oldest island of the sky, where the wind sings in the chains. Every night a stranger tells a story, and nobody pays for soup until it is finished. Mind the cat, she bites captains. Ask for the third key.".substring(0, k == 1 ? 230 : 220), 1);
            save("cards " + (k + 1) + " long story");

            if (k == 1) {   // Pull #36: several islands: choose one first
                open("CardsPage");
                ui.set("#PageTitle.Text", t("Island Cards")).set("#Hint.Text", t("Every island has its own cards. Which island do you want?")).set("#New.Visible", false).set("#None.Visible", false).set("#NoCard.Visible", true).set("#NoCard.Text", t("The cards of the island you choose show here."));
                for (int i = 0; i < 2; i++) {
                    String r = row("#Rows", i, "CardRow");
                    ui.set(r + "#Name.Text", i == 0 ? "Puffrise Isle" : t("Arseno's island #2")).set(r + "#Info.Text", i == 0 ? "The Lantern Tavern" : t("No card in use")).set(r + "#InUse.Text", "").set(r + "#Use.Visible", false).set(r + "#Delete.Visible", false).set(r + "#Edit.Text", t("Open"));
                    gear(r, i == 0);
                }
                save("cards 3 choose");
            }

            open("CardsPage");
            ui.set("#ListBox.Visible", false).set("#EditBox.Visible", true).set("#PageTitle.Text", t(k == 1 ? "Island Cards" : "Character Cards")).set("#Hint.Text", t("Only the first line is needed."));
            if (k == 1) {
                ui.set("#PageTitle.Text", t("Cards of Arseno's island #2")).set("#Line2.Visible", false).set("#Hint2.Visible", false).set("#FourLines.Visible", true).set("#FourHint.Text", t("All four are optional. An empty one does not show on the card."));
                for (int q = 0; q < 4; q++) ui.set("#FourLabel" + q + ".Text", t(FOUR_NAMES[q])).set("#Four" + q + ".Value", FOUR[q]);
                ui.set("#MottoLine.Visible", true).set("#MottoLabel.Text", t("Motto")).set("#Motto.Value", motto()).set("#MottoHint.Text", t("Your own words: a mood, a motto or a catchphrase. Up to 40 letters.")).set("#LookHint.Text", t("Orange, with a lantern and bricks"));
            }
            String[] label = k == 1 ? new String[]{"Title", "Story"} : new String[]{"Name", "Role", "Homeland", "Story"};
            String[] hint = k == 1 ? new String[]{"Needed. Like: The Lantern Tavern", "What is going on here?"}
                    : new String[]{"Needed. Like: Mira Windborne", "Like: sky sailor", "Where do they come from?", "Who are they, and what do they want?"};
            String[] value = k == 1 ? new String[]{"The Lantern Tavern", "Warm soup and wild stories.\nThe fire never goes out.\nMind the cat."} : new String[]{"Mira Windborne", "Sky sailor", "Puffrise Isle", "She looks for the lost clock.\nNever without her spyglass."};
            for (int i = 0; i < label.length; i++) ui.set("#Label" + i + ".Text", t(label[i])).set("#Hint" + i + ".Text", t(hint[i])).set((k == 1 && i == 1 ? "#Story1" : "#Box" + i) + ".Value", value[i]);
            ui.set("#Box1.Visible", k == 0).set("#Story1.Visible", k == 1);
            ui.set("#Line3.Visible", k == 0).set("#Ornaments.Visible", k == 1).set("#OrnCOZY.Visible", true).set("#LookLabel.Text", t(k == 1 ? "Border" : "Frame")).set("#Look.Text", t(k == 1 ? "Cozy" : "Golden"));
            if (k == 0) ui.set("#LookHint.Text", t("What the edge of the card looks like")).set("#AvatarBox.Visible", true).set("#AvatarHint.Text", t("Your avatar is on your cards. After you change your look, it can take up to a day."));
            else {
                ui.set("#PictureBox.Visible", true).set("#LinkHint.Text", t("Post it on our Discord, copy its link and paste it here."));
                Matcher m = Pattern.compile("PICTURE_NAMES = \\{([^}]*)\\}").matcher(Files.readString(Path.of("src/main/java/com/skyislands/cards/CardsPage.java")));
                if (!m.find()) throw new IOException("PICTURE_NAMES not found");
                String[] n = m.group(1).replace("\"", "").split(", *");
                for (int i = 0; i < n.length; i++) {
                    ui.set("#Pic" + i + ".Text", t(n[i].trim())).set("#Pic" + i + "On.Text", t(n[i].trim()));
                    tab("#Pic" + i, i == 1);
                }
            }
            ui.set("#StatusText.Text", t("Saved."));
            save("cards " + (k + 1) + " edit");
        }
    }

    /** Pull #33: the windows over a page (ui/Ask). */
    static void ask(boolean alarm, String title, String text, String yes, String more, String no) {
        ui.append("#AskHolder", P + "AskWindow.ui");
        ui.set("#AskHolder.Visible", true).set("#Band.Visible", alarm).set("#AskTitle.Text", t(title)).set("#AskText.Text", t(text)).set("#AskNo.Text", t(no));
        if (yes != null) ui.set("#AskYes.Visible", true).set("#AskYes.Text", t(yes));
        if (more != null) ui.set("#AskMore.Visible", true).set("#AskMore.Text", t(more));
    }

    static void asks() throws IOException {
        open("IslandMenuPage");
        ui.set("#Page0.Visible", true);
        ask(false, "You need an island licence", "Every island takes one licence, and you have none left. There are different ways to get more: press Learn more. You can also delete one of your islands to get its licence back.", "Pick an island to delete", "Learn more", "Cancel");
        save("ask 1 no licence");
        open("IslandMapPage");
        ask(true, "This uses 1 island licence", "This is your last island licence. It is used as soon as your island is built here. If you delete the island later, the licence comes back. Would you like to proceed?", "Yes", null, "No");
        save("ask 2 build");
        open("MyIslandsPage");
        islands();
        ask(true, "Delete this island?", "", "Yes, delete it", null, "Cancel");
        ui.set("#AskText.Text", "Puffrise Isle\n\n" + t("This deletes the island and everything built on it. It can't be undone. You get its licence back."));
        save("ask 3 delete");
    }

    static void islands() throws IOException {
        ui.set("#Hint.Text", t("Deleting an island gives you its licence back. Everything built on it is gone for good."));
        for (int i = 0; i < 2; i++) {   // Pull #59: admins only
            String r = row("#Rows", i, "ServerIslandRow");
            ui.set(r + "#Name.Text", t(i == 0 ? "Lobby" : "Market")).set(r + "#Info.Text", t("Server island"));
            gear(r, true);
        }
        for (int i = 0; i < 2; i++) {
            String r = row("#Rows", i + 2, "IslandSettingsRow");
            ui.set(r + "#Name.Text", i == 0 ? "Puffrise Isle" : fr ? "Île 2" : "Island 2").set(r + "#Info.Text", fr ? "600 blocs de large, créée le 21 déc." : "600 blocks wide, made on Dec 21");
            gear(r, true);
            key(r, "#A", "Delete", true);
        }
    }

    /** Pull #49: the bars of the arrival film. In the game the key stands lower, in the black. */
    static void arrival() throws IOException {
        open("RideSkipPage");
        ui.set("#Bars.Visible", true);
        save("49 arrival bars");
    }

    /** Pull #51: the chat: open, on the screen, see-through, the smallest and the biggest, and its settings. */
    static void chat() throws IOException {
        for (int[] c : new int[][]{{2, 1, 1, 70, 0}, {0, 0, 0, 100, 0}, {4, 4, 2, 30, 0}, {2, 1, 1, 70, 1}, {2, 1, 1, 70, 2}, {3, 2, 1, 0, 0}}) {
            String file = c[4] == 0 ? "ChatWindow" : c[4] == 1 ? "ChatHud" : "ChatHudFade25";
            open(file);
            int w = c[0], h = c[1], font = new int[]{13, 15, 18}[c[2]], wide = com.skyislands.social.ChatSize.rowsWide(w), high = com.skyislands.social.ChatSize.rowsHigh(h);
            int[] up = com.skyislands.social.ChatSize.up(w), side = com.skyislands.social.ChatSize.side(w, h);
            ui.set("#Chat.Anchor", Map.of("Left", 16.0, "Bottom", 76.0, "Width", (double) com.skyislands.social.ChatSize.width(w), "Height", (double) com.skyislands.social.ChatSize.height(h)));
            ui.set("#High.Anchor", Map.of("Left", (double) up[0], "Top", (double) up[1], "Width", 25.0, "Height", 25.0)).set("#Wide.Anchor", Map.of("Left", (double) side[0], "Top", (double) side[1], "Width", 25.0, "Height", 25.0));
            for (int k = 1; k <= 10; k++) ui.set("#Dark" + k + ".Visible", k * 10 == c[3]);
            boolean staff = w == 4 || w == 0;
            for (String id : new String[]{"Fr", "En", "Party", "Island", "Psst", "World", "Admin"}) {
                boolean on = !id.equals("Party") && !id.equals("World");
                ui.set("#On" + id + "Tab.Visible", on).set("#Off" + id + "Tab.Visible", !on).set("#OnGem" + id + ".Visible", w > 0).set("#OffGem" + id + ".Visible", w > 0);
                for (int k = 0; k < 2; k++) ui.set((k == 0 ? "#OnText" : "#OffText") + id + ".Anchor", Map.of("Left", w > 0 ? 18.0 : 3.0, "Right", 3.0, "Top", 0.0, "Height", k == 0 ? 29.0 : 32.0));
            }
            String talk = fr ? "Fr" : "En";
            frenchTabs();
            ui.set("#TabAdmin.Visible", staff).set("#OnTextPsst.Text", "PSST! 9+").set("#Gem" + talk + ".Visible", true).set("#TalkText.Text", w == 4 ? "FR+EN" : talk.toUpperCase());
            if (c[4] == 0) {
                ui.set("#Line.Value", t("Message {}...").replace("{}", talk.toUpperCase()));
                if (w == 2) ui.set("#GearHint.Visible", true);
                if (w == 0) ui.set("#Said.Text", t("You're not in a party."));
                if (w == 3 || w == 4) ui.set("#SayList.Visible", true).set("#Say" + talk + ".Visible", false).set("#SayNow" + talk + ".Visible", true);
                if (w == 3) ui.set("#SayBoxWorld.Visible", false).set("#SayBoxAdmin.Visible", false).set("#Turn.Visible", true);
            } else ui.set("#Write.Text", t("Press T to write"));
            String[][] l = {{"World", "Admin Arseno", fr ? "Le grand pont ouvre ce soir à 20 h, juste derrière le marché. Venez tous avec vos plus belles bottes et un peu de pain !" : "The big bridge opens tonight at 8 PM, right behind the market. Come in your best boots, and bring some bread!"},
                    {"Fr", "Poluxa", "Salut tout le monde !"}, {"En", "Sam", "Hi! Anyone want to trade?"}, {"Island", "Poluxa", "Come see the new bridge"}, {"Psst", "Poluxa", "I hid a chest for you"}, {"", "", "Speed Multiplier: 0.7"}, {"En", "Sam", "On my way"}};
            int need = 0, from = l.length;
            int[] tall = new int[l.length], who = new int[l.length], words = new int[l.length];
            for (int i = l.length - 1; i >= 0; i--) {
                int tag = l[i][0].isEmpty() ? 0 : font * 61 / 15 + 4;
                who[i] = l[i][1].isEmpty() ? 0 : Math.min(wide / 3, (int) Math.ceil(com.skyislands.cards.TextFit.wide(l[i][1] + ":", font)) + 4);
                words[i] = 8 + tag + (who[i] == 0 ? 0 : who[i] + 6);
                tall[i] = 6 + font * 7 / 5 * Math.max(1, com.skyislands.cards.TextFit.lines(l[i][2], font, wide - words[i] - 10));
                if ((need += tall[i] + 3) > high) break;
                from = i;
            }
            for (int i = from; i < l.length; i++) {
                String r = row("#Rows", i - from, "ChatRow" + font + (c[4] == 2 ? "Fade25" : ""));
                double line = font * 7 / 5;
                ui.set("#Rows[" + (i - from) + "].Anchor", Map.of("Height", (double) tall[i], "Bottom", 3.0));
                if (c[3] > 0) ui.set(r + "#Back" + (c[3] <= 30 ? 1 : c[3] <= 60 ? 2 : 3) + ".Visible", true);
                if (!l[i][0].isEmpty()) ui.set(r + "#Tag" + l[i][0] + ".Visible", true);
                if (fr && !l[i][0].isEmpty()) ui.set(r + "#Tag" + l[i][0] + ".Text", "[" + com.skyislands.social.ChatTab.named(l[i][0]).french + "]");
                if (who[i] > 0) ui.set(r + "#Who.Text", l[i][1] + ":").set(r + "#Who.Anchor", Map.of("Left", (double) words[i] - 6 - who[i], "Top", 3.0, "Width", (double) who[i], "Height", line));
                ui.set(r + "#Words.Text", l[i][2]).set(r + "#Words.Anchor", Map.of("Left", (double) words[i], "Right", 4.0, "Top", 3.0, "Bottom", 0.0));
            }
            save("51 chat " + file.replace("Chat", "").toLowerCase() + " " + (w + 1) + "x" + (h + 1));
        }
        open("ChatSettingsPage");
        for (String id : new String[]{"Fr", "En", "Party", "Island", "Psst", "World"}) {
            boolean on = !id.equals("Party") && !id.equals("World");
            ui.set("#On" + id + "Tab.Visible", on).set("#Off" + id + "Tab.Visible", !on);
        }
        ui.set("#TabAdmin.Visible", false);
        frenchTabs();
        tab(fr ? "#TalkFr" : "#TalkEn", true);
        tab("#TextNormal", true);
        ui.set("#AutoHideOn.Visible", true).set("#AutoHideOff.Visible", false).set("#SoundOn.Visible", true).set("#SoundOff.Visible", false);
        if (fr) ui.set("#AutoHideOn.Text", "Oui").set("#SoundOn.Text", "Oui").set("#DarkValue.Text", "70 %");
        ui.set("#StatusText.Text", t("The chat goes see-through when nobody writes. A new message or Enter brings it back."));
        save("51 chat settings");
    }

    /** The .ui files have the English tab names; in the game Java writes the French ones. */
    static void frenchTabs() {
        if (fr) for (String id : new String[]{"Party", "Island", "World"}) for (String k : new String[]{"#OnText", "#OffText"}) ui.set(k + id + ".Text", com.skyislands.social.ChatTab.named(id).french);
    }

    /** {@code first}: null in the player's own list, which has Play now. */
    static void song(String r, String name, boolean on, boolean now, Boolean first) {
        ui.set(r + "#Name.Text", name).set(r + "#On.Text", t("On")).set(r + "#Off.Text", t("Off")).set(r + "#On.Visible", on).set(r + "#Off.Visible", !on);
        if (now) ui.set(r + "#Now.Visible", true).set(r + "#Gear.Visible", true);
        if (first == null) ui.set(r + "#Play.Text", t("Play now"));
        else ui.set(r + "#Make.Text", t("Play first")).set(r + "#First.Text", t("First song")).set(r + "#First.Visible", first).set(r + "#Make.Visible", !first);
    }

    static void newPages() throws IOException {
        open("MyIslandsPage");
        islands();
        save("new 1 my islands");
        open("MySettingsPage");
        ui.set("#Hint.Text", t("Changes count right away.")).set("#LangEn.Visible", fr).set("#LangEnOn.Visible", !fr).set("#LangFr.Visible", !fr).set("#LangFrOn.Visible", fr).set("#LangFr.Text", "Français").set("#LangFrOn.Text", "Français");
        save("new 2 my settings");
        open("MySettingsPage");   // Pull #42: as loud as it goes, and muted
        ui.set("#Hint.Text", t("Changes count right away.")).set("#LangFr.Text", "Français").set("#MusicLevel.Text", "50%").set("#MusicMute.Visible", false).set("#MusicMuted.Visible", true).set("#HytaleOn.Visible", true).set("#HytaleOff.Visible", false).set("#StatusText.Text", t("All music is muted for you. Other players still hear it."));
        save("new 2b my settings muted");
        open("FriendsPage");
        ui.set("#Hint.Text", t("A green gear means online. Visit takes you to a friend's island."));
        String[][] f = {{"h", "Wants to be your friend"}, {"Tomo", ""}, {"h", "Friends"}, {"Miri", "Online"}, {"SableQuinn", "Remove this friend: are you sure?"}, {"h", "Online now"}, {"Poluxa", ""}};
        for (int i = 0; i < f.length; i++) {
            if (f[i][0].equals("h")) {
                ui.set(row("#Rows", i, "SheetHead") + "#Title.Text", t(f[i][1]));
                continue;
            }
            String r = row("#Rows", i, "FriendRow");
            ui.set(r + "#Name.Text", f[i][0]).set(r + "#Info.Text", t(f[i][1]));
            gear(r, i != 4);
            String[] a = i == 1 ? new String[]{"#A", "Accept", "#BRed", "Decline"} : i == 3 ? new String[]{"#Go", "Visit", "#BRed", "Remove"} : i == 4 ? new String[]{"#A", "Cancel", "#BRed", "Yes, remove"} : new String[]{"#A", "Add friend"};
            for (int k = 0; k < a.length; k += 2) ui.set(r + a[k] + ".Text", t(a[k + 1])).set(r + a[k] + ".Visible", true);
        }
        save("new 3 friends");
    }

    /** The main menu, one picture per group of buttons, and the island list. */
    static void menu() throws IOException {
        asks();
        newPages();
        String[] hints = {"Pick what you want to do on your island.", "Pick where you want to go.", "Vote, do bounties, and see how you rank.", "New here? Start with the first steps.", "Who are you in these islands? Your card shows it."};
        for (int k = 0; k < 5; k++) {
            open("IslandMenuPage");
            ui.set("#Page" + k + ".Visible", true).set("#TabOn" + k + ".Visible", true).set("#TabGear" + k + ".Visible", false).set("#Hint.Text", t(hints[k])).set("#PageTitle.Text", t(new String[]{"Your island", "Explore", "Votes and rewards", "Help", "My character"}[k]));
            if (k > 1) ui.set("#Back.Visible", true);
            if (k == 0) ui.set("#IslandName.Visible", true).set("#IslandName.Text", "Puffrise Isle");
            if (k == 4) ui.set("#MyName.Text", "Arseno").set("#MyTitle.Text", fr ? "Bâtisseur, Explorateur" : "Builder, Explorer").set("#MyRank.Text", t("Rank") + ": " + t("Starter")).set("#MyLicences.Text", t("Island licences") + ": 1");
            save("menu " + (k + 1));
        }
        for (boolean make : new boolean[]{true, false}) {   // no island yet; an owner who can't make another
            open("IslandMenuPage");
            ui.set("#Page0.Visible", true).set("#TabOn0.Visible", true).set("#TabGear0.Visible", false).set("#Hint.Text", t(make ? "You don't have an island yet. Press Make a new island to start." : hints[0]));
            if (make) for (String id : new String[]{"#Row1", "#Row3", "#Row4", "#Row5", "#Visitors", "#Card", "#SetVisit", "#SetVisitSpawn", "#Border", "#Home", "#Gap1", "#Gap2"}) ui.set(id + ".Visible", false);
            ui.set("#Row0.Visible", make).set("#Row1.Visible", !make);
            save(make ? "menu 1 no island" : "menu 1 one island");
        }
open("IslandListPage");
ui.append("#Rows", P + "IslandListRow.ui");
ui.set("#Rows[0] #Name.Text", fr ? "1. Île de Miri" : "1. Miri's island").set("#Rows[0] #Votes.Text", "14").set("#Rows[0] #Info.Text", t("Crystal Caverns") + ", 180").set("#Rows[0] #Visit.Text", t("Visit")).set("#Rows[0] #Vote.Text", t("Vote"));
        ui.set("#TabAll.Visible", false).set("#TabAllOn.Visible", true).set("#PageLabel.Text", "Page 1 / 1");
        ui.set("#WeekLabel.Text", fr ? "Semaine de vote 2026-W52 : un vote par joueur, modifiable à tout moment. 24 île(s) en tout." : "Vote week 2026-W52: one vote per player, change it any time. 24 island(s) in all.");
        ui.set("#WinnerLabel.Text", (fr ? "Trophée : " : "Trophy: ") + (fr ? "Miri (île n° 1) a gagné la semaine 2026-W51 avec 3 votes." : "Miri's island #1 won 2026-W51 with 3 votes."));
        for (String[] x : new String[][]{{"#TabMine", "Your islands", "Tes îles"}, {"#TabOthers", "Other players' islands", "Îles des autres joueurs"}, {"#TabAll", "All islands", "Toutes les îles"}}) ui.set(x[0] + ".Text", fr ? x[2] : x[1]).set(x[0] + "On.Text", fr ? x[2] : x[1]);
        ui.set("#Sort.Text", fr ? "Tri : plus de votes" : "Sort: most votes");
        save("island list");
    }

    /** Admins only, so in English only. Another part of the list: -Dgroup=menus -Dfrom=20. */
    static void checklist() throws IOException {
        if (fr) return;
        List<String[]> cats = new ArrayList<>(), tests = new ArrayList<>();
        String json = Files.readString(Path.of("src/main/resources/testing-checklist.json"));
        Matcher c = Pattern.compile("\\{ \"id\": \"(\\w+)\", \"title\": \"([^\"]+)\"").matcher(json);
        while (c.find()) cats.add(new String[]{c.group(1), c.group(2)});
        for (String l : json.split("\n")) {
            if (!l.contains("\"expect\"")) continue;
            String[] f = {"category", "name", "expect", "give", "go", "pull", "version"}, v = new String[f.length];
            for (int i = 0; i < f.length; i++) {
                Matcher m = Pattern.compile("\"" + f[i] + "\": \"([^\"]*)\"").matcher(l);
                v[i] = m.find() ? m.group(1) : null;
            }
            tests.add(v);
        }
        for (int k = 0; k < 3; k++) {   // 0 a group of tests, 1 with an X and its reasons, 2 the form
            open("Checklist");
            String group = System.getProperty("group", k == 1 ? "second" : "creator");
            int skip = Integer.getInteger("from", 0);
            ui.set("#Count.Text", "41 good, 2 with an X, 67 left").set("#Version.Text", "Version 0.16.0 (Pull #24)").set("#Progress #Bar.Value", 0.37).set("#Looking.Text", "You look at: Rock_Stone_Cobble_Stairs (12 90 -33)");
            for (int i = 0; i < cats.size(); i++) {
                String r = row("#Cats", i, "ChecklistCat"), id = cats.get(i)[0];
                ui.set(r + "#Cat.Text", cats.get(i)[1]).set(r + "#CatOn.Text", cats.get(i)[1]);
                tab(r + "#Cat", k < 2 && id.equals(group));
                long n = tests.stream().filter(x -> x[0].equals(id)).count();
                String num = i == 7 ? "#NumBad" : i < 3 ? "#NumDone" : "#Num";
                ui.set(r + num + ".Text", i == 7 ? "2 X" : (i < 3 ? n : i) + " / " + n).set(r + num + ".Visible", true);
                if (id.equals(group)) ui.set("#CatPlate #Title.Text", k == 2 ? "Add a test" : cats.get(i)[1]);
            }
            int n = 0;
            for (String[] x : tests) {
                if (k == 2 || !x[0].equals(group) || n > 5 || skip-- > 0) continue;
                String r = row("#Rows", n, "ChecklistRow");
                ui.set(r + "#Name.Text", x[1]).set(r + "#Expect.Text", x[2]).set(r + "#From.Text", "pull #" + x[5] + ", " + x[6]);
                ui.set(r + "#GemOk.Visible", n == 0).set(r + "#GemBad.Visible", n == 1);
                if (x[3] != null) ui.set(r + "#ItemBox.Visible", true).set(r + "#Give.Visible", true).set(r + "#Icon.ItemId", x[3].split("[*,]")[0]).set(r + "#ItemName.Text", x[3].replace("SkyIslands_", "").replace('_', ' '));
                ui.set(r + "#Go.Visible", x[4] != null);
                n++;
            }
            if (k == 1) {
                ui.set("#Reasons.Visible", true).set("#ReasonsTitle.Text", "What's wrong with it?  (Shared chest)").set("#StatusText.Text", "X saved, with a report file. Pick what's wrong below, if you like.");
                tab("#R2", true);
            }
            if (k == 2) {
                ui.set("#Form.Visible", true).set("#RowsArea.Visible", false).set("#Add.Visible", false).set("#Form #Name.Value", "Lantern works").set("#Form #Expect.Value", "It lights up at night.");
                ui.set("#ItemText.Text", "Save the item in my hand (Furniture_Crude_Chest_Small x1)").set("#PlaceText.Text", "Save this place (12.5 90.0 -33.2)").set("#Group.Text", "4. Island creator and map");
                ui.set("#FormHint.Text", "Saving the hand gives the item with Get it. Saving the place makes Take me there go here, in this world only.");
                tab("#SaveItem", true);
            }
            save("checklist " + (k + 1));
        }
    }

    /** Pull #25: the list page (ui/SheetPage), three kinds, and the big title. */
    static void sheets() throws IOException {
        open("SheetPage");
        ui.set("#PageTitle.Text", t("Sky Bounties")).set("#Hint.Visible", true).set("#Hint.Text", t("New ones every Sunday evening, Québec time. Carry the items in your hotbar or bag, then press Hand in."));
        ui.set("#Goal.Visible", true).set("#Goal #Progress #Bar.Value", 0.333).set("#GoalText.Text", "1 / 3").set("#Go.Visible", true).set("#Go.Text", t("Hand in items"));
        String[][] g = {{"Food_Bread", "Bread", "32", "32", "50", "Tool_Pickaxe_Iron", "1"}, {"Rock_Stone_Cobble_Stairs", "Cobblestone Stairs", "12", "64", "80", "", ""}, {"Container_Bucket", "Bucket", "0", "2", "25", "Food_Bread", "8"}};   // Pull #38: with coins
        for (int i = 0; i < 3; i++) {
            String r = row("#Rows", i, "SheetGoal");
            ui.set(r + "#Icon.ItemId", g[i][0]).set(r + "#Name.Text", g[i][1]).set(r + "#Count.Text", g[i][2] + " / " + g[i][3]).set(r + "#Points.Text", fr ? "+" + g[i][4] + " de renommée" : "+" + g[i][4] + " Sky Renown");
            ui.set(r + "#Coins.Visible", true).set(r + "#Coins.Text", fr ? "+" + 5 * Integer.parseInt(g[i][4]) + " pièces" : "+" + 5 * Integer.parseInt(g[i][4]) + " coins");
            ui.set(r + "#Progress #Bar.Value", Double.parseDouble(g[i][2]) / Double.parseDouble(g[i][3]));
            if (i == 0) ui.set(r + "#Done.Visible", true).set(r + "#Done.Text", t("Done"));
            else if (!g[i][5].isEmpty()) ui.set(r + "#Reward.Visible", true).set(r + "#RewardText.Text", "x" + g[i][6]).set(r + "#RewardIcon.ItemId", g[i][5]);
        }
        ui.set("#SignBounty.Visible", true);
        save("list bounties");

        open("SheetPage");
        ui.set("#PageTitle.Text", t("Block log")).set("#Hint.Visible", true).set("#Hint.Text", fr ? "Changements de blocs sur l'île de SableQuinn, le plus récent en premier. Victime de grief ? Utilise /report <joueur> <raison>."
                : "Block changes on SableQuinn's island, newest first. Griefed? Use /report <player> <reason>.");
        ui.set("#PickBar.Visible", true).set("#PickLabel.Text", t("Show changes by"));
        ui.set("#Pager.Visible", true).set("#PageLabel.Text", "1 / 4").set("#Prev.Disabled", true);
        for (int i = 0; i < 10; i++) {
            String r = row("#Rows", i, "SheetRow");
            ui.set(r + "#Text.Text", (i % 3 == 0 ? fr ? "Miri a cassé Rock_Stone_Cobble en " : "Miri broke Rock_Stone_Cobble at " : fr ? "Miri a posé Wood_Oak_Planks en " : "Miri placed Wood_Oak_Planks at ") + (510 + i) + " 128 " + (-300 - i));
            if (i % 3 == 0) ui.set(r + "#GemTeal.Visible", false).set(r + "#GemGold.Visible", true);
            ui.set(r + "#Right.Visible", true).set(r + "#Right.Text", fr ? "il y a " + (i + 2) + " min" : (i + 2) + "m ago");
        }
        ui.set("#SignLog.Visible", true);
        save("list block log");

        open("TitleHud");
        ui.set("#BigTitle.Text", t("Welcome to The Floating Isles")).set("#BigTitleSecond.Text", t("Take your Island licence in your hand and right click to make your island"));
        save("big title");
        open("ChatLineHud");
        ui.set("#ChatLineText.Text", fr ? "Tu parles dans le chat français." : "You're talking in the English chat.");
        save("chat line");
    }

    /** Pull #30: the line under the crosshair at a platform to hop on, and the one when it's full. */
    static void ride() throws IOException {
        String[][] lines = {{"ride 1 balloon", "Ride the balloon"}, {"ride 2 whale", "Ride the sky whale"}, {"ride 3 full", "This sky whale is full"}};
        for (int i = 0; i < 3; i++) {
            open("RideHint");
            ui.set("#RideText.Text", t(lines[i][1])).set("#RideKey.Visible", i < 2).set("#RideFull.Visible", i == 2);
            save(lines[i][0]);
        }
    }

    /** Pull #45: the key hints, in every situation, at the place they have on a screen of 1920 by 1080. */
    static void prompts() throws IOException {
        String[][] when = {{"walking", "Menu", "Bag", "Map", "Chat"}, {"no island", "Make", "Bag", "Map", "Chat"}, {"falling", "Glider"}, {"riding", "Off", "Menu", "Map"},
                {"a player", "Card", "Menu", "Bag", "Chat"}, {"water", "Swim", "Menu", "Map"}, {"admin", "Tests", "Menu", "Bag", "Map", "Chat"}};
        for (String[] w : when) {
            open("ActionPromptsHud");
            for (int i = 1; i < w.length; i++) ui.set("#Row" + w[i] + ".Visible", true);
            save("prompts " + w[0]);
        }
    }

    /** Pull #30: the All commands page, with the real texts of commands.json. */
    static void commands() throws IOException {
        commandList("island", 5);
        save("commands 1 list");
        commandList("friends", 8);
        commandPop("/i trust", -1);
        save("commands 2 pop-up");
        commandList("market", 8);
        commandPop("/market unclaim", 0);
        save("commands 3 are you sure");
        commandList("friends", 14);
        commandPop("/i permissions", -1);
        save("commands 4 long words");
        commandList("alobby", 14);
        save("commands 5 admins");
    }

    static void commandList(String group, int groups) throws IOException {
        open("CommandsPage");
        ui.set("#Hint.Text", t("Click a command to read all about it. Its key runs it, or writes it in the chat when something is missing."));
        var file = com.google.gson.JsonParser.parseString(Files.readString(Path.of("src/main/resources/commands.json"))).getAsJsonObject().getAsJsonArray("groups");
        for (int i = 0; i < groups; i++) {
            var g = file.get(i).getAsJsonObject();
            String title = g.get(fr ? "fr" : "en").getAsString(), at = row("#Groups", i, "ChecklistCat");
            boolean on = g.get("id").getAsString().equals(group);
            tab(at + "#Cat", on);
            ui.set(at + (on ? "#CatOn" : "#Cat") + ".Text", title);
            if (on) ui.set("#GroupPlate #Title.Text", title);
        }
        int n = 0;
        var guide = com.skyislands.command.CommandGuide.get();
        for (var e : guide.entries()) {
            if (!guide.in(e, group)) continue;
            String at = row("#Rows", n++, "CommandRow");
            ui.set(at + "#Name.Text", e.name()).set(at + "#Info.Text", e.about(fr)).set(at + (e.forms().get(0).ready() ? "#Run" : "#Write") + ".Visible", true);
        }
    }

    static void commandPop(String name, int sure) throws IOException {
        var e = com.skyislands.command.CommandGuide.get().entries().stream().filter(c -> c.name().equals(name)).findFirst().orElseThrow();
        ui.set("#Pop.Visible", true).set("#Gears.Visible", false).set("#PopName.Text", e.name()).set("#PopAbout.Text", e.about(fr)).set("#PopMore.Text", e.more(fr));
        ui.set("#PopHint.Text", sure < 0 ? "" : t("Are you sure? Press the red key to do it."));
        int n = 0;
        for (var f : e.forms()) {
            String at = row("#Forms", n, "CommandForm"), what = fr ? f.fr() : f.en();
            ui.set(at + "#Form.Text", e.shown(f, fr)).set(at + "#What.Text", what.isEmpty() ? e.about(fr) : what).set(at + (!f.ready() ? "#Write" : sure == n ? "#Sure" : "#Run") + ".Visible", true);
            n++;
        }
        n = 0;
        for (var w : e.words(fr)) {
            note("#Words", n++, w.shown(), w.means());
            ui.set("#WordsBox.Visible", true);
        }
        n = 0;
        if (!e.example().isEmpty()) note("#Notes", n++, t("For example"), e.example());
        if (!e.also().isEmpty()) note("#Notes", n++, t("Same as"), e.also());
        note("#Notes", n, t("Who can use it"), e.who(fr));
    }

    static void note(String in, int i, String word, String means) throws IOException {
        String at = row(in, i, com.skyislands.cards.TextFit.lines(means, 15, 640) > 1 ? "CommandNoteTall" : "CommandNote");
        ui.set(at + "#Word.Text", word).set(at + "#Means.Text", means);
    }

    interface Page {
        void draw() throws IOException;
    }

    public static void main(String[] a) throws Exception {
        out = Path.of(a.length > 0 ? a[0] : "build/clockwork-previews");
        Files.createDirectories(out);
        String only = a.length > 1 ? a[1] : "all";
        if (a.length > 2) scale = Double.parseDouble(a[2]);
        for (String f : new String[]{"fr-messages.txt", "fr-ui.txt"}) for (String l : Files.readAllLines(LANG.resolve(f))) {
            int i = l.indexOf(" => ");
            if (i > 0) FR.put(l.substring(0, i).trim(), l.substring(i + 4).trim());
        }
        Map<String, Page> pages = new LinkedHashMap<>();
        pages.put("menu", PagePreviews::menu);
        pages.put("settings", PagePreviews::settings);
        pages.put("chests", PagePreviews::chests);
        pages.put("language", PagePreviews::language);
        pages.put("market", PagePreviews::market);
        pages.put("new38", PagePreviews::new38);
        pages.put("new61", PagePreviews::new61);
        pages.put("new62", PagePreviews::new62);
        pages.put("new39", PagePreviews::new39);
        pages.put("typed", PagePreviews::typed);
        pages.put("welcome", PagePreviews::welcome);
        pages.put("creator", PagePreviews::creator);
        pages.put("map", PagePreviews::map);
        pages.put("cards", PagePreviews::cards);
        pages.put("people", PagePreviews::people);
        pages.put("spots", PagePreviews::spots);
        pages.put("lists", PagePreviews::sheets);
        pages.put("checklist", PagePreviews::checklist);
        pages.put("commands", PagePreviews::commands);
        pages.put("ride", PagePreviews::ride);
        pages.put("prompts", PagePreviews::prompts);
        pages.put("chat", PagePreviews::chat);
        pages.put("arrival", PagePreviews::arrival);
        for (int k = 0; k < 2; k++) {
            fr = k == 1;
            for (var e : pages.entrySet()) if (only.equals("all") || only.contains(e.getKey())) e.getValue().draw();
        }
        System.out.println("pages drawn in " + out);
    }
}
