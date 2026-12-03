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
        if (app == null) {
            app = new App(this);
        }
        Display.getDisplay(this).setCurrent(app);
    }

    protected void pauseApp() {
        if (app != null) {
            app.onPauseMidlet();
        }
    }

    protected void destroyApp(boolean u) {
        if (app != null) {
            app.stop();
        }
    }

    int openNative(String url) {
        try {
            return platformRequest(url) ? 2 : 1;
        } catch (Throwable e) {
            return 0;
        }
    }

    void quit() {
        try {
            destroyApp(true);
        } catch (Throwable e) { }
        try {
            notifyDestroyed();
        } catch (Throwable e) { }
    }
}

class Vid {
    String path;
    String title;
    String root;
    String ext;
    int color;
    long dur = -2;
    int stage = 0;
    Image thumb = null;
}

class Finder implements Runnable {
    private App a;
    Finder(App a) { this.a = a; }
    public void run() { a.scan(); }
}

class MetaWorker implements Runnable {
    private App a;
    MetaWorker(App a) { this.a = a; }
    public void run() { a.metaLoop(); }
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
    private static final boolean LEFT_IS_FORWARD = true;
    private static final int[] PAL = {
        0xE74C3C, 0x9B59B6, 0x3498DB, 0x1ABC9C,
        0xF39C12, 0x7F8C8D, 0x5D6D7E, 0x2ECC71
    };

    private YT midlet;
    private volatile int state = SPLASH;
    private int t = 0;
    private int tick = 0;
    private volatile boolean alive = true;
    private volatile boolean scanning = true;
    private volatile boolean scanBusy = false;
    private volatile boolean denied = false;
    private volatile boolean metaDenied = false;
    private volatile int snapState = 0;
    private int snapFail = 0;
    private boolean started = false;
    private String err = null;
    private Vector vids = new Vector();
    private Vector done = new Vector();
    private Vector thumbQ = new Vector();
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
    private boolean clearVideo = false;
    private Vid cur = null;
    private String status = null;
    private long curSec = 0;
    private long totSec = -1;
    private int volLevel = 70;
    private volatile int starts = 0;
    private volatile int seekDir = 0;
    private int seekTick = 0;
    private final Object lock = new Object();
    private Vector recs = new Vector();
    private int rsel = 0;
    private int rscroll = 0;

    private Font fLogo = Font.getFont(Font.FACE_SYSTEM, Font.STYLE_BOLD, Font.SIZE_LARGE);
    private Font fHead = Font.getFont(Font.FACE_SYSTEM, Font.STYLE_BOLD, Font.SIZE_MEDIUM);
    private Font fT = Font.getFont(Font.FACE_SYSTEM, Font.STYLE_BOLD, Font.SIZE_SMALL);
    private Font fM = Font.getFont(Font.FACE_SYSTEM, Font.STYLE_PLAIN, Font.SIZE_SMALL);

    App(YT m) {
        midlet = m;
        setFullScreenMode(true);
        w = Math.max(1, getWidth());
        h = Math.max(1, getHeight());
        new Thread(this).start();
    }

    protected void sizeChanged(int nw, int nh) {
        if (nw > 0 && nh > 0) {
            w = nw;
            h = nh;
            if (state == PLAY) {
                clearVideo = true;
                applyLayout();
            }
            repaint();
        }
    }

    void onPauseMidlet() {
        seekDir = 0;
        if (state == PLAY && playing) {
            togglePause();
        }
    }

    void stop() {
        alive = false;
        starts++;
        stopPlayer();
    }

    private void goHome() {
        state = HOME;
        if (!started) {
            started = true;
            startScan();
            new Thread(new MetaWorker(this)).start();
        }
        repaint();
    }

    private void startScan() {
        if (scanBusy) return;
        scanBusy = true;
        scanning = true;
        denied = false;
        err = null;
        synchronized (vids) {
            vids.removeAllElements();
        }
        done.removeAllElements();
        thumbQ.removeAllElements();
        sel = 0;
        scroll = 0;
        new Thread(new Finder(this)).start();
        repaint();
    }

    public void run() {
        while (alive) {
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) { }
            if (!alive) break;

            tick++;
            boolean rp = false;

            if (state == SPLASH) {
                t++;
                if (t >= 60) {
                    goHome();
                    continue;
                }
                rp = true;
            } else if (state == HOME) {
                if (scanning && tick % 8 == 0) rp = true;
            } else if (state == PLAY) {
                if (seekDir != 0) {
                    seekTick++;
                    if (seekTick >= 6 && seekTick % 4 == 0) {
                        seek(seekDir * 6, false);
                        rp = true;
                    }
                }
                if (ended) {
                    ended = false;
                    Vid nextV = null;
                    if (recs.size() > 0) {
                        int idx = (rsel >= 0 && rsel < recs.size()) ? rsel : 0;
                        nextV = (Vid) recs.elementAt(idx);
                    }
                    if (nextV != null) {
                        play(nextV);
                        continue;
                    }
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

            if (rp && alive) repaint();
        }
    }

    // ---------- videolarni topish ----------
    void scan() {
        try {
            String[] props = { "fileconn.dir.videos", "fileconn.dir.memorycard.videos" };
            for (int i = 0; i < props.length && alive && vids.size() < 150; i++) {
                String u = null;
                try { u = System.getProperty(props[i]); } catch (Throwable e) { }
                if (u != null && u.length() > 0) walk(u, rootOf(u), 0);
            }
            if (alive && vids.size() < 150) {
                Enumeration roots = FileSystemRegistry.listRoots();
                while (roots != null && roots.hasMoreElements() && alive && vids.size() < 150) {
                    String r = (String) roots.nextElement();
                    walk("file:///" + r, r, 0);
                }
            }
        } catch (SecurityException e) {
            denied = true;
        } catch (Throwable e) {
            err = "Xato: " + e.toString();
        } finally {
            scanning = false;
            scanBusy = false;
        }
        if (alive) repaint();
    }

    private void walk(String url, String root, int depth) {
        if (depth > 3 || vids.size() >= 150 || !alive) return;
        if (!url.endsWith("/")) url = url + "/";
        String key = url.toLowerCase();
        for (int i = 0; i < done.size(); i++) {
            if (key.equals((String) done.elementAt(i))) return;
        }
        done.addElement(key);

        FileConnection fc = null;
        Vector dirs = new Vector();
        try {
            fc = (FileConnection) Connector.open(url, Connector.READ);
            if (!fc.exists()) return;
            Enumeration en = fc.list();
            while (en != null && en.hasMoreElements() && alive) {
                String n = (String) en.nextElement();
                if (n == null || n.length() == 0) continue;
                if (n.endsWith("/")) {
                    if (!skipDir(n)) dirs.addElement(n);
                } else {
                    addIfVideo(url, n, root);
                    if (vids.size() >= 150) break;
                }
            }
        } catch (SecurityException e) {
            denied = true;
        } catch (Throwable e) {
            if (err == null && depth == 0) err = "Xato: " + e.toString();
        } finally {
            if (fc != null) {
                try { fc.close(); } catch (Throwable e2) { }
            }
        }

        for (int i = 0; i < dirs.size() && alive && vids.size() < 150; i++) {
            walk(url + (String) dirs.elementAt(i), root, depth + 1);
        }
    }

    private boolean skipDir(String n) {
        String l = n.toLowerCase();
        if (l.endsWith("/")) l = l.substring(0, l.length() - 1);
        if (l.length() == 0) return true;
        char c = l.charAt(0);
        if (c == '.' || c == '_') return true;
        String[] bad = {
            "graphics", "tones", "images", "photos", "pictures",
            "music", "sounds", "recordings", "system", "private",
            "themes", "predefgraphics", "predeftones", "screensavers",
            "wallpapers", "audio"
        };
        for (int i = 0; i < bad.length; i++) {
            if (l.equals(bad[i])) return true;
        }
        return false;
    }

    private void addIfVideo(String url, String n, String root) {
        String l = n.toLowerCase();
        String ext = null;
        if (l.endsWith(".3gp")) ext = "3GP";
        else if (l.endsWith(".mp4")) ext = "MP4";
        else if (l.endsWith(".3g2")) ext = "3G2";
        if (ext == null || n.length() <= 4) return;

        String path = url + n;
        synchronized (vids) {
            for (int i = 0; i < vids.size(); i++) {
                if (path.equals(((Vid) vids.elementAt(i)).path)) return;
            }
            Vid v = new Vid();
            v.path = path;
            String base = n.substring(0, n.length() - 4);
            v.title = base.replace('_', ' ');
            v.root = rootName(root);
            v.ext = ext;
            int s = 0;
            for (int i = 0; i < base.length(); i++) s += base.charAt(i);
            v.color = PAL[s % PAL.length];
            vids.addElement(v);
        }
    }

    private String rootOf(String url) {
        String s = url;
        if (s.startsWith("file:///")) s = s.substring(8);
        int i = s.indexOf('/');
        if (i > 0) s = s.substring(0, i + 1);
        return s;
    }

    private String rootName(String r) {
        if (r == null) return "";
        String l = r.toLowerCase();
        if (l.startsWith("c:")) return "Telefon";
        if (l.startsWith("e:")) return "SD karta";
        return r;
    }

    // ---------- davomiylik va rasm (fonda) ----------
    void metaLoop() {
        while (alive) {
            Vid v = null;
            if (state == HOME && !scanning && !metaDenied) {
                v = nextMeta();
            }
            if (v == null) {
                try { Thread.sleep(400); } catch (InterruptedException e) { }
                continue;
            }
            loadMeta(v);
            if (state == HOME && alive) repaint();
        }
    }

    private Vid pick(int i, int stage) {
        synchronized (vids) {
            if (i < 0 || i >= vids.size()) return null;
            Vid v = (Vid) vids.elementAt(i);
            if (v.stage != stage) return null;
            if (stage == 1 && v.thumb != null) return null;
            return v;
        }
    }

    private Vid nextMeta() {
        try {
            int n;
            synchronized (vids) {
                n = vids.size();
            }
            if (n == 0) return null;
            int s = sel;
            if (s >= n) s = n - 1;
            if (s < 0) s = 0;

            for (int d = 0; d <= 3; d++) {
                Vid v = pick(s + d, 0);
                if (v != null) return v;
                if (d > 0) {
                    v = pick(s - d, 0);
                    if (v != null) return v;
                }
            }
            if (snapState >= 0) {
                for (int d = 0; d <= 2; d++) {
                    Vid v = pick(s + d, 1);
                    if (v != null) return v;
                    if (d > 0) {
                        v = pick(s - d, 1);
                        if (v != null) return v;
                    }
                }
            }
            for (int d = 4; d < n; d++) {
                Vid v = pick(s + d, 0);
                if (v != null) return v;
                v = pick(s - d, 0);
                if (v != null) return v;
            }
        } catch (Throwable e) { }
        return null;
    }
    private void loadMeta(Vid v) {
        if (state != HOME || !alive) return;
        if (v.stage == 0) {
            Player p = null;
            try {
                p = Manager.createPlayer(v.path);
                p.realize();
                long d = p.getDuration();
                v.dur = d > 0 ? d / 1000000L : -1;
            } catch (SecurityException e) {
                metaDenied = true;
                return;
            } catch (Throwable e) {
                v.dur = -1;
            } finally {
                if (p != null) {
                    try { p.close(); } catch (Throwable e2) { }
                }
            }
            v.stage = 1;
            return;
        }
        if (v.stage == 1 && state == HOME && alive) {
            v.stage = 2;
            if (snapState >= 0) makeThumb(v);
        }
    }

    private void makeThumb(Vid v) {
        Player p = null;
        try {
            p = Manager.createPlayer(v.path);
            p.realize();
            VideoControl c = (VideoControl) p.getControl("VideoControl");
            if (c == null) {
                snapFail++;
                if (snapState == 0 && snapFail >= 3) snapState = -1;
                return;
            }
            c.initDisplayMode(VideoControl.USE_DIRECT_VIDEO, this);
            c.setVisible(false);
            VolumeControl vl = (VolumeControl) p.getControl("VolumeControl");
            if (vl != null) {
                try { vl.setMute(true); } catch (Throwable eM) {
                    try { vl.setLevel(0); } catch (Throwable eL) { }
                }
            }
            p.prefetch();
            try {
                long d = p.getDuration();
                if (d > 0) p.setMediaTime(d / 5);
            } catch (Throwable e0) { }
            p.start();
            try { Thread.sleep(350); } catch (InterruptedException e1) { }
            byte[] raw = c.getSnapshot(null);
            if (raw == null || raw.length == 0) {
                snapFail++;
                if (snapState == 0 && snapFail >= 3) snapState = -1;
                return;
            }
            Image big = Image.createImage(raw, 0, raw.length);
            v.thumb = scaleImg(big, 160, 90);
            snapState = 1;
            thumbQ.addElement(v);
            while (thumbQ.size() > 8) {
                Vid o = (Vid) thumbQ.elementAt(0);
                thumbQ.removeElementAt(0);
                o.thumb = null;
                if (o.stage == 2) o.stage = 1;
            }
        } catch (Throwable e) {
            snapFail++;
            if (snapState == 0 && snapFail >= 3) snapState = -1;
        } finally {
            if (p != null) {
                try { p.stop(); } catch (Throwable e2) { }
                try { p.close(); } catch (Throwable e3) { }
            }
        }
    }

    private Image scaleImg(Image src, int maxW, int maxH) {
        int sw = src.getWidth();
        int sh = src.getHeight();
        if (sw <= 0 || sh <= 0) return src;
        int dw = maxW;
        int dh = sh * maxW / sw;
        if (dh > maxH) {
            dh = maxH;
            dw = sw * maxH / sh;
        }
        if (dw < 1) dw = 1;
        if (dh < 1) dh = 1;
        int[] out = new int[dw * dh];
        int[] row = new int[sw];
        int lastY = -1;
        for (int y = 0; y < dh; y++) {
            int sy = y * sh / dh;
            if (sy != lastY) {
                src.getRGB(row, 0, sw, 0, sy, sw, 1);
                lastY = sy;
            }
            for (int x = 0; x < dw; x++) out[y * dw + x] = row[x * sw / dw];
        }
        return Image.createRGBImage(out, dw, dh, false);
    }

    // ---------- ijro ----------
    private int vh() { return Math.max(40, w * 9 / 16); }

    private void play(Vid v) {
        if (v == null) return;
        seekDir = 0;
        stopPlayer();
        cur = v;
        state = PLAY;
        full = false;
        clearVideo = true;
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
            if (token != starts || !alive || state != PLAY) return;
            Player p = null;
            try {
                p = Manager.createPlayer(v.path);
                p.addPlayerListener(this);
                p.realize();
                VideoControl c = (VideoControl) p.getControl("VideoControl");
                if (c != null) c.initDisplayMode(VideoControl.USE_DIRECT_VIDEO, this);
                VolumeControl vl = (VolumeControl) p.getControl("VolumeControl");

                if (token != starts || !alive || state != PLAY) {
                    p.close();
                    return;
                }

                player = p;
                vc = c;
                vol = vl;
                p.prefetch();

                if (token != starts || !alive || state != PLAY) {
                    stopPlayer();
                    return;
                }

                applyLayout();
                if (c != null) c.setVisible(true);
                if (vl != null) vl.setLevel(volLevel);
                p.start();
                playing = true;
                status = null;
                clearVideo = false;
                long d = p.getDuration();
                if (d > 0) {
                    totSec = d / 1000000L;
                    v.dur = totSec;
                }
            } catch (Throwable e) {
                status = "Ijro xatosi: " + e.toString();
                playing = false;
                if (p != null && p != player) {
                    try { p.close(); } catch (Throwable e2) { }
                }
            }
        }
        if (alive) repaint();
    }

    private void applyLayout() {
        VideoControl c = vc;
        if (c == null) return;
        try {
            int aw = w;
            int ah = full ? h : vh();
            int sw = 0;
            int sh = 0;
            try {
                sw = c.getSourceWidth();
                sh = c.getSourceHeight();
            } catch (Throwable e) { }
            int dw = aw;
            int dh = ah;
            if (sw > 0 && sh > 0) {
                dh = sh * aw / sw;
                if (dh > ah) {
                    dh = ah;
                    dw = sw * ah / sh;
                }
            }
            if (dw < 1) dw = 1;
            if (dh < 1) dh = 1;
            c.setDisplaySize(dw, dh);
            c.setDisplayLocation((aw - dw) / 2, (ah - dh) / 2);
        } catch (Throwable e) { }
    }

    private void stopPlayer() {
        Player p = player;
        VideoControl c = vc;
        player = null;
        vc = null;
        vol = null;
        playing = false;
        ended = false;
        if (c != null) {
            try { c.setVisible(false); } catch (Throwable e) { }
        }
        if (p != null) {
            try { p.stop(); } catch (Throwable e) { }
            try { p.close(); } catch (Throwable e) { }
        }
    }

    public void playerUpdate(Player p, String event, Object data) {
        if (PlayerListener.END_OF_MEDIA.equals(event) && p == player) {
            playing = false;
            ended = true;
        }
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
        seekDir = 0;
        starts++;
        stopPlayer();
        full = false;
        status = null;
        if (cur != null) {
            int i;
            synchronized (vids) {
                i = vids.indexOf(cur);
            }
            if (i >= 0) {
                sel = i;
                ensureVisible();
            }
        }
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

    private void seek(int sec, boolean msg) {
        Player p = player;
        if (p == null) return;
        try {
            long mt = p.getMediaTime();
            if (mt < 0) mt = curSec * 1000000L;
            mt = mt + sec * 1000000L;
            if (mt < 0) mt = 0;
            long d = p.getDuration();
            if (d > 0 && mt > d - 500000L) mt = d - 500000L;
            p.setMediaTime(mt);
            curSec = mt / 1000000L;
            if (msg) say(sec > 0 ? "+10 s" : "-10 s");
        } catch (Throwable e) {
            if (msg) say("O'tkazib bo'lmadi");
        }
    }

    private void startSeek(boolean left) {
        int dir;
        if (full) dir = LEFT_IS_FORWARD ? (left ? 1 : -1) : (left ? -1 : 1);
        else dir = left ? -1 : 1;
        seekDir = dir;
        seekTick = 0;
        seek(dir * 10, true);
    }

    private void toggleFull() {
        full = !full;
        clearVideo = true;
        applyLayout();
        repaint();
    }

    private void openNative() {
        Vid v = cur;
        if (v == null) return;
        if (playing) togglePause();
        int r = midlet.openNative(v.path);
        if (r == 0) {
            say("Telefon pleyeri ochilmadi");
        } else {
            say("Tashqi pleyerga yuborildi");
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
        if (s == null) return "";
        int i = s.indexOf(' ');
        return i < 0 ? s : s.substring(0, i);
    }

    private void buildRecs() {
        recs = new Vector();
        if (cur == null) return;
        String w0 = firstWord(cur.title).toLowerCase();
        synchronized (vids) {
            for (int s = 3; s >= 0; s--) {
                for (int i = 0; i < vids.size(); i++) {
                    Vid v = (Vid) vids.elementAt(i);
                    if (v == cur) continue;
                    int sc = 0;
                    if (w0.length() > 0 && v.title.toLowerCase().indexOf(w0) >= 0) sc += 2;
                    if (v.root != null && v.root.equals(cur.root)) sc += 1;
                    if (sc == s) recs.addElement(v);
                }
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
        w = Math.max(1, getWidth());
        h = Math.max(1, getHeight());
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

        int n;
        synchronized (vids) {
            n = vids.size();
        }
        g.setClip(0, top, w, Math.max(0, bot - top));
        if (n == 0) {
            String msg;
            if (scanning) msg = "Videolar qidirilmoqda...";
            else if (denied) msg = "Fayllarga ruxsat berilmadi. OK ni bosib qayta urining va so'rovlarga Ha (chap tugma) deb javob bering.";
            else if (err != null) msg = err;
            else msg = "Video topilmadi. 3gp yoki mp4 faylni telefon yoki SD kartaning Video papkasiga joylang. OK - qayta qidirish.";
            String[] ls = wrap(msg, fM, w - 20, 7);
            g.setFont(fM);
            g.setColor(0xAAAAAA);
            for (int i = 0; i < ls.length; i++) {
                g.drawString(ls[i], w / 2, top + 20 + i * fM.getHeight(), Graphics.TOP | Graphics.HCENTER);
            }
        } else {
            int ch = cardH();
            synchronized (vids) {
                for (int i = 0; i < vids.size(); i++) {
                    int y = top - scroll + i * ch;
                    if (y + ch < top || y > bot) continue;
                    drawCard(g, (Vid) vids.elementAt(i), i == sel, y);
                }
            }
        }
        g.setClip(0, 0, w, h);

        drawSoftBar(g, (n == 0 && !scanning) ? "Qayta" : "Ochish", "Qidiruv");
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
        Image im = v.thumb;
        if (im != null) {
            g.setColor(0x000000);
            g.fillRect(tx, ty, tw, th);
            g.drawImage(im, tx + (tw - im.getWidth()) / 2, ty + (th - im.getHeight()) / 2, Graphics.TOP | Graphics.LEFT);
        } else {
            g.setColor(v.color);
            g.fillRect(tx, ty, tw, th);
            String ini = (v.title != null && v.title.length() > 0) ? v.title.substring(0, 1).toUpperCase() : "?";
            g.setFont(fLogo);
            g.setColor(0xFFFFFF);
            g.drawString(ini, tx + 8, ty + 4, Graphics.TOP | Graphics.LEFT);
            int px = tx + tw / 2;
            int py = ty + th / 2;
            g.setColor(0x202020);
            g.fillArc(px - 16, py - 16, 32, 32, 0, 360);
            g.setColor(0xFFFFFF);
            g.fillTriangle(px - 5, py - 9, px - 5, py + 9, px + 9, py);
        }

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

        String[] ls = wrap(v.title != null ? v.title : "", fT, tw - 4, 2);
        int fh = fT.getHeight();
        int yy = ty + th + 4;
        g.setFont(fT);
        g.setColor(0xFFFFFF);
        g.drawString(ls[0], tx + 2, yy, Graphics.TOP | Graphics.LEFT);
        g.drawString(ls[1], tx + 2, yy + fh, Graphics.TOP | Graphics.LEFT);
        g.setFont(fM);
        g.setColor(0xAAAAAA);
        g.drawString(v.root != null ? v.root : "", tx + 2, yy + 2 * fh, Graphics.TOP | Graphics.LEFT);
    }

    private int listTop() {
        return vh() + 5 + fM.getHeight() + 2 * fT.getHeight() + 2 + fM.getHeight() + 2;
    }

    private void paintPlay(Graphics g) {
        int vh = vh();
        int areaH = full ? h : vh;
        if (status != null || clearVideo) {
            g.setClip(0, 0, w, areaH);
            g.setColor(0x000000);
            g.fillRect(0, 0, w, areaH);
            clearVideo = false;
            if (status != null) {
                String[] ls = wrap(status, fM, w - 16, 5);
                g.setFont(fM);
                g.setColor(0xFFFFFF);
                for (int i = 0; i < ls.length; i++) {
                    g.drawString(ls[i], w / 2, areaH / 2 - 20 + i * fM.getHeight(), Graphics.TOP | Graphics.HCENTER);
                }
            }
        }
        if (full) {
            g.setClip(0, 0, w, h);
            drawToast(g);
            return;
        }
        g.setClip(0, vh, w, Math.max(0, h - vh));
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
        String[] tl = wrap(cur != null && cur.title != null ? cur.title : "", fT, w - 16, 2);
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
        g.setClip(0, top, w, Math.max(0, bot - top));
        int rh = 44;
        for (int i = 0; i < recs.size(); i++) {
            int ry = top - rscroll + i * rh;
            if (ry + rh < top || ry > bot) continue;
            drawRow(g, (Vid) recs.elementAt(i), i == rsel, ry, rh);
        }
        g.setClip(0, vh, w, Math.max(0, h - vh));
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
        g.setColor(v.color);
        g.fillRect(tx, ty, tw, th);
        g.setColor(0xFFFFFF);
        g.fillTriangle(tx + tw / 2 - 4, ty + th / 2 - 6, tx + tw / 2 - 4, ty + th / 2 + 6, tx + tw / 2 + 6, ty + th / 2);
        int nx = tx + tw + 6;
        String[] ls = wrap(v.title != null ? v.title : "", fT, Math.max(10, w - nx - 6), 1);
        g.setFont(fT);
        g.setColor(0xFFFFFF);
        g.drawString(ls[0], nx, ty, Graphics.TOP | Graphics.LEFT);
        g.setFont(fM);
        g.setColor(0xAAAAAA);
        String meta = (v.dur >= 0 ? fmtTime(v.dur) + "  " : "") + (v.root != null ? v.root : "");
        g.drawString(meta, nx, ty + fT.getHeight(), Graphics.TOP | Graphics.LEFT);
    }

    private String[] wrap(String s, Font f, int maxW, int lines) {
        String[] out = new String[lines];
        if (s == null) s = "";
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

    protected void keyRepeated(int k) {
        if (state == PLAY) {
            if (k == KEY_NUM1 || k == KEY_NUM3) handleKey(k);
            return;
        }
        handleKey(k);
    }

    protected void keyReleased(int k) {
        seekDir = 0;
        seekTick = 0;
    }

    private void say(String s) {
        toast = s;
        toastT = 40;
        repaint();
    }

    private void ensureVisible() {
        int ch = cardH();
        int viewH = Math.max(1, h - 22 - 30);
        int yt = sel * ch;
        if (yt < scroll) scroll = yt;
        if (yt + ch > scroll + viewH) scroll = yt + ch - viewH;
        if (scroll < 0) scroll = 0;
    }

    private void ensureRecVisible() {
        int rh = 44;
        int viewH = Math.max(1, (h - 22) - listTop());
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

        int n;
        synchronized (vids) {
            n = vids.size();
        }
        if (sel >= n && n > 0) sel = 0;

        if (up && n > 0) {
            sel = (sel + n - 1) % n;
            ensureVisible();
            repaint();
        } else if (down && n > 0) {
            sel = (sel + 1) % n;
            ensureVisible();
            repaint();
        } else if (ok) {
            Vid target = null;
            if (n > 0) {
                synchronized (vids) {
                    if (sel >= 0 && sel < vids.size()) {
                        target = (Vid) vids.elementAt(sel);
                    }
                }
            }
            if (target != null) play(target);
            else if (!scanning) startScan();
        } else if (right) {
            say("Qidiruv keyingi bosqichda");
        }
    }

    private void handlePlayKey(int k, int ga) {
        if (k == KEY_POUND) {
            toggleFull();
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
        if (k == KEY_NUM0) {
            openNative();
            return;
        }
        if (k == -7) {
            leavePlay();
            return;
        }
        if (k == -6) {
            if (recs.size() > 0 && rsel >= 0 && rsel < recs.size()) {
                play((Vid) recs.elementAt(rsel));
            }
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
        boolean left = (k == -3 || ga == LEFT || k == KEY_NUM4);
        boolean right = (k == -4 || ga == RIGHT || k == KEY_NUM6);
        if (left) {
            startSeek(true);
            return;
        }
        if (right) {
            startSeek(false);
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