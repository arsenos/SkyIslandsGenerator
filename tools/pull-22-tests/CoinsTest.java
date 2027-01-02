package com.skyislands.market;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Jobs 98 and 102: what a player earns and spends in a week, and the ten shops' list. Numbers only, no money moves. */
public class CoinsTest {
    static int bad;

    static void check(String what, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) bad++;
    }

    static boolean refused(String goods) {
        try {
            SkyShops.read("{\"coinsADay\": 100, \"shops\": [" + goods + "]}");
            return false;
        } catch (java.io.IOException e) {
            return true;
        }
    }

    static String shop(String id, String goods) {
        return "{\"id\": \"" + id + "\", \"en\": \"" + id + "\", \"fr\": \"x\", \"lineEn\": \"x\", \"lineFr\": \"x\", \"icon\": \"x\", \"goods\": [" + goods + "]}";
    }

    public static void main(String[] a) throws Exception {
        MarketConfig c = new MarketConfig();
        // three bounties a week: one easy, one medium, one hard (Bounties picks one from each third, 5 to 80 points)
        int days = 7 * c.coinsPerDay, low = (5 + 20 + 50) * c.coinsPerBountyPoint, high = (10 + 30 + 80) * c.coinsPerBountyPoint, vote = c.coinsPerVote;
        SkyShops s = SkyShops.load(null);
        int shops = 7 * s.coinsADay;
        System.out.println("     a week: daily " + days + ", bounties " + low + " to " + high + ", vote " + vote + ", shops at most " + shops);
        check("daily reward 25, 5 a bounty point, 10 a vote", c.coinsPerDay == 25 && c.coinsPerBountyPoint == 5 && c.coinsPerVote == 10);
        check("somebody who only logs in can buy an animal a week", days >= c.eggPrices.values().stream().mapToInt(x -> x).min().orElse(0));
        check("a player who does the bounties earns 500 to 1000 a week", days + low + vote >= 500 && days + high + vote <= 1000);
        check("selling to the shops is never more than playing: at most " + shops, shops <= days + high);
        check("a horse takes a few days, not one and not a month", c.eggPrices.get("horse") > c.coinsPerDay * 3 && c.eggPrices.get("horse") < days + low);
        check("one vote is a thank you, not a job", vote <= c.coinsPerDay);

        check("ten shops", s.shops.size() == 10 && s.coinsADay == 100);
        boolean fair = true, words = true;
        int items = 0;
        for (SkyShops.Shop x : s.shops) {
            words &= !x.en().isBlank() && !x.fr().isBlank() && !x.lineEn().isBlank() && !x.lineFr().isBlank();
            words &= x.goods().size() >= 5 && x.goods().size() <= 10 && s.shop(x.id()) == x;
            for (SkyShops.Good g : x.goods()) {
                items++;
                fair &= g.buy() == 0 || g.sell() <= g.buy() * 0.42;
            }
        }
        check(items + " goods: no shop pays more than 42 percent of its price", fair);
        check("every shop has both languages and 5 to 10 goods", words);
        check("what is left today", s.left(0) == 100 && s.left(60) == 40 && s.left(500) == 0);
        check("a shop that pays too much is refused", refused(shop("aa", "[\"X\", 1, 10, 9]")));
        check("buy here, sell there for more: refused", refused(shop("aa", "[\"X\", 1, 10, 0]") + "," + shop("bb", "[\"X\", 1, 0, 8]")));
        check("the same in packs: refused", refused(shop("aa", "[\"X\", 10, 20, 0]") + "," + shop("bb", "[\"X\", 1, 0, 3]")));
        check("no price, twice the same, a bad id: refused", refused(shop("aa", "[\"X\", 1, 0, 0]")) && refused(shop("aa", "[\"X\", 1, 5, 0], [\"X\", 1, 5, 0]")) && refused(shop("A 1", "[\"X\", 1, 5, 0]")));
        Path f = Files.createTempDirectory("shops");
        Files.writeString(f.resolve(SkyShops.FILE), "{\"coinsADay\": 5, \"shops\": [" + shop("aa", "[\"X\", 1, 10, 4]") + "]}");
        check("the admin's own list wins", SkyShops.load(f).shops.equals(List.of(SkyShops.load(f).shop("aa"))) && SkyShops.load(f).coinsADay == 5);
        System.out.println(bad == 0 ? "ALL GOOD" : bad + " FAILED");
        if (bad > 0) System.exit(1);
    }
}
