import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;

public class LogoTool {

    // لوگو فائل کا نام
    static final String LOGO_NAME = "Rijal al-Fajr.png";
    // 1.0 = پوری تصویر، چھوٹا عدد = زیادہ زوم
    static final float LOGO_ZOOM = 0.75f;
    // آئیکن کے اندر لوگو کا سائز (0.70 تک محفوظ)
    static final float FG_SIZE = 0.70f;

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

    static BufferedImage circle(BufferedImage rgb) {
        int size = rgb.getWidth();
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
        return out;
    }

    static BufferedImage dial(BufferedImage crop) {
        int s = 432;
        double u = s / 100.0;
        BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(0xEFEBDD));
        g.fill(new Ellipse2D.Double(2 * u, 2 * u, 96 * u, 96 * u));
        g.setColor(new Color(0x0F3D2E));
        g.fill(new Ellipse2D.Double(6 * u, 6 * u, 88 * u, 88 * u));
        g.setColor(new Color(0xF5C542));
        g.setStroke(new BasicStroke((float) (2 * u), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
        for (int i = 0; i < 12; i++) {
            double a = Math.toRadians(i * 30);
            double r1 = (i % 3 == 0) ? 34 : 37;
            double r2 = 41;
            g.draw(new Line2D.Double(
                50 * u + r1 * u * Math.sin(a), 50 * u - r1 * u * Math.cos(a),
                50 * u + r2 * u * Math.sin(a), 50 * u - r2 * u * Math.cos(a)));
        }
        int d = (int) (20 * u);
        BufferedImage logo = circle(scale(crop, d));
        g.drawImage(logo, (int) (50 * u - d / 2.0), (int) (30 * u - d / 2.0), null);
        g.dispose();
        return img;
    }

    static BufferedImage hand(int color, double width, double y1, double y2) {
        int s = 432;
        double u = s / 100.0;
        BufferedImage img = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(color));
        g.setStroke(new BasicStroke((float) (width * u), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Line2D.Double(50 * u, y1 * u, 50 * u, y2 * u));
        g.dispose();
        return img;
    }

    static void save(BufferedImage img, String path) throws Exception {
        File f = new File(path);
        f.getParentFile().mkdirs();
        ImageIO.write(img, "png", f);
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("java.awt.headless", "true");

        // لوگو نام سے ڈھونڈنا؛ نہ ملے تو کوئی اور تصویر (widget_preview اور splash کے علاوہ)
        File image = new File(LOGO_NAME);
        if (!image.isFile()) {
            File[] files = new File(".").listFiles();
            Arrays.sort(files);
            image = null;
            for (File f : files) {
                String n = f.getName().toLowerCase();
                if (f.isFile() && !n.contains("widget_preview") && !n.contains("splash")
                    && (n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png"))) {
                    image = f;
                    break;
                }
            }
        }
        if (image == null) {
            throw new RuntimeException("Logo image (jpg or png) not found in repo root");
        }

        BufferedImage raw = ImageIO.read(image);
        int w = raw.getWidth();
        int h = raw.getHeight();

        // پوری تصویر سفید چوکور کے بیچ میں (کچھ کٹتا نہیں)
        int big = Math.max(w, h);
        BufferedImage sq = new BufferedImage(big, big, BufferedImage.TYPE_INT_RGB);
        Graphics2D sg = sq.createGraphics();
        sg.setColor(Color.WHITE);
        sg.fillRect(0, 0, big, big);
        sg.drawImage(raw, (big - w) / 2, (big - h) / 2, null);
        sg.dispose();

        // زوم: بیچ کا حصہ لینا
        int side = Math.max(16, (int) (big * LOGO_ZOOM));
        int off = (big - side) / 2;
        BufferedImage crop = new BufferedImage(side, side, BufferedImage.TYPE_INT_RGB);
        Graphics2D cg = crop.createGraphics();
        cg.drawImage(sq.getSubimage(off, off, side, side), 0, 0, null);
        cg.dispose();

        // پس منظر کا رنگ کونوں سے
        long sr = 0, sgc = 0, sb = 0;
        int cnt = 0;
        int cs = Math.max(1, Math.min(30, big / 4));
        int[][] corners = {{0, 0}, {big - cs, 0}, {0, big - cs}, {big - cs, big - cs}};
        for (int[] c : corners) {
            for (int y = c[1]; y < c[1] + cs; y++) {
                for (int x = c[0]; x < c[0] + cs; x++) {
                    int p = sq.getRGB(x, y);
                    sr += (p >> 16) & 255;
                    sgc += (p >> 8) & 255;
                    sb += p & 255;
                    cnt++;
                }
            }
        }
        Color bgColor = new Color((int) (sr / cnt), (int) (sgc / cnt), (int) (sb / cnt));

        save(scale(crop, 192), "res/mipmap-xxxhdpi/ic_launcher.png");

        // نیا آئیکن: چوکور لوگو، گول نہیں کٹتا (صرف آئیکن کا اپنا ماسک)
        int fgSize = 432;
        int d = (int) (fgSize * FG_SIZE);
        BufferedImage fg = new BufferedImage(fgSize, fgSize, BufferedImage.TYPE_INT_ARGB);
        Graphics2D fgg = fg.createGraphics();
        fgg.drawImage(scale(crop, d), (fgSize - d) / 2, (fgSize - d) / 2, null);
        fgg.dispose();
        save(fg, "res/drawable-nodpi/ic_launcher_foreground.png");

        BufferedImage bg = new BufferedImage(108, 108, BufferedImage.TYPE_INT_ARGB);
        Graphics2D bgg = bg.createGraphics();
        bgg.setColor(bgColor);
        bgg.fillRect(0, 0, 108, 108);
        bgg.dispose();
        save(bg, "res/drawable-nodpi/ic_launcher_background.png");

        File adaptive = new File("res/mipmap-anydpi-v26/ic_launcher.xml");
        adaptive.getParentFile().mkdirs();
        String xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
            + "<adaptive-icon xmlns:android=\"http://schemas.android.com/apk/res/android\">\n"
            + "    <background android:drawable=\"@drawable/ic_launcher_background\"/>\n"
            + "    <foreground android:drawable=\"@drawable/ic_launcher_foreground\"/>\n"
            + "</adaptive-icon>\n";
        Files.write(adaptive.toPath(), xml.getBytes("UTF-8"));

        save(dial(crop), "res/drawable-nodpi/dial_face.png");
        save(hand(0xF5C542, 3.5, 54, 28), "res/drawable-nodpi/hand_hour.png");
        save(hand(0xFFFFFF, 2.5, 56, 16), "res/drawable-nodpi/hand_minute.png");

        // ویجیٹ لسٹ کی تصویر: ریپو کے مین صفحے یا res سے اٹھا کر صحیح فولڈر میں رکھنا
        File dst = new File("res/drawable-nodpi/widget_preview.png");
        File prev = new File("widget_preview.png");
        if (!prev.isFile()) prev = new File("res/widget_preview.png");
        if (prev.isFile()) {
            dst.getParentFile().mkdirs();
            Files.copy(prev.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        File stray = new File("res/widget_preview.png");
        if (stray.isFile()) stray.delete();
        if (!dst.isFile()) {
            Files.copy(new File("res/drawable-nodpi/dial_face.png").toPath(), dst.toPath(),
                StandardCopyOption.REPLACE_EXISTING);
        }

        // تعارفی صفحے کی تصویر: ریپو کے مین صفحے سے اٹھا کر صحیح فولڈر میں رکھنا
        File spSrc = new File("splash.jpg");
        File spDst = new File("res/drawable-nodpi/splash.jpg");
        spDst.getParentFile().mkdirs();
        if (spSrc.isFile()) {
            Files.copy(spSrc.toPath(), spDst.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } else if (!spDst.isFile()) {
            // تصویر نہ ملے تو سادہ گہرا سبز پردہ بنے (بلڈ نہ ٹوٹے)
            BufferedImage plain = new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB);
            Graphics2D pg = plain.createGraphics();
            pg.setColor(new Color(0x06150F));
            pg.fillRect(0, 0, 16, 16);
            pg.dispose();
            ImageIO.write(plain, "jpg", spDst);
        }

        System.out.println("Logo ready from " + image.getName());
    }
}
