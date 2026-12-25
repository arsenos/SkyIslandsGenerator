import javax.imageio.*;
import javax.imageio.metadata.*;
import javax.imageio.stream.FileImageOutputStream;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.*;
import java.util.List;
import java.util.Random;

/**
 * The preview pictures of the Clockwork look, for Sam. Everything on them is drawn from the .ui files and the pictures of the
 * draft folder, with example islands and players. java tools/clockwork/Previews.java [folder] [folder of the old Common] [x = no moving picture]
 */
public class Previews {

    static final List<Path> ROOTS = List.of(Path.of("src/main/resources/Common"));
    static final String P = "Pages/SkyIslands/";

    /** A quiet blocky sky with two islands, so the menus aren't judged on a black page. */
    static BufferedImage sky(int w, int h) {
        BufferedImage b = new BufferedImage(w / 8, h / 8, BufferedImage.TYPE_INT_RGB);
        Random r = new Random(4);
        for (int y = 0; y < b.getHeight(); y++) for (int x = 0; x < b.getWidth(); x++) {
            double t = Math.floor(12.0 * y / b.getHeight()) / 12;
            b.setRGB(x, y, ClockworkArt.mix(0x5B86D6, 0xF0C9B8, t));
        }
        for (int i = 0; i < 9; i++) cloud(b, r.nextInt(b.getWidth()), r.nextInt(b.getHeight()), 14 + r.nextInt(20));
        island(b, b.getWidth() / 9, b.getHeight() * 6 / 10, 22);
        island(b, b.getWidth() * 9 / 10, b.getHeight() * 4 / 10, 17);
        return b;
    }

    static void cloud(BufferedImage b, int x, int y, int n) {
        for (int j = 0; j < 4; j++) for (int i = 0; i < n - j * 4; i++) if (x + i + j * 2 < b.getWidth() && y - j >= 0) b.setRGB(x + i + j * 2, y - j, j == 0 ? 0xD5DCF2 : 0xF4F6FF);
    }

    static void island(BufferedImage b, int cx, int cy, int half) {
        for (int j = 0; j < half; j++) for (int i = -half + j; i <= half - j; i++) {
            int x = cx + i, y = cy + j;
            if (x < 0 || y >= b.getHeight() || x >= b.getWidth()) continue;
            b.setRGB(x, y, j < 2 ? 0x6DB04A : j < 5 ? 0x8A5E3C : (i + j) % 5 == 0 ? 0x6E6A78 : 0x827E8E);
        }
        for (int j = 1; j < 9; j++) if (cy - j >= 0 && cx + 4 < b.getWidth()) b.setRGB(cx + 4, cy - j, 0x6B4A2E);
        for (int j = 8; j < 14; j++) for (int i = -4; i <= 4; i++) if (cx + 4 + i >= 0 && cx + 4 + i < b.getWidth() && cy - j >= 0 && Math.abs(i) + Math.abs(j - 10) < 7) b.setRGB(cx + 4 + i, cy - j, (i + j) % 3 == 0 ? 0x4C8E3E : 0x5FA84C);
    }

    static UiPreview menu(int page) throws IOException {
        UiPreview ui = new UiPreview(ROOTS, 1500, 1080);
        ui.append(P + "IslandMenuPage.ui");
        ui.set("#Hint.Text", new String[]{"Pick what you want to do. You can also type the commands: see All commands.", "Pick where you want to go.", "Vote, do bounties, and see how you rank.", "New here? Start with the first steps."}[page]);
        String[] far = {"Starter Lobby: 3761 blocks NE", "Market Island: 3417 blocks NE", "Survival Gate (found by Miri): 3829 blocks NE", "#1 Glassreach (14 votes): 910 blocks W", "#2 Puffrise Isle (11 votes): 1204 blocks S", "#3 Miri's island 1 (9 votes): 2210 blocks SE"};
        if (page == 1) ui.set("#Stuck.Visible", false).set("#StuckRow.Visible", true);   // on an island with a card in use
        for (int i = 0; i < far.length; i++) ui.set("#Place" + i + ".Text", far[i]).set("#Place" + i + ".Visible", true);
        ui.set("#Page" + page + ".Visible", true).set("#TabOn" + page + ".Visible", true).set("#TabGear" + page + ".Visible", false);
        return ui;
    }

    static UiPreview list() throws IOException {
        UiPreview ui = new UiPreview(ROOTS, 1500, 1080);
        ui.append(P + "IslandListPage.ui");
        ui.set("#WeekLabel.Text", "The weekly vote ends in 3 days. Vote for the island you like the most!");
        ui.set("#WinnerLabel.Text", "Last week's winner: Glassreach");
        ui.set("#TabAll.Visible", false).set("#TabAllOn.Visible", true).set("#PageLabel.Text", "Page 1 / 3").set("#Prev.Visible", false).set("#P3.Visible", false).set("#P4.Visible", false).set("#P0.Visible", false).set("#P0On.Visible", true);
        Object[][] rows = {{"1. Glassreach", "Crystal, 180 wide", 14, true}, {"2. Puffrise Isle", "Cloud meadow, 140 wide", 11, true}, {"3. My first island  (yours)", "Oak forest, 160 wide", 9, true},
                {"4. Sunspire", "Desert, 200 wide", 7, false}, {"5. Verdant Drift", "Jungle, 220 wide", 6, true}, {"6. Caldera Rock", "Volcanic, 150 wide", 4, false},
                {"7. Driftwood Reach", "Autumn forest, 130 wide", 3, false}, {"8. The Quiet Garden", "Cherry, 120 wide", 3, true}, {"9. Frosthollow", "Snowy pines, 170 wide", 2, false},
                {"10. Harbor of Lamps", "Swamp, 190 wide", 1, false}, {"11. Amber Steps", "Savanna, 160 wide", 1, true}, {"12. Nimbus", "Cloud meadow, 100 wide", 0, false}};
        for (int i = 0; i < rows.length; i++) {
            String r = "#Rows[" + i + "] ";
            boolean own = i == 2;
            ui.append("#Rows", P + "IslandListRow.ui");
            ui.set(r + "#Name.Text", rows[i][0]).set(r + "#Info.Text", rows[i][1]).set(r + "#Votes.Text", rows[i][2] + "");
            ui.set(r + "#Online.Visible", rows[i][3]).set(r + "#Away.Visible", !(Boolean) rows[i][3]);
            ui.set(r + "#Mine.Visible", own).set(r + "#Vote.Visible", !own && i != 0).set(r + "#Delete.Visible", own);
        }
        ui.state("#Rows[4] #Visit", "Hovered");
        return ui;
    }

    static UiPreview cards() throws IOException {
        UiPreview ui = new UiPreview(ROOTS, 1000, 560);
        ui.append(P + "CardHud.ui");
        ui.set("#Big.Visible", true).set("#BigCOZY.Visible", true).set("#BigTitle.Text", "Puffrise Isle").set("#PlainMood.Text", "Cozy");
        ui.set("#PlainStory.Visible", true).set("#PlainStory.Text", "Miri bakes sky bread on the cloud banks each morning and trades it for stories from passing whales. The ovens never go cold.");
        ui.set("#PlainRoles.Visible", true).set("#PlainRoles.Text", "Roles wanted: a gardener, two balloon pilots, a night guard");
        ui.set("#CardRoot.Anchor", java.util.Map.of("Left", 40.0, "Top", 40.0, "Width", 420.0, "Height", 220.0));
        ui.append(P + "CharacterHud.ui");
        ui.set("#FrameGOLDEN.Visible", true).set("#CharName.Text", "Sable Quinn").set("#PlainRole.Text", "Island Guard").set("#PlainHome.Text", "From Sunspire");
        // two cards share their ids, so the second one's story is set through its own root
        ui.set("#CharRoot #PlainRole.Text", "Island Guard").set("#CharRoot #PlainStory.Visible", true);
        ui.set("#CharRoot #PlainStory.Text", "Keeps the lamps lit at the sky gate and waves to every new arrival, even the ones who fall asleep on the glider.");
        ui.set("#CharRoot.Anchor", java.util.Map.of("Left", 520.0, "Top", 40.0, "Width", 250.0, "Height", 276.0));
        return ui;
    }

    /** Pull #27: a Character Card while the player's own picture isn't there yet. */
    static UiPreview nobody() throws IOException {
        UiPreview ui = new UiPreview(ROOTS, 290, 316);
        ui.append(P + "CharacterHud.ui");
        ui.set("#FrameGOLDEN.Visible", true).set("#CharName.Text", "Sable Quinn").set("#Plain.Visible", false).set("#Pictured.Visible", true);
        ui.set("#PicRole.Text", "Role: Island Guard").set("#PicHome.Text", "From: Sunspire").set("#PicStory.Visible", true);
        ui.set("#PicStory.Text", "Keeps the lamps lit at the sky gate and waves to every new arrival.");
        ui.set("#CharRoot.Anchor", java.util.Map.of("Left", 20.0, "Top", 20.0, "Width", 250.0, "Height", 276.0));
        return ui;
    }

    static UiPreview keys() throws IOException {
        UiPreview ui = new UiPreview(List.of(Path.of("tools/clockwork/preview"), ROOTS.get(0)), 1240, 812);
        ui.append(P + "PreviewKeys.ui");
        String[] c = {"Gold", "Purple", "Teal", "Red"};
        for (String k : c) {
            ui.state("#" + k + "Over", "Hovered").state("#" + k + "Down", "Pressed");
            ui.state("#Small" + k + "Over", "Hovered").state("#Small" + k + "Down", "Pressed");
        }
        ui.state("#Locked", "Disabled").state("#SmallLocked", "Disabled");
        return ui;
    }

    static void save(UiPreview ui, Path out, String name, double scale) throws IOException {
        ui.save(out.resolve(name), scale, sky(ui.width, ui.height));
        ui.problems.forEach(p -> System.out.println("  " + name + ": " + p));
    }

    /** The gears turning and one key being pointed at and pressed, as a moving picture. */
    static void film(Path file) throws IOException {
        ImageWriter w = ImageIO.getImageWritersByFormatName("gif").next();
        try (var os = new FileImageOutputStream(file.toFile())) {
            w.setOutput(os);
            w.prepareWriteSequence(null);
            BufferedImage sky = sky(1500, 1080);
            for (int f = 0; f < 24; f++) {
                UiPreview ui = menu(1);
                ui.tick = f;
                ui.state("#Map", f < 7 ? "Default" : f < 13 ? "Hovered" : f < 16 ? "Pressed" : f < 20 ? "Hovered" : "Default");
                BufferedImage im = ui.render(0.75, sky);
                BufferedImage small = new BufferedImage(im.getWidth(), im.getHeight(), BufferedImage.TYPE_BYTE_INDEXED, PALETTE);
                Graphics2D g = small.createGraphics();
                g.setRenderingHint(RenderingHints.KEY_DITHERING, RenderingHints.VALUE_DITHER_DISABLE);
                g.drawImage(im, 0, 0, null);
                g.dispose();
                IIOMetadata m = w.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(small), null);
                String n = m.getNativeMetadataFormatName();
                IIOMetadataNode root = (IIOMetadataNode) m.getAsTree(n);
                IIOMetadataNode gc = (IIOMetadataNode) root.getElementsByTagName("GraphicControlExtension").item(0);
                gc.setAttribute("delayTime", "18");
                gc.setAttribute("disposalMethod", "none");
                IIOMetadataNode ext = new IIOMetadataNode("ApplicationExtensions"), app = new IIOMetadataNode("ApplicationExtension");
                app.setAttribute("applicationID", "NETSCAPE");
                app.setAttribute("authenticationCode", "2.0");
                app.setUserObject(new byte[]{1, 0, 0});
                ext.appendChild(app);
                root.appendChild(ext);
                m.setFromTree(n, root);
                w.writeToSequence(new IIOImage(small, null, m), null);
            }
            w.endWriteSequence();
        }
    }

    /** 256 colors made of the style's own colors and the steps between them. */
    static final java.awt.image.IndexColorModel PALETTE = palette();

    static java.awt.image.IndexColorModel palette() {
        int[] base = {0xD9A441, 0xF6E3A8, 0x7A5520, 0xC4703A, 0x6E3A1E, 0x7A4FE0, 0xA98BFF, 0x3D2196, 0x4FD1D9, 0x146B78, 0x17A3B0, 0x7DF0EE, 0xD9435E, 0xFF9BA9, 0x7A1830, 0x12133C,
                0x1B1B52, 0x2A1C6B, 0xFFFFFF, 0xB9B2E8, 0xFFF3D0, 0x5B86D6, 0xF0C9B8, 0x4CD964, 0x3A3768, 0x827E8E, 0x6DB04A, 0x8A5E3C};
        java.util.LinkedHashSet<Integer> s = new java.util.LinkedHashSet<>(List.of(0x04051A, 0));
        for (double t : new double[]{0, 0.45, 0.2, 0.7, 0.32, 0.58, 0.1, 0.85, 0.5}) for (int c : base) if (s.size() < 256) s.add(ClockworkArt.mix(c, 0x04051A, t));
        byte[] r = new byte[256], g = new byte[256], b = new byte[256];
        int i = 0;
        for (int c : s) {
            r[i] = (byte) (c >> 16);
            g[i] = (byte) (c >> 8);
            b[i++] = (byte) c;
        }
        return new java.awt.image.IndexColorModel(8, 256, r, g, b);
    }

    /** The old menu beside the new one. The old files: git archive c242a40 src/main/resources/Common, unpacked somewhere. */
    static void beforeAfter(Path oldCommon, Path file) throws IOException {
        UiPreview old = new UiPreview(List.of(oldCommon), 1500, 1080);
        old.append(P + "IslandMenuPage.ui");
        BufferedImage a = old.render(1, sky(1500, 1080)), b = menu(0).render(1, sky(1500, 1080));
        BufferedImage both = new BufferedImage(2 * 1500 + 20, 1130, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = both.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.drawImage(a, 0, 50, null);
        g.drawImage(b, 1520, 50, null);
        g.setFont(new Font("SansSerif", Font.BOLD, 30));
        g.setColor(new Color(0xFFE39A));
        g.drawString("BEFORE", 690, 36);
        g.drawString("AFTER", 2220, 36);
        g.dispose();
        ImageIO.write(both, "png", file.toFile());
    }

    public static void main(String[] args) throws Exception {
        Path out = Path.of(args.length > 0 ? args[0] : "build/clockwork-previews");
        Files.createDirectories(out);
        if (args.length > 1) beforeAfter(Path.of(args[1]), out.resolve("0 - Before and after.png"));
        save(menu(0), out, "1 - Main menu.png", 1.5);
        save(menu(1), out, "2 - Main menu, Explore.png", 1.5);
        save(menu(2), out, "2b - Main menu, Votes and rewards.png", 1.5);
        save(menu(3), out, "2c - Main menu, Help.png", 1.5);
        save(list(), out, "3 - Island list.png", 1.5);
        UiPreview ask = list();
        ask.set("#Rows.Visible", false).set("#Footer.Visible", false).set("#ConfirmBox.Visible", true).set("#ConfirmText.Text", "Really delete My first island? This cannot be undone.");
        save(ask, out, "3b - Island list, delete question.png", 1.5);
        save(cards(), out, "4 - Cards.png", 2);
        save(nobody(), out, "4b - Character Card, no picture yet.png", 3);
        save(keys(), out, "5 - Buttons and gears.png", 1.5);
        if (args.length < 3) film(out.resolve("6 - Moving gears and button.gif"));
        System.out.println("previews in " + out);
    }
}
