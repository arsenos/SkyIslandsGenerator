import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;

/** Draws the six Character Card frames with the card layout of CharacterHud.ui (card 250 x 260, drawn at 2x). */
public class CardPreview {
    static final String FRAMES = "C:/Users/arsen/IdeaProjects/SkyIslandsGenerator/src/main/resources/Common/UI/Custom/Pages/SkyIslands/";
    static final String AV = "C:/Users/arsen/AppData/Local/Temp/claude/s627518650087-av/";
    static final int S = 2;
    static final Color GOLD = new Color(0xE2B65B), HOME = new Color(0xffd27f), TEXT = new Color(0xf0f0f0), PANEL = new Color(0x0d1322);

    record Card(String frame, String avatar, String name, String role, String home, String story) {}

    public static void main(String[] args) throws Exception {
        Card[] cards = {
            new Card("CLOUDY", AV + "ae70b7da-8acb-4861-9a37-394e9126f44a.png", "Miri Thistledown", "Cloud Baker", "Puffrise Isle",
                "Bakes sky bread on the cloud banks each morning and trades it for stories from passing whales."),
            new Card("CRYSTAL", null, "Orin Vale", "Crystal Miner", "Glassreach",
                "Digs shining shards from the cliffs of his island and gives the smallest ones to children who ask nicely."),
            new Card("GOLDEN", AV + "c76827fe-ed43-4817-b924-fdd4cc3c53c7.png", "Sable Quinn", "Island Guard", "Sunspire",
                "Keeps the lamps lit at the sky gate and waves to every new arrival, even the ones who fall asleep on the glider."),
            new Card("LEAFY", null, "Juniper Moss", "Grove Gardener", "Verdant Drift",
                "Grows fruit trees on the floating groves and swaps seeds with the neighbours at the market every Saturday."),
            new Card("STONE", null, "Brann Ironhollow", "Stonemason", "Caldera Rock",
                "Carves the steps and arches of new islands by hand, and never leaves a crack unfilled."),
            new Card("WOODEN", null, "Pell Rowan", "Sky Carpenter", "Driftwood Reach",
                "Builds the bridges and docks between islands and sings old rowing songs while the planks dry."),
        };
        int w = 930, h = 730;
        BufferedImage img = new BufferedImage(w * S, h * S, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.scale(S, S);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setPaint(new GradientPaint(0, 0, new Color(0x1b2a4a), 0, h, new Color(0x0a0f1e)));
        g.fillRect(0, 0, w, h);
        g.setColor(GOLD);
        g.setFont(new Font("Segoe UI", Font.BOLD, 26));
        centered(g, "Character Cards: the 6 frames", w / 2, 50);
        g.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        g.setColor(new Color(0xc9d3e6));
        centered(g, "Same layout as the card on screen. Frame art from the mod.", w / 2, 72);
        for (int i = 0; i < cards.length; i++) {
            int x = 50 + (i % 3) * (250 + 40);
            int y = 96 + (i / 3) * (260 + 40);
            drawCard(g, cards[i], x, y);
        }
        g.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        g.setColor(new Color(0xc9d3e6));
        centered(g, "Avatars: real Hytale skins from Crafthead, for 2 test accounts. The 4 empty slots need a Hytale id first.", w / 2, h - 28);
        g.dispose();
        ImageIO.write(img, "png", new File("C:/Users/arsen/OneDrive/Desktop/Character-Cards-Preview.png"));
        System.out.println("written " + (w * S) + "x" + (h * S));
    }

    static void drawCard(Graphics2D g, Card c, int x, int y) throws Exception {
        Graphics2D h = (Graphics2D) g.create();
        h.translate(x, y);
        h.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.95f));
        h.setColor(PANEL);
        h.fillRect(8, 8, 234, 244);
        h.setComposite(AlphaComposite.SrcOver);
        // the frame sits above the panel and below the text, as in CharacterHud.ui
        BufferedImage fr = ImageIO.read(new File(FRAMES + "CharFrame_" + c.frame() + ".png"));
        h.drawImage(fr, 0, 0, 250, 260, null);
        // name: one line, 194 wide, shrinks to 8
        Font nf = null;
        for (int sz = 17; sz >= 8 && nf == null; sz--) {
            Font f = new Font("Segoe UI", Font.BOLD, sz);
            if (h.getFontMetrics(f).stringWidth(c.name()) <= 194) nf = f;
        }
        if (nf == null) nf = new Font("Segoe UI", Font.BOLD, 8);
        h.setFont(nf);
        h.setColor(GOLD);
        h.drawString(c.name(), 28, 28 + (25 + h.getFontMetrics().getAscent()) / 2 - 2);
        // picture slot 60 x 60
        if (c.avatar() != null) {
            BufferedImage av = ImageIO.read(new File(c.avatar()));
            h.drawImage(av, 28, 54, 60, 60, null);
        } else {
            h.setColor(new Color(0x2a3550));
            h.fillRect(28, 54, 60, 60);
            h.setColor(new Color(0x6b7896));
            h.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[]{4f, 3f}, 0f));
            h.drawRect(28, 54, 59, 59);
            wrapped(h, "no avatar yet", 30, 80, 56, 24, Font.PLAIN, 8, 8, new Color(0xc9d3e6), true);
        }
        // role beside the picture, italic
        wrapped(h, c.role(), 96, 58, 126, 56, Font.ITALIC, 10, 8, GOLD, false);
        // homeland under the picture
        wrapped(h, "From " + c.home(), 28, 116, 194, 28, Font.PLAIN, 10, 8, HOME, false);
        // story
        wrapped(h, c.story(), 28, 145, 194, 87, Font.PLAIN, 11, 8, TEXT, false);
        h.dispose();
    }

    static void wrapped(Graphics2D g, String text, int bx, int by, int bw, int bh, int style, int start, int min,
                        Color col, boolean center) {
        Graphics2D h = (Graphics2D) g.create();
        h.setClip(bx, by, bw, bh);
        h.setColor(col);
        for (int sz = start; sz >= min; sz--) {
            Font f = new Font("Segoe UI", style, sz);
            FontMetrics fm = h.getFontMetrics(f);
            List<String> lines = wrap(text, fm, bw);
            if (lines.size() * fm.getHeight() <= bh || sz == min) {
                h.setFont(f);
                int yy = by + fm.getAscent();
                for (String line : lines) {
                    int lx = center ? bx + (bw - fm.stringWidth(line)) / 2 : bx;
                    h.drawString(line, lx, yy);
                    yy += fm.getHeight();
                }
                break;
            }
        }
        h.dispose();
    }

    static List<String> wrap(String text, FontMetrics fm, int w) {
        List<String> out = new ArrayList<>();
        String line = "";
        for (String word : text.split(" ")) {
            String t = line.isEmpty() ? word : line + " " + word;
            if (fm.stringWidth(t) <= w) {
                line = t;
            } else {
                out.add(line);
                line = word;
            }
        }
        if (!line.isEmpty()) out.add(line);
        return out;
    }

    static void centered(Graphics2D g, String s, int cx, int y) {
        g.drawString(s, cx - g.getFontMetrics().stringWidth(s) / 2, y);
    }
}
