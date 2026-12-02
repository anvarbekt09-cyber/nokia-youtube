import java.util.Enumeration;
import java.util.Vector;
import javax.microedition.io.Connector;
import javax.microedition.io.file.FileConnection;
import javax.microedition.io.file.FileSystemRegistry;
import javax.microedition.lcdui.*;
import javax.microedition.media.Manager;
import javax.microedition.media.Player;
import javax.microedition.media.PlayerListener;
import javax.microedition.media.control.VideoControl;
import javax.microedition.media.control.VolumeControl;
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
    long dur = -2;
}

class Finder implements Runnable {
    private App a;
    Finder(App a) { this.a = a; }
    public void run() {
        a.scan();
        a.loadMeta();
    }
}

class Starter implements Runnable {
    private App a;
    private Vid v;
    private int token;
    Starter(App a, Vid v, int token) {
        this.a = a;
        this.v = v;
        this.token = token;
    }
    public void run() { a.startPlay(v, token); }
}

class App extends Canvas implements Runnable, PlayerListener {
    private static final int SPLASH = 0;
    private static final int HOME = 1;
    private static final int PLAY = 2;
    private static final int[] PAL = { 0xE74C3C, 0xAF7AC5, 0x3498DB, 0x1ABC9C, 0xF39C12, 0x95A5A6, 0x5D6D7E, 0x2ECC71 };

    private volatile int state = SPLASH;
    private int t = 0;
    private int tick = 0;
    private volatile boolean alive = true;
    private volatile boolean scanning = true;
    private boolean started = false;
    private String err = null;
    private Vector vids = new Vector();
    private int sel = 0;
    private int scroll = 0;
    private String toast = null;
    private int toastT = 0;
    private int w;
    private int h;

    private Player player = null;
    private VideoControl vc = null;
    private VolumeControl vol = null;
    private volatile boolean playing = false;
    private volatile boolean ended = false;
    private boolean full = false;
    private Vid cur = null;
    private String status = null;
    private long curSec = 0;
    private long totSec = -1;
    private int volLevel = 70;
    private volatile int starts = 0;
    private Object lock = new Object();
    private Vector recs = new Vector();
    private int rsel = 0;
    private int rscroll = 0;

    private Font fLogo = Font.getFont(Font.FACE_SYSTEM, Font.STYLE_BOLD, Font.SIZE_LARGE);
    private Font fHead = Font.getFont(Font.FACE_SYSTEM, Font.STYLE_BOLD, Font.SIZE_MEDIUM);
    private Font fT = Font.getFont(Font.FACE_SYSTEM, Font.STYLE_BOLD, Font.SIZE_SMALL);
    private Font fM = Font.getFont(Font.FACE_SYSTEM, Font.STYLE_PLAIN, Font.SIZE_SMALL);

    App() {
        setFullScreenMode(true);
        w = getWidth();
        h = getHeight();
        new Thread(this).start();
    }

    void stop() {
        alive = false;
        stopPlayer();
    }

    private void goHome() {
        state = HOME;
        if (!started) {
            started = true;
            new Thread(new Finder(this)).start();
        }
        repaint();
    }

    public void run() {
        while (alive) {
            try { Thread.sleep(50); } catch (InterruptedException e) { }
            tick++;
            boolean rp = false;
            if (state == SPLASH) {
                t++;
                if (t >= 60) goHome();
                rp = true;
            } else if (state == HOME) {
                if (scanning && tick % 8 == 0) rp = true;
            } else if (state == PLAY) {
                if (ended) {
                    ended = false;
                    if (recs.size() > 0) play((Vid) recs.elementAt(0));
                } else if (tick % 20 == 0) {
                    updateTime();
                    rp = true;
                }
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

    // video uzunligini fonda aniqlash
    void loadMeta() {
        for (int i = 0; i < vids.size() && alive; i++) {
            Vid v = (Vid) vids.elementAt(i);
            while (alive && state == PLAY) {
                try { Thread.sleep(400); } catch (InterruptedException e) { }
            }
            synchronized (lock) {
                Player p = null;
                try {
                    p = Manager.createPlayer(v.path);
                    p.realize();
                    long d = p.getDuration();
                    if (d > 0) v.dur = d / 1000000L;
                    else v.dur = -1;
                } catch (Throwable e) {
                    v.dur = -1;
                } finally {
                    if (p != null) {
                        try { p.close(); } catch (Throwable e2) { }
                    }
                }
            }
            if (state == HOME) repaint();
        }
    }

    // ---------- ijro ----------
    private int vh() { return w * 9 / 16; }

    private void play(Vid v) {
        stopPlayer();
        cur = v;
        state = PLAY;
        full = false;
        status = "Yuklanmoqda...";
        curSec = 0;
        totSec = v.dur >= 0 ? v.dur : -1;
        rsel = 0;
        rscroll = 0;
        buildRecs();
        starts++;
        new Thread(new Starter(this, v, starts)).start();
        repaint();
    }

    void startPlay(Vid v, int token) {
        synchronized (lock) {
            if (token != starts || !alive) return;
            Player p = null;
            try {
                p = Manager.createPlayer(v.path);
                p.addPlayerListener(this);
                p.realize();
                VideoControl c = (VideoControl) p.getControl("VideoControl");
                if (c != null) c.initDisplayMode(VideoControl.USE_DIRECT_VIDEO, this);
                VolumeControl vl = (VolumeControl) p.getControl("VolumeControl");
                if (token != starts) {
                    p.close();
                    return;
                }
                player = p;
                vc = c;
                vol = vl;
                applyLayout();
                if (c != null) c.setVisible(true);
                if (vol != null) vol.setLevel(volLevel);
                p.prefetch();
                p.start();
                playing = true;
                status = null;
                long d = p.getDuration();
                if (d > 0) {
                    totSec = d / 1000000L;
                    v.dur = totSec;
                }
            } catch (Throwable e) {
                status = "Ijro xatosi: " + e.toString();
                if (p != null && p != player) {
                    try { p.close(); } catch (Throwable e2) { }
                }
            }
        }
        repaint();
    }

    private void applyLayout() {
        VideoControl c = vc;
        if (c == null) return;
        try {
            c.setDisplayLocation(0, 0);
            if (full) c.setDisplaySize(w, h);
            else c.setDisplaySize(w, vh());
        } catch (Throwable e) { }
    }

    private void stopPlayer() {
        Player p = player;
        player = null;
        vc = null;
        vol = null;
        playing = false;
        ended = false;
        if (p != null) {
            try { p.close(); } catch (Throwable e) { }
        }
    }

    public void playerUpdate(Player p, String event, Object data) {
        if (PlayerListener.END_OF_MEDIA.equals(event) && p == player) ended = true;
    }

    private void updateTime() {
        Player p = player;
        if (p == null || !playing) return;
        try {
            long mt = p.getMediaTime();
            if (mt >= 0) curSec = mt / 1000000L;
        } catch (Throwable e) { }
    }

    private void leavePlay() {
        stopPlayer();
        full = false;
        status = null;
        state = HOME;
        repaint();
    }

    private void togglePause() {
        Player p = player;
        if (p == null) return;
        try {
            if (playing) {
                p.stop();
                playing = false;
            } else {
                p.start();
                playing = true;
            }
        } catch (Throwable e) {
            say("Xato");
        }
        repaint();
    }

    private void seek(int sec) {
        Player p = player;
        if (p == null) return;
        try {
            long mt = p.getMediaTime() + sec * 1000000L;
            if (mt < 0) mt = 0;
            long d = p.getDuration();
            if (d > 0 && mt > d - 500000L) mt = d - 500000L;
            p.setMediaTime(mt);
            curSec = mt / 1000000L;
            say(sec > 0 ? "+10 s" : "-10 s");
        } catch (Throwable e) {
            say("O'tkazib bo'lmadi");
        }
    }

    private void volume(int d) {
        volLevel += d;
        if (volLevel < 0) volLevel = 0;
        if (volLevel > 100) volLevel = 100;
        VolumeControl v = vol;
        if (v != null) {
            try { v.setLevel(volLevel); } catch (Throwable e) { }
        }
        say("Ovoz: " + volLevel);
    }

    private String firstWord(String s) {
        int i = s.indexOf(' ');
        return i < 0 ? s : s.substring(0, i);
    }

    private void buildRecs() {
        recs = new Vector();
        String w0 = firstWord(cur.title).toLowerCase();
        for (int s = 3; s >= 0; s--) {
            for (int i = 0; i < vids.size(); i++) {
                Vid v = (Vid) vids.elementAt(i);
                if (v == cur) continue;
                int sc = 0;
                if (w0.length() > 0 && v.title.toLowerCase().indexOf(w0) >= 0) sc += 2;
                if (v.root.equals(cur.root)) sc += 1;
                if (sc == s) recs.addElement(v);
            }
        }
    }

    // ---------- vaqt ----------
    private static String two(long x) {
        return x < 10 ? "0" + x : "" + x;
    }

    private static String fmtTime(long s) {
        if (s < 0) return "--:--";
        long m = s / 60;
        long sec = s % 60;
        if (m >= 60) return (m / 60) + ":" + two(m % 60) + ":" + two(sec);
        return m + ":" + two(sec);
    }

    private String badgeText(Vid v) {
        if (v.dur >= 0) return fmtTime(v.dur);
        if (v.dur == -1) return v.ext;
        return null;
    }

    // ---------- chizish ----------
    protected void paint(Graphics g) {
        w = getWidth();
        h = getHeight();
        g.setClip(0, 0, w, h);
        if (state == PLAY) {
            paintPlay(g);
            return;
        }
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

    private void drawSoftBar(Graphics g, String left, String right) {
        int bot = h - 22;
        g.setColor(0x1C1C1C);
        g.fillRect(0, bot, w, 22);
        g.setColor(0x333333);
        g.drawLine(0, bot, w, bot);
        int sy = bot + (22 - fT.getHeight()) / 2;
        g.setFont(fT);
        g.setColor(0xFFFFFF);
        g.drawString(left, 6, sy, Graphics.TOP | Graphics.LEFT);
        g.drawString(right, w - 6, sy, Graphics.TOP | Graphics.RIGHT);
    }

    private void drawToast(Graphics g) {
        if (toast == null) return;
        int bot = h - 22;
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

        drawSoftBar(g, "Ochish", "Qidiruv");
        drawToast(g);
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
        g.setColor(0x303030);
        g.fillArc(px - 16, py - 16, 32, 32, 0, 360);
        g.setColor(0xFFFFFF);
        g.fillTriangle(px - 5, py - 9, px - 5, py + 9, px + 9, py);

        String bt = badgeText(v);
        g.setFont(fM);
        if (bt != null) {
            int bw = fM.stringWidth(bt) + 8;
            int bh = fM.getHeight();
            g.setColor(0x000000);
            g.fillRoundRect(tx + tw - bw - 4, ty + th - bh - 4, bw, bh, 6, 6);
            g.setColor(0xFFFFFF);
            g.drawString(bt, tx + tw - bw, ty + th - bh - 4, Graphics.TOP | Graphics.LEFT);
        }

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

    private int listTop() {
        return vh() + 5 + fM.getHeight() + 2 * fT.getHeight() + 2 + fM.getHeight() + 2;
    }

    private void paintPlay(Graphics g) {
        int vh = vh();
        int areaH = full ? h : vh;
        if (status != null) {
            g.setClip(0, 0, w, areaH);
            g.setColor(0x000000);
            g.fillRect(0, 0, w, areaH);
            String[] ls = wrap(status, fM, w - 16, 5);
            g.setFont(fM);
            g.setColor(0xFFFFFF);
            for (int i = 0; i < ls.length; i++) {
                g.drawString(ls[i], w / 2, areaH / 2 - 20 + i * fM.getHeight(), Graphics.TOP | Graphics.HCENTER);
            }
        }
        if (full) {
            g.setClip(0, 0, w, h);
            return;
        }
        g.setClip(0, vh, w, h - vh);
        g.setColor(0x0F0F0F);
        g.fillRect(0, vh, w, h - vh);

        int pw = 0;
        if (totSec > 0) pw = (int) (curSec * w / totSec);
        if (pw > w) pw = w;
        g.setColor(0x4D4D4D);
        g.fillRect(0, vh, w, 3);
        g.setColor(0xFF0033);
        g.fillRect(0, vh, pw, 3);

        int y = vh + 5;
        g.setFont(fM);
        g.setColor(0xAAAAAA);
        g.drawString(fmtTime(curSec) + " / " + (totSec >= 0 ? fmtTime(totSec) : "--:--"), 6, y, Graphics.TOP | Graphics.LEFT);
        if (!playing && status == null) {
            g.setColor(0xFFFFFF);
            g.drawString("Pauza", w - 6, y, Graphics.TOP | Graphics.RIGHT);
        }
        y += fM.getHeight();
        String[] tl = wrap(cur.title, fT, w - 16, 2);
        g.setFont(fT);
        g.setColor(0xFFFFFF);
        g.drawString(tl[0], 6, y, Graphics.TOP | Graphics.LEFT);
        g.drawString(tl[1], 6, y + fT.getHeight(), Graphics.TOP | Graphics.LEFT);
        y += 2 * fT.getHeight() + 2;
        g.setFont(fM);
        g.setColor(0xAAAAAA);
        g.drawString("Tavsiya etilganlar", 6, y, Graphics.TOP | Graphics.LEFT);

        int top = listTop();
        int bot = h - 22;
        g.setClip(0, top, w, bot - top);
        int rh = 44;
        for (int i = 0; i < recs.size(); i++) {
            int ry = top - rscroll + i * rh;
            if (ry + rh < top || ry > bot) continue;
            drawRow(g, (Vid) recs.elementAt(i), i == rsel, ry, rh);
        }
        g.setClip(0, vh, w, h - vh);
        drawSoftBar(g, "Ochish", "Orqaga");
        drawToast(g);
        g.setClip(0, 0, w, h);
    }

    private void drawRow(Graphics g, Vid v, boolean on, int y, int rh) {
        int cx = 3;
        int cw = w - 6;
        if (on) {
            g.setColor(0x272727);
            g.fillRoundRect(cx, y, cw, rh - 2, 8, 8);
            g.setColor(0x3EA6FF);
            g.drawRoundRect(cx, y, cw, rh - 2, 8, 8);
        }
        int tx = 8;
        int ty = y + 4;
        int tw = 64;
        int th = 36;
        shade(g, v.color, tx, ty, tw, th);
        g.setColor(0xFFFFFF);
        g.fillTriangle(tx + tw / 2 - 4, ty + th / 2 - 6, tx + tw / 2 - 4, ty + th / 2 + 6, tx + tw / 2 + 6, ty + th / 2);
        int nx = tx + tw + 6;
        String[] ls = wrap(v.title, fT, w - nx - 6, 1);
        g.setFont(fT);
        g.setColor(0xFFFFFF);
        g.drawString(ls[0], nx, ty, Graphics.TOP | Graphics.LEFT);
        g.setFont(fM);
        g.setColor(0xAAAAAA);
        String meta = (v.dur >= 0 ? fmtTime(v.dur) + "  " : "") + v.root;
        g.drawString(meta, nx, ty + fT.getHeight(), Graphics.TOP | Graphics.LEFT);
    }

    private void shade(Graphics g, int col, int x, int y, int wd, int ht) {
        int r = (col >> 16) & 255;
        int gg = (col >> 8) & 255;
        int b = col & 255;
        int bands = 10;
        for (int i = 0; i < bands; i++) {
            int p = i * 45 / (bands - 1);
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

    private void ensureRecVisible() {
        int rh = 44;
        int viewH = (h - 22) - listTop();
        int yt = rsel * rh;
        if (yt < rscroll) rscroll = yt;
        if (yt + rh > rscroll + viewH) rscroll = yt + rh - viewH;
        if (rscroll < 0) rscroll = 0;
    }

    private void handleKey(int k) {
        if (state == SPLASH) {
            goHome();
            return;
        }
        int ga = 0;
        try { ga = getGameAction(k); } catch (Exception e) { }
        if (state == PLAY) {
            handlePlayKey(k, ga);
            return;
        }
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
            play((Vid) vids.elementAt(sel));
        } else if (right) {
            say("Qidiruv keyingi bosqichda");
        }
    }

    private void handlePlayKey(int k, int ga) {
        if (k == KEY_POUND) {
            full = !full;
            applyLayout();
            repaint();
            return;
        }
        if (k == KEY_STAR) {
            if (playing) {
                togglePause();
                say("To'xtadi. * - bosh oyna");
            } else {
                leavePlay();
            }
            return;
        }
        if (k == -7) {
            leavePlay();
            return;
        }
        if (k == -6) {
            if (recs.size() > 0) play((Vid) recs.elementAt(rsel));
            return;
        }
        if (k == KEY_NUM1) {
            volume(-10);
            return;
        }
        if (k == KEY_NUM3) {
            volume(10);
            return;
        }
        if (k == -3 || ga == LEFT || k == KEY_NUM4) {
            seek(-10);
            return;
        }
        if (k == -4 || ga == RIGHT || k == KEY_NUM6) {
            seek(10);
            return;
        }
        if (k == -5 || ga == FIRE || k == KEY_NUM5) {
            togglePause();
            return;
        }
        if (full) return;
        int n = recs.size();
        if (n == 0) return;
        if (k == -1 || ga == UP || k == KEY_NUM2) {
            rsel = (rsel + n - 1) % n;
            ensureRecVisible();
            repaint();
        } else if (k == -2 || ga == DOWN || k == KEY_NUM8) {
            rsel = (rsel + 1) % n;
            ensureRecVisible();
            repaint();
        }
    }
}