package com.skyislands.lobby;

import com.skyislands.command.FrenchCommands;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Pull #36: every lobby board with its own drawing code and the texts that come with the mod: {@code BoardPreview <folder>}. Example names. */
public class BoardPreview {
    public static void main(String[] a) throws Exception {
        if (a.length == 1 && a[0].endsWith("more")) {   // Pull #61: the boards an admin puts up by hand
            new File(a[0]).mkdirs();
            List<BufferedImage> all = new ArrayList<>();
            for (String b : LobbyBoards.names()) {
                if (LobbyBoards.NAMES.contains(b)) continue;
                LobbyBoards.BoardText t = LobbyBoards.handText(b);
                List<String> lines = new ArrayList<>();
                for (String l : t.lines) lines.add(b.endsWith("-fr") ? FrenchCommands.in(l) : l);
                BoardArt.Panel p = BoardArt.panel(t.title, lines, 0, false, "", false, BoardFace::sub);
                all.add(BoardArt.picture(p, List.of(), true, BoardFace::sub));
                System.out.println(b + ": " + p.blocks() + " blocks high");
            }
            for (int i = 0; i < all.size(); i++) ImageIO.write(all.get(i), "png", new File(a[0], String.format("%02d.png", i)));
            return;
        }
        LobbyBoards.Config d = LobbyBoards.defaults();
        for (boolean fr : new boolean[]{false, true}) {
            List<BufferedImage> all = new ArrayList<>();
            List<BoardArt.Row> way = fr ? List.of(new BoardArt.Row("M", "Marché du ciel", FrenchCommands.in("Tape /i market"), "412 blocs NE"), new BoardArt.Row("P", "Portail de survie", "trouvé par Arseno", "655 blocs SO"),
                    new BoardArt.Row("1", "L'île d'Arseno", "12 votes", "230 blocs E"), new BoardArt.Row("2", "Cloudhaven", "7 votes", "318 blocs N"), new BoardArt.Row("3", "L'île de TheVeryLongPlayerName", "4 votes", "1540 blocs O"))
                    : List.of(new BoardArt.Row("M", "Sky Market", "Type /i market", "412 blocks NE"), new BoardArt.Row("P", "Survival Gate", "found by Arseno", "655 blocks SW"),
                    new BoardArt.Row("1", "Arseno's island", "12 votes", "230 blocks E"), new BoardArt.Row("2", "Cloudhaven", "7 votes", "318 blocks N"), new BoardArt.Row("3", "TheVeryLongPlayerName's island", "4 votes", "1540 blocks W"));
            BoardFace.Content w = com.skyislands.hub.HubService.boardContent(fr);
            all.add(BoardArt.picture(BoardArt.panel(w.title(), w.lines(), w.rows(), true, w.foot(), false, BoardFace::sub), way, true, BoardFace::sub));
            for (String b : List.of("welcome", "rules", "tutorial", "commands", "top")) {
                LobbyBoards.BoardText t = d.boards.get(fr ? b + "-fr" : b);
                List<String> lines = new ArrayList<>();
                for (String l : t.lines) lines.add(fr ? FrenchCommands.in(l) : l);
                boolean top = b.equals("top");
                BoardArt.Panel p = BoardArt.panel(t.title, lines, top ? 5 : 0, false, fr ? "" : "French boards: west side", false, BoardFace::sub);
                all.add(BoardArt.picture(p, top ? List.of(new BoardArt.Row("1", fr ? "L'île d'Arseno" : "Arseno's island", "", "12 votes"), new BoardArt.Row("2", "Cloudhaven", "", "1 vote")) : List.of(), false, BoardFace::sub));
                if (top && a.length > 1) {   // Pull #39: three island pictures under the rows, as BoardFace hangs them
                    BufferedImage board = all.getLast();
                    Graphics2D gb = board.createGraphics();
                    int y = p.rowsTop() + 3 * (BoardArt.ROW_ONE + BoardArt.ROW_GAP) + 2;
                    for (int i = 0; i < 3; i++) {
                        int[] px = BoardFace.photo(ImageIO.read(new File(a[1 + i % (a.length - 1)])));
                        BufferedImage ph = new BufferedImage(BoardFace.PHOTO_W * BoardFace.PHOTO_SHARP, 192, BufferedImage.TYPE_INT_ARGB);
                        ph.setRGB(0, 0, ph.getWidth(), 192, px, 0, ph.getWidth());
                        ph = ph.getSubimage(0, 0, ph.getWidth(), BoardFace.PHOTO_H * BoardFace.PHOTO_SHARP);
                        gb.drawImage(ph, BoardArt.WIDE / 2 + (i - 1) * (BoardFace.PHOTO_W + 4) - BoardFace.PHOTO_W / 2, y, BoardFace.PHOTO_W, BoardFace.PHOTO_H, null);
                    }
                    System.out.println("pictures end at " + (y + BoardFace.PHOTO_H) + " of " + p.high());
                }
                System.out.println((fr ? "FR " : "EN ") + b + ": " + p.blocks() + " blocks high");
            }
            int high = all.stream().mapToInt(BufferedImage::getHeight).max().orElse(0) * 2 + 20;
            BufferedImage out = new BufferedImage(all.size() * 416 + 16, high, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = out.createGraphics();
            g.setColor(new Color(0x8FB5DC));
            g.fillRect(0, 0, out.getWidth(), high);
            for (int i = 0; i < all.size(); i++) g.drawImage(all.get(i), 16 + i * 416, high - 10 - all.get(i).getHeight() * 2, 400, all.get(i).getHeight() * 2, null);
            ImageIO.write(out, "png", new File(a[0], fr ? "boards-fr.png" : "boards-en.png"));
        }
    }
}
