package com.skyislands.market;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Job 98: the ten shops of the Sky Market, run by the server: what each sells and buys. The list is sky-shops.json in the mod; a copy of it in the data
 * folder wins. Plain Java, so ShopsTest can check it. A shop never pays more than {@link #PAYS_AT_MOST} of what it asks, and every player gets at most
 * {@link #coinsADay} coins a day from all shops together: selling is a little extra, not a job.
 */
public final class SkyShops {

    public static final String FILE = "sky-shops.json";
    static final double PAYS_AT_MOST = 0.42;

    /** One thing on the shelf. {@code buy} = what a player pays for {@code amount} of them, {@code sell} = what the shop pays for as many. 0 = not that way. */
    public record Good(@Nonnull String item, int amount, int buy, int sell) {
    }

    public record Shop(@Nonnull String id, @Nonnull String en, @Nonnull String fr, @Nonnull String lineEn, @Nonnull String lineFr, @Nonnull String icon, @Nonnull List<Good> goods) {
        @Nonnull
        public String name(boolean french) {
            return french ? fr : en;
        }

        @Nonnull
        public String line(boolean french) {
            return french ? lineFr : lineEn;
        }

        @Nullable
        public Good good(@Nonnull String item) {
            for (Good g : goods) if (g.item.equals(item)) return g;
            return null;
        }
    }

    public final int coinsADay;
    public final List<Shop> shops;

    private SkyShops(int coinsADay, List<Shop> shops) {
        this.coinsADay = coinsADay;
        this.shops = List.copyOf(shops);
    }

    @Nullable
    public Shop shop(@Nonnull String id) {
        for (Shop s : shops) if (s.id.equals(id)) return s;
        return null;
    }

    /** The admin's own list, or the one in the mod. An admin's file with a mistake in it throws, with the mistake in words. */
    @Nonnull
    public static SkyShops load(@Nullable Path folder) throws IOException {
        Path own = folder == null ? null : folder.resolve(FILE);
        if (own != null && Files.exists(own)) return read(Files.readString(own, StandardCharsets.UTF_8));
        try (InputStream in = SkyShops.class.getResourceAsStream("/" + FILE)) {
            if (in == null) throw new IOException(FILE + " is not in the mod");
            return read(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Nonnull
    public static SkyShops read(@Nonnull String json) throws IOException {
        try {
            JsonObject all = JsonParser.parseString(json).getAsJsonObject();
            List<Shop> shops = new ArrayList<>();
            Set<String> ids = new HashSet<>();
            for (JsonElement e : all.getAsJsonArray("shops")) {
                JsonObject s = e.getAsJsonObject();
                List<Good> goods = new ArrayList<>();
                Set<String> items = new HashSet<>();
                String id = s.get("id").getAsString();
                if (!id.matches("[a-z-]{2,24}") || !ids.add(id)) throw new IOException("shop id \"" + id + "\" is used twice or has other signs than a-z and -");
                for (JsonElement g : s.getAsJsonArray("goods")) {
                    JsonArray a = g.getAsJsonArray();
                    Good good = new Good(a.get(0).getAsString(), a.get(1).getAsInt(), a.get(2).getAsInt(), a.get(3).getAsInt());
                    String no = why(good);
                    if (no != null) throw new IOException(id + ", " + good.item + ": " + no);
                    if (!items.add(good.item)) throw new IOException(id + ", " + good.item + ": it is in this shop twice");
                    goods.add(good);
                }
                shops.add(new Shop(id, s.get("en").getAsString(), s.get("fr").getAsString(), s.get("lineEn").getAsString(), s.get("lineFr").getAsString(), s.get("icon").getAsString(), List.copyOf(goods)));
            }
            loops(shops);
            return new SkyShops(Math.max(0, all.get("coinsADay").getAsInt()), shops);
        } catch (RuntimeException e) {
            throw new IOException(FILE + " can't be read: " + e.getMessage(), e);
        }
    }

    /** What is wrong with a line, or null. */
    @Nullable
    static String why(@Nonnull Good g) {
        if (g.amount < 1 || g.amount > 100) return "the amount must be 1 to 100";
        if (g.buy < 0 || g.sell < 0 || g.buy > 1_000_000) return "a price can't be below 0";
        if (g.buy == 0 && g.sell == 0) return "it has no price at all";
        if (g.buy > 0 && g.sell > g.buy * PAYS_AT_MOST) return "the shop would pay too much: at most " + (int) (g.buy * PAYS_AT_MOST);
        return null;
    }

    /** Buying in one shop and selling in another must never earn coins. */
    private static void loops(List<Shop> shops) throws IOException {
        for (Shop a : shops) for (Good x : a.goods) for (Shop b : shops) for (Good y : b.goods)
            if (x.buy > 0 && y.sell > 0 && x.item.equals(y.item) && (double) y.sell / y.amount > PAYS_AT_MOST * x.buy / x.amount)
                throw new IOException(x.item + " costs less at " + a.en + " than " + b.en + " pays for it");
    }

    /** What the shops may still pay this player today. */
    public int left(long soldToday) {
        return (int) Math.max(0, coinsADay - soldToday);
    }
}
