package com.skyislands.cards;

import com.hypixel.hytale.assetstore.AssetPack;
import com.hypixel.hytale.protocol.PlayerSkin;
import com.hypixel.hytale.server.core.cosmetics.CosmeticRegistry;
import com.hypixel.hytale.server.core.cosmetics.CosmeticsModule;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** Pull #31: draws random players from Hytale's own files. With an argument: also saves them side by side as that picture. */
public class AvatarTest {
    static int ok, failed;

    static void check(boolean good, String what) {
        if (good) System.out.println("ok " + ++ok + " " + what);
        else {
            failed++;
            System.out.println("FAIL " + what);
        }
    }

    public static void main(String[] a) throws Exception {
        Path zip = null;
        for (String s : new String[]{"C:/SkyIslandsTestRun/Assets.zip", "C:/HytaleServerTest/Assets.zip"}) if (zip == null && Files.exists(Path.of(s))) zip = Path.of(s);
        if (zip == null) {
            System.out.println("no Assets.zip here, nothing tested");
            return;
        }
        try (FileSystem fs = FileSystems.newFileSystem(zip)) {
            Path root = fs.getPath("/");
            CosmeticRegistry r = new CosmeticRegistry(new AssetPack(zip, "test", root, fs, true, null, AssetPack.PackSource.values()[0]));
            // Hytale's own maker of random looks, without starting a server
            Field u = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            u.setAccessible(true);
            CosmeticsModule module = (CosmeticsModule) ((sun.misc.Unsafe) u.get(null)).allocateInstance(CosmeticsModule.class);
            Field f = CosmeticsModule.class.getDeclaredField("registry");
            f.setAccessible(true);
            f.set(module, r);
            Set<String> missing = new HashSet<>();
            int across = 6, many = 24, size = 128;
            BufferedImage sheet = new BufferedImage(across * size, many / across * size, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = sheet.createGraphics();
            g.setColor(new Color(0x1B1B52));
            g.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
            Set<Integer> different = new HashSet<>();
            long time = System.nanoTime();
            for (int i = 0; i < many; i++) {
                PlayerSkin skin = module.generateRandomSkin(new Random(31 + i));
                List<AvatarPainter.Part> parts = AvatarLook.parts(skin, r);
                BufferedImage img = AvatarPainter.paint(parts, n -> {
                    try {
                        Path p = root.resolve("Common").resolve(n);
                        if (!Files.exists(p)) missing.add(n);
                        return Files.exists(p) ? Files.readAllBytes(p) : null;
                    } catch (java.io.IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                }, size);
                check(img != null && parts.size() >= 7, "player " + i + " is drawn from " + parts.size() + " pieces");
                if (img == null) continue;
                int full = 0, hash = 0;
                for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
                    if (img.getRGB(x, y) >>> 24 > 128) full++;
                    hash = 31 * hash + img.getRGB(x, y);
                }
                different.add(hash);
                check(full > size * size / 4 && full < size * size * 0.95 && img.getRGB(size / 2, size / 2) >>> 24 == 255, "player " + i + " fills the picture: " + full);
                g.drawImage(img, i % across * size, i / across * size, null);
            }
            check(different.size() == many, "every player looks different: " + different.size());
            check(missing.isEmpty(), "files that aren't in the game: " + missing);
            System.out.println("one picture takes " + (System.nanoTime() - time) / 1_000_000 / many + " ms");
            if (a.length > 0) ImageIO.write(sheet, "png", Path.of(a[0]).toFile());
        }
        System.out.println(ok + " ok, " + failed + " FAIL");
        if (failed > 0) System.exit(1);
    }
}
