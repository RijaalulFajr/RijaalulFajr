import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Arrays;

public class LogoTool {

    static BufferedImage scale(BufferedImage src, int target) {
        BufferedImage cur = src;
        while (cur.getWidth() / 2 >= target) {
            BufferedImage next = new BufferedImage(cur.getWidth() / 2, cur.getHeight() / 2, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = next.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(cur, 0, 0, next.getWidth(), next.getHeight(), null);
            g.dispose();
            cur = next;
        }
        BufferedImage fin = new BufferedImage(target, target, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = fin.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(cur, 0, 0, target, target, null);
        g.dispose();
        return fin;
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("java.awt.headless", "true");

        File[] files = new File(".").listFiles();
        Arrays.sort(files);
        File image = null;
        for (File f : files) {
            String n = f.getName().toLowerCase();
            if (f.isFile() && (n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png"))) {
                image = f;
                break;
            }
        }
        if (image == null) {
            throw new RuntimeException("Logo image (jpg or png) not found in repo root");
        }

        BufferedImage src = ImageIO.read(image);
        double cx = src.getWidth() * 0.5005;
        double cy = src.getHeight() * 0.4985;
        double r = src.getWidth() * 0.3994;
        int side = (int) (2 * r);
        BufferedImage crop = new BufferedImage(side, side, BufferedImage.TYPE_INT_RGB);
        Graphics2D cg = crop.createGraphics();
        cg.drawImage(src.getSubimage((int) (cx - r), (int) (cy - r), side, side), 0, 0, null);
        cg.dispose();

        int size = 192;
        BufferedImage rgb = scale(crop, size);
        BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                double dx = x + 0.5 - size / 2.0;
                double dy = y + 0.5 - size / 2.0;
                double d = Math.sqrt(dx * dx + dy * dy);
                double al = Math.max(0.0, Math.min(1.0, size / 2.0 - d));
                int alpha = (int) (al * 255);
                out.setRGB(x, y, (alpha << 24) | (rgb.getRGB(x, y) & 0xFFFFFF));
            }
        }

        String[] targets = {
            "res/mipmap-xxxhdpi/ic_launcher.png",
            "res/drawable-nodpi/widget_logo.png"
        };
        for (String t : targets) {
            File f = new File(t);
            f.getParentFile().mkdirs();
            ImageIO.write(out, "png", f);
        }
        System.out.println("Logo ready from " + image.getName());
    }
}
