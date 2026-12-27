import fr.voronoiworld.core.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Tests et aperçus du moteur, sans Minecraft. */
public class Preview {
    static int color(Material m, int h) {
        int[] strata = {0x9a4f35, 0xb06a45, 0xc9a58a, 0x7e3f2e, 0xbf8a40};
        return switch (m) {
            case GRASS -> 0x6f9e45; case DIRT, COARSE_DIRT -> 0x80603f; case PODZOL -> 0x5c4426;
            case MUD -> 0x45413a; case SAND -> 0xdfd09a; case SANDSTONE -> 0xc9b679; case RED_SAND -> 0xc0662a;
            case GRAVEL -> 0x8d8782; case STONE -> 0x7a7a7a; case SNOW -> 0xf4f8fb;
            case STRATA_RED -> strata[Math.floorMod(h / 4, 5)];
            case STRATA_SAND -> Math.floorMod(h / 4, 2) == 0 ? 0xcdb47c : 0xb8925a;
            case STRATA_ROCK -> Math.floorMod(h / 4, 2) == 0 ? 0x8a8279 : 0x9b8a72;
        };
    }

    static void render(WorldModel w, int cx, int cz, int span, int px, String file, boolean labels) throws Exception {
        double step = (double) span / px;
        BufferedImage img = new BufferedImage(px, px, BufferedImage.TYPE_INT_RGB);
        int st = Math.max(1, (int) step);
        for (int i = 0; i < px; i++) for (int j = 0; j < px; j++) {
            int x = (int) (cx - span / 2 + i * step), z = (int) (cz - span / 2 + j * step);
            WorldModel.Column c = w.column(x, z);
            int h = c.height();
            int hx = w.column(x + st, z).height(), hz = w.column(x, z + st).height();
            int slope = Math.max(Math.abs(w.column(x + 1, z).height() - h), Math.abs(w.column(x, z + 1).height() - h));
            int rgb = h < WorldModel.SEA - 1 ? (h < 50 ? 0x1f3f80 : 0x3a78c2) : color(w.surface(x, z, c, slope), h);
            if (h >= WorldModel.SEA - 1 && w.biomeSlot(x, z, c).startsWith("edge")) rgb = 0x2c5a27;
            double shade = h < WorldModel.SEA - 1 ? 1 : Math.max(0.5, Math.min(1.4, 1 + ((h - hx) + (h - hz)) / (st * 3.0)));
            int r = (int) Math.min(255, ((rgb >> 16) & 255) * shade), g = (int) Math.min(255, ((rgb >> 8) & 255) * shade),
                b = (int) Math.min(255, (rgb & 255) * shade);
            img.setRGB(i, j, r << 16 | g << 8 | b);
        }
        if (labels) {
            Graphics2D g = img.createGraphics();
            g.setFont(new Font("SansSerif", Font.BOLD, 13));
            for (int gx = -12; gx < 12; gx++) for (int gz = -12; gz < 12; gz++) {
                WorldModel.Cell c = w.cell(gx, gz);
                int i = (int) ((c.x() - cx + span / 2) / step), j = (int) ((c.z() - cz + span / 2) / step);
                String t = c.type().name();
                if (c.type() == CellType.MESA || c.type() == CellType.CANYON) t += " " + c.ground();
                g.setColor(Color.BLACK); g.drawString(t, i - 34, j + 1);
                g.setColor(Color.WHITE); g.drawString(t, i - 35, j);
            }
        }
        ImageIO.write(img, "png", new File(file));
    }

    static WorldModel.Cell find(WorldModel w, CellType t) {
        for (int r = 0; r < 30; r++) for (int gx = -r; gx <= r; gx++) for (int gz = -r; gz <= r; gz++)
            if (w.cell(gx, gz).type() == t) return w.cell(gx, gz);
        throw new IllegalStateException(t.name());
    }

    public static void main(String[] a) throws Exception {
        String out = a[0];
        WorldModel w = new WorldModel(12345, 1600);
        render(w, 0, 0, 12000, 1400, out + "/carte.png", true);
        for (CellType t : new CellType[]{CellType.CANYON, CellType.MESA, CellType.MOUNTAINS, CellType.VALLEY, CellType.MARSH}) {
            WorldModel.Cell c = find(w, t);
            render(w, (int) c.x(), (int) c.z(), t == CellType.MARSH ? 700 : 1800, 700, out + "/" + t.name().toLowerCase() + ".png", false);
        }
        // Coupes
        BufferedImage img = new BufferedImage(1600, 5 * 260, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.WHITE); g.fillRect(0, 0, img.getWidth(), img.getHeight());
        int row = 0;
        for (CellType t : new CellType[]{CellType.MOUNTAINS, CellType.CANYON, CellType.MESA, CellType.VALLEY, CellType.MARSH}) {
            WorldModel.Cell c = find(w, t);
            int base = row * 260 + 250;
            for (int i = 0; i < 1600; i++) {
                int h = w.column((int) c.x() - 800 + i, (int) c.z()).height();
                if (h < 62) { g.setColor(new Color(0x3a78c2)); g.drawLine(i, base - (62 - 30) * 1, i, base - (h - 30)); }
                g.setColor(new Color(0x8b7a66)); g.drawLine(i, base, i, base - Math.max(0, h - 30));
            }
            g.setColor(Color.BLACK); g.drawString(t.name(), 10, base - 230);
            row++;
        }
        ImageIO.write(img, "png", new File(out + "/coupes.png"));

        // Vérifications
        long seeds = 0; double minInner = 1e9;
        for (long seed : new long[]{1, 12345, -98765, 2024, 777}) {
            WorldModel m = new WorldModel(seed, 1600);
            for (int gx = -3; gx < 3; gx++) for (int gz = -3; gz < 3; gz++) {
                WorldModel.Cell c = m.cell(gx, gz);
                int r = 0;
                loop: while (r < 900) {
                    r += 5;
                    for (int k = 0; k < 180; k++) {
                        WorldModel.Cell o = m.site((int) (c.x() + r * Math.cos(k * Math.PI / 90)), (int) (c.z() + r * Math.sin(k * Math.PI / 90))).cell();
                        if (o.gx() != gx || o.gz() != gz) break loop;
                    }
                }
                minInner = Math.min(minInner, 2.0 * (r - 5)); seeds++;
            }
        }
        System.out.println("cellules testees=" + seeds + " plus petit disque inscrit (diametre)=" + minInner);
        int maxH = 0, dry = 0, total = 0, floating = 0;
        int[] jump = new int[CellType.values().length];
        java.util.Random rnd = new java.util.Random(4);
        for (int i = 0; i < 400000; i++) {
            int x = rnd.nextInt(40000) - 20000, z = rnd.nextInt(40000) - 20000;
            WorldModel.Column c = w.column(x, z), n = w.column(x + 1, z);
            maxH = Math.max(maxH, c.height());
            if (c.site().cell().type() != CellType.OCEAN && c.site().landEdge() < 3 && c.site().oceanEdge() > 60) {
                total++; if (c.height() >= 62) dry++;
            }
            int k = c.site().cell().type().ordinal();
            jump[k] = Math.max(jump[k], Math.abs(c.height() - n.height()));
        }
        System.out.println("hauteur max=" + maxH + " points de riviere a sec=" + dry + "/" + total);
        for (CellType t : CellType.values()) System.out.println("  marche max " + t + " = " + jump[t.ordinal()]);
        long t0 = System.nanoTime();
        for (int x = 0; x < 512; x++) for (int z = 0; z < 512; z++) w.column(x + 3000, z + 3000);
        System.out.printf("colonne: %.2f us%n", (System.nanoTime() - t0) / 1000.0 / (512 * 512));
    }
}
