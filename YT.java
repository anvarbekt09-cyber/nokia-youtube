import java.util.Enumeration;
import java.util.Vector;
import javax.microedition.io.Connector;
import javax.microedition.io.file.FileConnection;
import javax.microedition.io.file.FileSystemRegistry;
import javax.microedition.lcdui.*;
import javax.microedition.midlet.MIDlet;

public class YT extends MIDlet {
    private App app;

    protected void startApp() {
        if (app == null) app = new App();
        Display.getDisplay(this).setCurrent(app);
    }
    protected void pauseApp() { }
    protected void destroyApp(boolean u) {
        if (app != null) app.stop();
    }
}

class Vid {
    String path;
    String title;
    String root;
    String ext;
    int color;
}

class Finder implements Runnable {
    private App a;
    Finder(App a) { this.a = a; }
    public void run() { a.scan(); }
}

class App extends Canvas implements Runnable {
    private static final int SPLASH = 0;
    private static final int HOME = 1;
    private static final int[] PAL = { 0xC0392B, 0x8E44AD, 0x2471A3, 0x148F77, 0xCA6F1E, 0x707B7C, 0x34495E, 0x239B56 };

    private int state = SPLASH;
    private int t = 0;
    private int tick = 0;
    private boolean alive = true;
    private volatile boolean scanning = true;
    private String err = null;
    private Vector vids = new Vector();
    private int sel = 0;
    private int scroll = 0;
    private String toast = null;
    private int toastT = 0;
    private int w;
    private int h;
    private Font fLogo = Font.getFont(Font.FACE_SYSTEM, Font.STYLE_BOLD, Font.SIZE_LARGE);
    private Font fHead = Font.getFont(Font.FACE_SYSTEM, Font.STYLE_BOLD, Font.SIZE_MEDIUM);
    private Font fT = Font.getFont(Font.FACE_SYSTEM, Font.STYLE_BOLD, Font.SIZE_SMALL);
    private Font fM = Font.getFont(Font.FACE_SYSTEM, Font.STYLE_PLAIN, Font.SIZE_SMALL);

    App() {
        setFullScreenMode(true);
        w = getWidth();
        h = getHeight();
        new Thread(this).start();
        new Thread(new Finder(this)).start();
    }

    void stop() { alive = false; }

    public void run() {
        while (alive) {
            try { Thread.sleep(50); } catch (InterruptedException e) { }
            tick++;
            boolean rp = false;
            if (state == SPLASH) {
                t++;
                if (t >= 60) state = HOME;
                rp = true;
            } else if (scanning && tick % 8 == 0) {
                rp = true;
            }
            if (toastT > 0) {
                toastT--;
                if (toastT == 0) toast = null;
                rp = true;
            }
            if (rp) repaint();
        }
    }

    // ---------- videolarni topish ----------
    void scan() {
        try {
            Enumeration roots = FileSystemRegistry.listRoots();
            while (roots.hasMoreElements() && alive) {
                String r = (String) roots.nextElement();
                walk("file:///" + r, r, 0);
            }
        } catch (Throwable e) {
            err = "Xato: " + e.toString();
        }
        scanning = false;
        repaint();
    }

    private void walk(String url, String root, int depth) {
        if (depth > 3 || vids.size() >= 150 || !alive) return;
        FileConnection fc = null;
        Vector dirs = new Vector();
        try {
            fc = (FileConnection) Connector.open(url, Connector.READ);
            Enumeration en = fc.list();
            while (en.hasMoreElements()) {
                String n = (String) en.nextElement();
                if (n.endsWith("/")) dirs.addElement(n);
                else addIfVideo(url, n, root);
            }
        } catch (Throwable e) {
            if (err == null && depth == 0) err = "Ruxsat yoki xato: " + e.toString();
        } finally {
            if (fc != null) {
                try { fc.close(); } catch (Exception e2) { }
            }
        }
        for (int i = 0; i < dirs.size(); i++) {
            walk(url + (String) dirs.elementAt(i), root, depth + 1);
        }
    }

    private void addIfVideo(String url, String n, String root) {
        String l = n.toLowerCase();
        String ext = null;
        if (l.endsWith(".3gp")) ext = "3GP";
        else if (l.endsWith(".mp4")) ext = "MP4";
        else if (l.endsWith(".3g2")) ext = "3G2";
        if (ext == null) return;
        Vid v = new Vid();
        v.path = url + n;
        String base = n.substring(0, n.length() - 4);
        v.title = base.replace('_', ' ');
        v.root = rootName(root);
        v.ext = ext;
        int s = 0;
        for (int i = 0; i < base.length(); i++) s += base.charAt(i);
        v.color = PAL[s % PAL.length];
        vids.addElement(v);
    }

    private String rootName(String r) {
        String l = r.toLowerCase();
        if (l.startsWith("c:")) return "Telefon";
        if (l.startsWith("e:")) return "SD karta";
        return r;
    }

    // ---------- chizish ----------
    protected void paint(Graphics g) {
        w = getWidth();
        h = getHeight();
        g.setClip(0, 0, w, h);
        g.setColor(0x0F0F0F);
        g.fillRect(0, 0, w, h);
        if (state == SPLASH) paintSplash(g);
        else paintHome(g);
    }

    private void drawLogo(Graphics g, int x, int y, int lw, int lh) {
        g.setColor(0xFF0033);
        g.fillRoundRect(x, y, lw, lh, lw * 13 / 64, lw * 13 / 64);
        int cx = x + lw / 2;
        int cy = y + lh / 2;
        int a = lh * 10 / 45;
        int b = lw * 17 / 64;
        g.setColor(0xFFFFFF);
        g.fillTriangle(cx - b / 3, cy - a, cx - b / 3, cy + a, cx + b * 2 / 3, cy);
    }

    private void paintSplash(Graphics g) {
        int sc = t < 12 ? t * 100 / 12 : 100;
        int p = t < 20 ? 0 : (t >= 40 ? 100 : (t - 20) * 5);
        int lw = 64 * sc / 100;
        int lh = 45 * sc / 100;
        int tw = fLogo.stringWidth("YouTube");
        int x0 = (w - 64) / 2;
        int x1 = (w - (64 + 6 + tw)) / 2;
        int baseX = x0 - (x0 - x1) * p / 100;
        int lx = baseX + (64 - lw) / 2;
        int ly = (h - 45) / 2 + (45 - lh) / 2;
        if (lw > 2 && lh > 2) drawLogo(g, lx, ly, lw, lh);
        if (p > 0) {
            int tx = baseX + 70;
            g.setClip(tx, 0, (tw + 2) * p / 100, h);
            g.setFont(fLogo);
            g.setColor(0xFFFFFF);
            g.drawString("YouTube", tx, (h - fLogo.getHeight()) / 2, Graphics.TOP | Graphics.LEFT);
            g.setClip(0, 0, w, h);
        }
    }

    private int cardH() { return 108 + 3 * fT.getHeight(); }

    private void paintHome(Graphics g) {
        int top = 30;
        int bot = h - 22;

        drawLogo(g, 8, 6, 26, 18);
        g.setFont(fHead);
        g.setColor(0xFFFFFF);
        g.drawString("YouTube", 40, (top - fHead.getHeight()) / 2, Graphics.TOP | Graphics.LEFT);
        g.drawArc(w - 28, 7, 12, 12, 0, 360);
        g.drawLine(w - 18, 17, w - 13, 22);
        g.setColor(0x2A2A2A);
        g.drawLine(0, top - 1, w, top - 1);

        int n = vids.size();
        g.setClip(0, top, w, bot - top);
        if (n == 0) {
            String msg;
            if (scanning) msg = "Videolar qidirilmoqda...";
            else if (err != null) msg = err;
            else msg = "Video topilmadi. Telefon yoki SD kartaga 3gp yoki mp4 fayl joylang.";
            String[] ls = wrap(msg, fM, w - 20, 5);
            g.setFont(fM);
            g.setColor(0xAAAAAA);
            for (int i = 0; i < ls.length; i++) {
                g.drawString(ls[i], w / 2, top + 30 + i * fM.getHeight(), Graphics.TOP | Graphics.HCENTER);
            }
        } else {
            int ch = cardH();
            for (int i = 0; i < n; i++) {
                int y = top - scroll + i * ch;
                if (y + ch < top || y > bot) continue;
                drawCard(g, (Vid) vids.elementAt(i), i == sel, y);
            }
        }
        g.setClip(0, 0, w, h);

        g.setColor(0x1C1C1C);
        g.fillRect(0, bot, w, 22);
        g.setColor(0x333333);
        g.drawLine(0, bot, w, bot);
        int sy = bot + (22 - fT.getHeight()) / 2;
        g.setFont(fT);
        g.setColor(0xFFFFFF);
        g.drawString("Ochish", 6, sy, Graphics.TOP | Graphics.LEFT);
        g.drawString("Qidiruv", w - 6, sy, Graphics.TOP | Graphics.RIGHT);
        if (n > 0) {
            g.setColor(0xAAAAAA);
            g.drawString((sel + 1) + "/" + n, w / 2, sy, Graphics.TOP | Graphics.HCENTER);
        }

        if (toast != null) {
            g.setFont(fM);
            int bw = fM.stringWidth(toast) + 16;
            if (bw > w - 8) bw = w - 8;
            int bh = fM.getHeight() + 8;
            int bx = (w - bw) / 2;
            int by = bot - bh - 6;
            g.setColor(0x3A3A3A);
            g.fillRoundRect(bx, by, bw, bh, 10, 10);
            g.setColor(0xFFFFFF);
            g.drawString(toast, w / 2, by + 4, Graphics.TOP | Graphics.HCENTER);
        }
    }

    private void drawCard(Graphics g, Vid v, boolean on, int y) {
        int ch = cardH();
        int cx = 3;
        int cw = w - 6;
        if (on) {
            g.setColor(0x272727);
            g.fillRoundRect(cx, y, cw, ch - 2, 10, 10);
            g.setColor(0x3EA6FF);
            g.drawRoundRect(cx, y, cw, ch - 2, 10, 10);
            g.drawRoundRect(cx + 1, y + 1, cw - 2, ch - 4, 9, 9);
        }
        int tx = 8;
        int tw = w - 16;
        int ty = y + 6;
        int th = 92;
        shade(g, v.color, tx, ty, tw, th);
        int px = tx + tw / 2;
        int py = ty + th / 2;
        g.setColor(0x202020);
        g.fillArc(px - 14, py - 14, 28, 28, 0, 360);
        g.setColor(0xFFFFFF);
        g.fillTriangle(px - 4, py - 8, px - 4, py + 8, px + 8, py);

        g.setFont(fM);
        int bw = fM.stringWidth(v.ext) + 8;
        int bh = fM.getHeight();
        g.setColor(0x000000);
        g.fillRoundRect(tx + tw - bw - 4, ty + th - bh - 4, bw, bh, 6, 6);
        g.setColor(0xFFFFFF);
        g.drawString(v.ext, tx + tw - bw, ty + th - bh - 4, Graphics.TOP | Graphics.LEFT);

        String[] ls = wrap(v.title, fT, tw - 4, 2);
        int fh = fT.getHeight();
        int yy = ty + th + 4;
        g.setFont(fT);
        g.setColor(0xFFFFFF);
        g.drawString(ls[0], tx + 2, yy, Graphics.TOP | Graphics.LEFT);
        g.drawString(ls[1], tx + 2, yy + fh, Graphics.TOP | Graphics.LEFT);
        g.setFont(fM);
        g.setColor(0xAAAAAA);
        g.drawString(v.root, tx + 2, yy + 2 * fh, Graphics.TOP | Graphics.LEFT);
    }

    private void shade(Graphics g, int col, int x, int y, int wd, int ht) {
        int r = (col >> 16) & 255;
        int gg = (col >> 8) & 255;
        int b = col & 255;
        int bands = 10;
        for (int i = 0; i < bands; i++) {
            int p = i * 80 / (bands - 1);
            int rr = (r * (100 - p) + 16 * p) / 100;
            int g2 = (gg * (100 - p) + 16 * p) / 100;
            int bb = (b * (100 - p) + 16 * p) / 100;
            g.setColor(rr, g2, bb);
            int y0 = y + ht * i / bands;
            int y1 = y + ht * (i + 1) / bands;
            g.fillRect(x, y0, wd, y1 - y0);
        }
    }

    private String[] wrap(String s, Font f, int maxW, int lines) {
        String[] out = new String[lines];
        int n = s.length();
        int i = 0;
        for (int line = 0; line < lines; line++) {
            if (i >= n) {
                out[line] = "";
                continue;
            }
            int j = i;
            int lastSp = -1;
            while (j < n && f.stringWidth(s.substring(i, j + 1)) <= maxW) {
                if (s.charAt(j) == ' ') lastSp = j;
                j++;
            }
            int end = j;
            if (j < n && lastSp > i) end = lastSp;
            String part = s.substring(i, end);
            if (line == lines - 1 && end < n) {
                while (part.length() > 1 && f.stringWidth(part + "...") > maxW) {
                    part = part.substring(0, part.length() - 1);
                }
                part = part + "...";
            }
            out[line] = part;
            i = end;
            while (i < n && s.charAt(i) == ' ') i++;
        }
        return out;
    }

    // ---------- tugmalar ----------
    protected void keyPressed(int k) { handleKey(k); }
    protected void keyRepeated(int k) { handleKey(k); }

    private void say(String s) {
        toast = s;
        toastT = 40;
        repaint();
    }

    private void ensureVisible() {
        int ch = cardH();
        int viewH = h - 22 - 30;
        int yt = sel * ch;
        if (yt < scroll) scroll = yt;
        if (yt + ch > scroll + viewH) scroll = yt + ch - viewH;
        if (scroll < 0) scroll = 0;
    }

    private void handleKey(int k) {
        if (state == SPLASH) {
            state = HOME;
            repaint();
            return;
        }
        int ga = 0;
        try { ga = getGameAction(k); } catch (Exception e) { }
        boolean up = (k == -1 || ga == UP || k == KEY_NUM2);
        boolean down = (k == -2 || ga == DOWN || k == KEY_NUM8);
        boolean ok = (k == -5 || k == -6 || ga == FIRE || k == KEY_NUM5);
        boolean right = (k == -7);
        int n = vids.size();
        if (up && n > 0) {
            sel = (sel + n - 1) % n;
            ensureVisible();
            repaint();
        } else if (down && n > 0) {
            sel = (sel + 1) % n;
            ensureVisible();
            repaint();
        } else if (ok && n > 0) {
            say("Ijro 3-bosqichda");
        } else if (right) {
            say("Qidiruv 4-bosqichda");
        }
    }
}           