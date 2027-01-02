import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;

/** Pull #60: the place signs' pictures (Sam's approved drawings, 960 x 480) as block pictures of 320 x 160 and icons. java SignArt.java [folder with the drawings] */
public class SignArt {
    public static void main(String[] a) throws Exception {
        for (String s : new String[]{"Market", "Lighthouse", "Shrine", "Landing", "Clock_Tower"}) {
            BufferedImage in = ImageIO.read(new File(a[0], "EN_FR_Drawing_Sign_" + s + "_1.png"));
            save(in, 320, 160, 320, 160, "src/main/resources/Common/Blocks/SkyIslands/Sign_" + s + ".png");
            save(in, 64, 64, 64, 32, "src/main/resources/Common/Icons/ItemsGenerated/SkyIslands_Sign_" + s + ".png");
        }
    }

    static void save(BufferedImage in, int w, int h, int pw, int ph, String to) throws Exception {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        int f = in.getWidth() / pw;   // the mean of a whole square of points: sharp letters
        for (int y = 0; y < ph; y++) for (int x = 0; x < pw; x++) {
            int r = 0, g = 0, b = 0;
            for (int j = 0; j < f; j++) for (int i = 0; i < f; i++) {
                int c = in.getRGB(x * f + i, y * f + j);
                r += c >> 16 & 255;
                g += c >> 8 & 255;
                b += c & 255;
            }
            out.setRGB((w - pw) / 2 + x, (h - ph) / 2 + y, 0xFF000000 | r / (f * f) << 16 | g / (f * f) << 8 | b / (f * f));
        }
        ImageIO.write(out, "png", new File(to));
    }
}
