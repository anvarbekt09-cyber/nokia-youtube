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

public class YT extends MIDlet implements CommandListener {
    private App app;
    private TextBox searchBox;
    private final Command cmdSearchOk = new Command("Qidirish", Command.OK, 1);
    private final Command cmdSearchBack = new Command("Bekor", Command.BACK, 2);

    protected void startApp() {
        Display d = Display.getDisplay(this);
        if (app == null) {
            app = new App(this);
            d.setCurrent(app);
            app.startLoop();
        } else {
            d.setCurrent(app);
            app.onResumeMidlet();
        }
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

    void openSearch(String initial) {
        if (searchBox == null) {
            searchBox = new TextBox("Video qidirish", "", 60, TextField.ANY);
            searchBox.addCommand(cmdSearchOk);
            searchBox.addCommand(cmdSearchBack);
            searchBox.setCommandListener(this);
        }
        searchBox.setString(initial != null ? initial : "");
        Display.getDisplay(this).setCurrent(searchBox);
    }

    public void commandAction(Command c, Displayable d) {
        if (d == searchBox) {
            if (c == cmdSearchOk) {
                String q = searchBox.getString();
                Display.getDisplay(this).setCurrent(app);
                app.applySearchQuery(q);
            } else if (c == cmdSearchBack) {
                Display.getDisplay(this).setCurrent(app);
                app.cancelSearchIfEmpty();
            }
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
    private static final int SEARCH = 3;
    private static final boolean LEFT_IS_FORWARD = true;

    private static final String PREFERRED_VIDEO_DIR = "file:///E:/Videos/";
    private static final int SINGLE_SEEK_SEC = 5;
    private static final int DOUBLE_SEEK_SEC = 600; // 10 daqiqa
    private static final long DOUBLE_TAP_MS = 500L;

    private YT midlet;
    private volatile int state = SPLASH;
    private int t = 0;
    private int tick = 0;
    private volatile boolean alive = true;
    private volatile boolean loopStarted = false;
    private volatile boolean scanning = true;
    private volatile boolean scanBusy = false;
    private volatile boolean denied = false;
    private volatile boolean metaDenied = false;
    private boolean started = false;
    private String err = null;
    private Vector vids = new Vector();
    private Vector done = new Vector();
    private Vector thumbQ = new Vector();
    private int sel = 0;
    private int scroll = 0;

    private String searchQuery = "";
    private Vector searchHits = new Vector();
    private int ssel = 0;
    private int sscroll = 0;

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
    private long lastLeftTap = 0L;
    private long lastRightTap = 0L;
    private final Object lock = new Object();
    private Vector recs = new Vector();
    private int rsel = 0;
    private int rscroll = 0;
    private boolean recFocus = false;

    private Font fLogo = Font.getFont(Font.FACE_SYSTEM, Font.STYLE_BOLD, Font.SIZE_LARGE);
    private Font fHead = Font.getFont(Font.FACE_SYSTEM, Font.STYLE_BOLD, Font.SIZE_MEDIUM);
    private Font fT = Font.getFont(Font.FACE_SYSTEM, Font.STYLE_BOLD, Font.SIZE_SMALL);
    private Font fM = Font.getFont(Font.FACE_SYSTEM, Font.STYLE_PLAIN, Font.SIZE_SMALL);

    App(YT m) {
        midlet = m;
        try {
            setFullScreenMode(true);
        } catch (Throwable e) { }
        w = Math.max(1, getWidth());
        h = Math.max(1, getHeight());
    }

    void startLoop() {
        if (loopStarted) return;
        loopStarted = true;
        try {
            new Thread(this).start();
        } catch (Throwable e) { }
    }

    void onResumeMidlet() {
        w = Math.max(1, getWidth());
        h = Math.max(1, getHeight());
        if (state == PLAY) {
            clearVideo = true;
            applyLayout();
        }
        repaint();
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
            try {
                new Thread(new MetaWorker(this)).start();
            } catch (Throwable e) { }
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
        try {
            new Thread(new Finder(this)).start();
        } catch (Throwable e) {
            scanning = false;
            scanBusy = false;
        }
        repaint();
    }

    private static String normSearch(String s) {
        if (s == null) return "";
        String low = s.toLowerCase();
        StringBuffer sb = new StringBuffer(low.length());
        for (int i = 0; i < low.length(); i++) {
            char c = low.charAt(i);
            switch (c) {
                case '\u0430': c = 'a'; break;
                case '\u0435': case '\u0451': c = 'e'; break;
                case '\u043e': c = 'o'; break;
                case '\u0441': c = 'c'; break;
                case '\u0440': c = 'p'; break;
                case '\u0445': c = 'x'; break;
                case '\u0443': c = 'y'; break;
                case '\u043a': c = 'k'; break;
                case '\u043c': c = 'm'; break;
                case '\u0442': c = 't'; break;
                case '\u043d': c = 'h'; break;
                case '\u0432': c = 'b'; break;
                case '\u0438': case '\u0456': c = 'i'; break;
            }
            sb.append(c);
        }
        return sb.toString();
    }

    void applySearchQuery(String q) {
        searchQuery = (q != null) ? q.trim() : "";
        String low = normSearch(searchQuery);
        searchHits = new Vector();
        synchronized (vids) {
            for (int i = 0; i < vids.size(); i++) {
                Vid v = (Vid) vids.elementAt(i);
                String tt = normSearch(v.title);
                if (low.length() == 0 || tt.indexOf(low) >= 0) {
                    searchHits.addElement(v);
                }
            }
        }
        ssel = 0;
        sscroll = 0;
        state = SEARCH;
        repaint();
    }

    void cancelSearchIfEmpty() {
        if (searchHits.size() == 0 && state == SEARCH) {
            state = HOME;
            repaint();
        }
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
                if (t >= 50) {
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
                        seek(seekDir * SINGLE_SEEK_SEC, false);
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
                    } else {
                        try {
                            Player p = player;
                            if (p != null) {
                                p.stop();
                                p.setMediaTime(0L);
                            }
                            curSec = 0;
                        } catch (Throwable e) { }
                    }
                } else if (tick % 20 == 0) {
                    updateTime();
                    applyVolumeToPlayer();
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
            walk(PREFERRED_VIDEO_DIR, 0);

            String[] props = { "fileconn.dir.videos", "fileconn.dir.memorycard.videos" };
            for (int i = 0; i < props.length && alive && vids.size() < 100 && !denied; i++) {
                String u = null;
                try { u = System.getProperty(props[i]); } catch (Throwable e) { }
                if (u != null && u.length() > 0) walk(u, 0);
            }

            if (alive && vids.size() == 0 && !denied) {
                Enumeration roots = FileSystemRegistry.listRoots();
                while (roots != null && roots.hasMoreElements() && alive && vids.size() < 100 && !denied) {
                    String r = (String) roots.nextElement();
                    if (r != null && r.toLowerCase().indexOf("c:") < 0) {
                        walk("file:///" + r, 0);
                    }
                }
            }

            if (alive && vids.size() == 0 && !denied) {
                Enumeration roots = FileSystemRegistry.listRoots();
                while (roots != null && roots.hasMoreElements() && alive && vids.size() < 100 && !denied) {
                    String r = (String) roots.nextElement();
                    walk("file:///" + r, 0);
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

    private void walk(String url, int depth) {
        if (depth > 4 || vids.size() >= 100 || !alive || denied) return;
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
            if (!fc.exists() || !fc.isDirectory()) return;
            Enumeration en = fc.list();
            while (en != null && en.hasMoreElements() && alive) {
                String n = (String) en.nextElement();
                if (n == null || n.length() == 0 || n.equals("../") || n.equals("./")) continue;
                if (n.endsWith("/")) {
                    if (!skipDir(n)) dirs.addElement(n);
                } else {
                    addIfVideo(url, n);
                    if (vids.size() >= 100) break;
                }
            }
        } catch (SecurityException e) {
            denied = true;
        } catch (Throwable e) {
            if (err == null && depth == 0 && !PREFERRED_VIDEO_DIR.equals(url)) {
                err = "Xotira kartasini tekshiring";
            }
        } finally {
            if (fc != null) {
                try { fc.close(); } catch (Throwable e2) { }
            }
        }

        for (int i = 0; i < dirs.size() && alive && vids.size() < 100 && !denied; i++) {
            walk(url + (String) dirs.elementAt(i), depth + 1);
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

    private void addIfVideo(String url, String n) {
        String l = n.toLowerCase();
        boolean okExt = l.endsWith(".3gp") || l.endsWith(".3gpp") || l.endsWith(".mp4") || l.endsWith(".avi") || l.endsWith(".3g2");
        if (!okExt) return;
        int dot = n.lastIndexOf('.');
        if (dot <= 0) return;

        String path = url + n;
        synchronized (vids) {
            for (int i = 0; i < vids.size(); i++) {
                if (path.equals(((Vid) vids.elementAt(i)).path)) return;
            }
            Vid v = new Vid();
            v.path = path;
            String base = n.substring(0, dot);
            v.title = base.replace('_', ' ');
            vids.addElement(v);
        }
    }

    // ---------- davomiylik va rasm (fonda) ----------
    void metaLoop() {
        while (alive) {
            Vid v = null;
            if ((state == HOME || state == SEARCH) && !scanning && !metaDenied) {
                v = nextMeta();
            }
            if (v == null) {
                try { Thread.sleep(300); } catch (InterruptedException e) { }
                continue;
            }
            loadMeta(v);
            if ((state == HOME || state == SEARCH) && alive) repaint();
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
            for (int d = 0; d <= 3; d++) {
                Vid v = pick(s + d, 1);
                if (v != null) return v;
                if (d > 0) {
                    v = pick(s - d, 1);
                    if (v != null) return v;
                }
            }
            for (int i = 0; i < n; i++) {
                Vid v = pick(i, 0);
                if (v != null) return v;
            }
            for (int i = 0; i < n; i++) {
                Vid v = pick(i, 1);
                if (v != null) return v;
            }
        } catch (Throwable e) { }
        return null;
    }
    private void loadMeta(Vid v) {
        if (state == PLAY || !alive) return;
        if (v.stage == 0) {
            Player p = null;
            try {
                p = Manager.createPlayer(v.path);
                p.realize();
                long d = p.getDuration();
                if (d <= 0) {
                    p.prefetch();
                    d = p.getDuration();
                }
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
        if (v.stage == 1 && state != PLAY && alive) {
            v.stage = 2;
            makeThumb(v);
        }
    }

    // IMPROVED 3GP THUMBNAIL ENGINE
    Image getThumbnail(String path) {
        Player temp = null;
        try {
            String formats = null;
            try {
                formats = System.getProperty("video.snapshot.encodings");
            } catch (Throwable eProp) { }
            if (formats != null && formats.length() == 0) {
                return null;
            }

            temp = Manager.createPlayer(path);
            temp.realize();

            VideoControl vcSnap = (VideoControl) temp.getControl("VideoControl");
            if (vcSnap == null) {
                return null;
            }

            vcSnap.initDisplayMode(VideoControl.USE_DIRECT_VIDEO, this);
            try {
                vcSnap.setDisplayLocation(0, 0);
                vcSnap.setDisplaySize(120, 90);
                vcSnap.setVisible(true);
            } catch (Throwable e) { }

            VolumeControl vl = (VolumeControl) temp.getControl("VolumeControl");
            if (vl != null) {
                try { vl.setMute(true); } catch (Throwable eM) {
                    try { vl.setLevel(0); } catch (Throwable eL) { }
                }
            }

            temp.prefetch();

            long duration = temp.getDuration();
            long half = (duration > 0) ? (duration / 2) : 4000000L;

            long[] positions = new long[] {
                0L,
                1000000L,
                2000000L,
                3000000L,
                half
            };

            for (int i = 0; i < positions.length; i++) {
                if (state == PLAY || !alive) break;
                try {
                    if (i > 0) {
                        try { temp.stop(); } catch (Throwable eSt) { }
                        try { temp.setMediaTime(positions[i]); } catch (Throwable eMt) { }
                    }

                    temp.start();
                    try { Thread.sleep(900); } catch (InterruptedException eSl) { }

                    byte[] data = vcSnap.getSnapshot(null);
                    if (data != null && data.length > 100) {
                        Image image = Image.createImage(data, 0, data.length);
                        if (image != null) {
                            return image;
                        }
                    }
                } catch (Throwable e) { }
            }
        } catch (Throwable e) {
        } finally {
            if (temp != null) {
                try { temp.stop(); } catch (Throwable eSt2) { }
                try { temp.close(); } catch (Throwable eCl) { }
            }
        }
        return null;
    }

    private Image resizeThumb(Image source, int width, int height) {
        try {
            int sw = source.getWidth();
            int sh = source.getHeight();
            if (sw <= 0 || sh <= 0 || width <= 0 || height <= 0) return source;

            int dw = width;
            int dh = sh * width / sw;
            if (dh > height) {
                dh = height;
                dw = sw * height / sh;
            }
            if (dw < 1) dw = 1;
            if (dh < 1) dh = 1;

            int[] original = new int[sw * sh];
            int[] result = new int[dw * dh];
            source.getRGB(original, 0, sw, 0, 0, sw, sh);

            for (int y = 0; y < dh; y++) {
                int sy = y * sh / dh;
                for (int x = 0; x < dw; x++) {
                    int sx = x * sw / dw;
                    result[y * dw + x] = original[sy * sw + sx];
                }
            }
            return Image.createRGBImage(result, dw, dh, false);
        } catch (Throwable e) {
            return source;
        }
    }

    private void makeThumb(Vid v) {
        Image image = getThumbnail(v.path);
        if (image != null) {
            int tw = Math.max(24, w - 16);
            int th = 80;
            Image small = resizeThumb(image, tw, th);
            v.thumb = (small != null) ? small : image;
            thumbQ.addElement(v);
            while (thumbQ.size() > 16) {
                Vid o = (Vid) thumbQ.elementAt(0);
                thumbQ.removeElementAt(0);
                o.thumb = null;
                if (o.stage == 2) o.stage = 1;
            }
        }
    }

    // ---------- ijro ----------
    private int vh() {
        return full ? h : Math.max(48, w * 9 / 16);
    }

    private void play(Vid v) {
        if (v == null) return;
        seekDir = 0;
        lastLeftTap = 0L;
        lastRightTap = 0L;
        stopPlayer();
        cur = v;
        state = PLAY;
        full = false;
        recFocus = false;
        clearVideo = true;
        status = "Yuklanmoqda...";
        curSec = 0;
        totSec = v.dur >= 0 ? v.dur : -1;
        rsel = 0;
        rscroll = 0;
        buildRecs();
        starts++;
        try {
            new Thread(new Starter(this, v, starts)).start();
        } catch (Throwable e) {
            status = "Ijro xatosi";
        }
        repaint();
    }

    void startPlay(Vid v, int token) {
        synchronized (lock) {
            if (token != starts || !alive || state != PLAY) return;
            Player p = null;
            try {
                String lower = v.path != null ? v.path.toLowerCase() : "";
                if (lower.endsWith(".3gp") || lower.endsWith(".3gpp")) {
                    try {
                        p = Manager.createPlayer(v.path, "video/3gpp");
                    } catch (Throwable eMime) {
                        p = Manager.createPlayer(v.path);
                    }
                } else {
                    p = Manager.createPlayer(v.path);
                }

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
                if (c != null) {
                    c.setVisible(true);
                    try { c.setDisplayFullScreen(full); } catch (Throwable eFs) { }
                }
                applyVolumeToPlayer();
                p.start();
                applyVolumeToPlayer();

                playing = true;
                status = null;
                clearVideo = false;
                long d = p.getDuration();
                if (d > 0) {
                    totSec = d / 1000000L;
                    v.dur = totSec;
                }
            } catch (Throwable e) {
                status = "Ushbu video formatini telefon ocholmadi.";
                playing = false;
                if (p != null && p != player) {
                    try { p.close(); } catch (Throwable e2) { }
                }
            }
        }
        if (alive) repaint();
    }

    private void applyVolumeToPlayer() {
        VolumeControl vl = vol;
        if (vl == null) {
            Player p = player;
            if (p != null) {
                try { vl = (VolumeControl) p.getControl("VolumeControl"); } catch (Throwable e) { }
                if (vl != null) vol = vl;
            }
        }
        if (vl == null) return;
        try { vl.setMute(false); } catch (Throwable eM) { }
        try { vl.setLevel(volLevel); } catch (Throwable eL) { }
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
            if (full) {
                dw = aw;
                dh = ah;
            } else if (sw > 0 && sh > 0) {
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
        if (p != player || event == null) return;
        if ("started".equals(event)) {
            playing = true;
            applyVolumeToPlayer();
        } else if ("endOfMedia".equals(event)) {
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
        lastLeftTap = 0L;
        lastRightTap = 0L;
        starts++;
        stopPlayer();
        full = false;
        recFocus = false;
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
                applyVolumeToPlayer();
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
            mt = mt + (long) sec * 1000000L;
            if (mt < 0L) mt = 0L;
            long d = p.getDuration();
            if (d > 0L && mt > d - 500000L) mt = d - 500000L;
            p.setMediaTime(mt);
            curSec = mt / 1000000L;
            if (msg) {
                if (Math.abs(sec) >= 60) {
                    int mins = sec / 60;
                    say((mins > 0 ? "+" : "") + mins + " daqiqa");
                } else {
                    say((sec > 0 ? "+" : "") + sec + " s");
                }
            }
        } catch (Throwable e) {
            if (msg) say("O'tkazib bo'lmadi");
        }
    }

    private void triggerSeekTap(boolean isLeftSide) {
        long now = System.currentTimeMillis();
        int dir;
        if (full) {
            dir = LEFT_IS_FORWARD ? (isLeftSide ? 1 : -1) : (isLeftSide ? -1 : 1);
        } else {
            dir = isLeftSide ? -1 : 1;
        }

        boolean isDouble;
        if (isLeftSide) {
            isDouble = (now - lastLeftTap < DOUBLE_TAP_MS);
            lastLeftTap = isDouble ? 0L : now;
        } else {
            isDouble = (now - lastRightTap < DOUBLE_TAP_MS);
            lastRightTap = isDouble ? 0L : now;
        }

        int delta = isDouble ? (dir * DOUBLE_SEEK_SEC) : (dir * SINGLE_SEEK_SEC);
        seekDir = dir;
        seekTick = 0;
        seek(delta, true);
    }

    private void toggleFull() {
        full = !full;
        clearVideo = true;
        applyLayout();
        say(full ? "Landscape" : "Portrait");
        repaint();
    }

    private void volume(int d) {
        volLevel += d;
        if (volLevel < 0) volLevel = 0;
        if (volLevel > 100) volLevel = 100;
        applyVolumeToPlayer();
        say("Ovoz: " + volLevel + "%");
    }

    private String firstWord(String s) {
        if (s == null) return "";
        int i = s.indexOf(' ');
        return i < 0 ? s : s.substring(0, i);
    }

    private boolean inRecs(Vid target) {
        for (int i = 0; i < recs.size(); i++) {
            if (recs.elementAt(i) == target) return true;
        }
        return false;
    }

    private void buildRecs() {
        recs = new Vector();
        if (cur == null) return;
        String w0 = normSearch(firstWord(cur.title));
        synchronized (vids) {
            for (int i = 0; i < vids.size(); i++) {
                Vid v = (Vid) vids.elementAt(i);
                if (v == cur) continue;
                if (w0.length() > 0 && normSearch(v.title).indexOf(w0) >= 0) {
                    recs.addElement(v);
                }
            }
            for (int i = 0; i < vids.size(); i++) {
                Vid v = (Vid) vids.elementAt(i);
                if (v == cur) continue;
                if (!inRecs(v)) recs.addElement(v);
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
        else if (state == SEARCH) paintSearch(g);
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

    private int cardH() { return 88 + fT.getHeight() + 6; }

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
        int top = 28;
        int bot = h - 22;

        drawLogo(g, 8, 5, 24, 17);
        g.setFont(fHead);
        g.setColor(0xFFFFFF);
        g.drawString("YouTube", 38, (top - fHead.getHeight()) / 2, Graphics.TOP | Graphics.LEFT);
        g.drawArc(w - 26, 7, 11, 11, 0, 360);
        g.drawLine(w - 17, 16, w - 12, 21);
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
            else if (denied) msg = "Fayllarga ruxsat bering (Да). OK - qayta qidirish.";
            else if (err != null) msg = err;
            else msg = "Video topilmadi. OK - qayta qidirish.";
            String[] ls = wrap(msg, fM, w - 20, 6);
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

    private void paintSearch(Graphics g) {
        int top = 28;
        int bot = h - 22;

        drawLogo(g, 8, 5, 24, 17);
        g.setFont(fHead);
        g.setColor(0xFFFFFF);
        String hdr = searchQuery.length() > 0 ? searchQuery : "Qidiruv";
        String[] hl = wrap(hdr, fHead, w - 48, 1);
        g.drawString(hl[0], 38, (top - fHead.getHeight()) / 2, Graphics.TOP | Graphics.LEFT);
        g.setColor(0x2A2A2A);
        g.drawLine(0, top - 1, w, top - 1);

        int n = searchHits.size();
        g.setClip(0, top, w, Math.max(0, bot - top));
        if (n == 0) {
            g.setFont(fM);
            g.setColor(0xAAAAAA);
            g.drawString("Mos video topilmadi", w / 2, top + 24, Graphics.TOP | Graphics.HCENTER);
        } else {
            int rh = 34;
            for (int i = 0; i < n; i++) {
                int ry = top - sscroll + i * rh;
                if (ry + rh < top || ry > bot) continue;
                drawRow(g, (Vid) searchHits.elementAt(i), i == ssel, ry, rh);
            }
        }
        g.setClip(0, 0, w, h);

        drawSoftBar(g, n > 0 ? "Ochish" : "Yozish", "Orqaga");
        drawToast(g);
    }

    private void drawCard(Graphics g, Vid v, boolean on, int y) {
        int ch = cardH();
        int cx = 3;
        int cw = w - 6;
        if (on) {
            g.setColor(0x252525);
            g.fillRoundRect(cx, y, cw, ch - 2, 8, 8);
            g.setColor(0x3EA6FF);
            g.drawRoundRect(cx, y, cw, ch - 2, 8, 8);
        }
        int tx = 8;
        int tw = w - 16;
        int ty = y + 4;
        int th = 80;
        Image im = v.thumb;
        if (im != null) {
            g.setColor(0x000000);
            g.fillRect(tx, ty, tw, th);
            g.drawImage(im, tx + (tw - im.getWidth()) / 2, ty + (th - im.getHeight()) / 2, Graphics.TOP | Graphics.LEFT);
        } else {
            g.setColor(0x181818);
            g.fillRect(tx, ty, tw, th);
            int px = tx + tw / 2;
            int py = ty + th / 2;
            g.setColor(0xFF0033);
            g.fillRoundRect(px - 18, py - 12, 36, 24, 8, 8);
            g.setColor(0xFFFFFF);
            g.fillTriangle(px - 5, py - 6, px - 5, py + 6, px + 6, py);
        }

        String bt = badgeText(v);
        g.setFont(fM);
        if (bt != null) {
            int bw = fM.stringWidth(bt) + 8;
            int bh = fM.getHeight();
            g.setColor(0x000000);
            g.fillRoundRect(tx + tw - bw - 3, ty + th - bh - 3, bw, bh, 5, 5);
            g.setColor(0xFFFFFF);
            g.drawString(bt, tx + tw - bw + 1, ty + th - bh - 3, Graphics.TOP | Graphics.LEFT);
        }

        String[] ls = wrap(v.title != null ? v.title : "", fT, tw - 4, 1);
        int yy = ty + th + 3;
        g.setFont(fT);
        g.setColor(0xFFFFFF);
        g.drawString(ls[0], tx + 2, yy, Graphics.TOP | Graphics.LEFT);
    }

    private int listTop() {
        return vh() + 3 + fM.getHeight() + fT.getHeight() + 2;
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

        int y = vh + 3;
        g.setFont(fM);
        g.setColor(0xAAAAAA);
        g.drawString(fmtTime(curSec) + " / " + (totSec >= 0 ? fmtTime(totSec) : "--:--"), 6, y, Graphics.TOP | Graphics.LEFT);
        if (!playing && status == null) {
            g.setColor(0xFFFFFF);
            g.drawString("Pauza", w - 6, y, Graphics.TOP | Graphics.RIGHT);
        }
        y += fM.getHeight();
        String[] tl = wrap(cur != null && cur.title != null ? cur.title : "", fT, w - 16, 1);
        g.setFont(fT);
        g.setColor(0xFFFFFF);
        g.drawString(tl[0], 6, y, Graphics.TOP | Graphics.LEFT);

        int top = listTop();
        int bot = h - 22;
        int avail = Math.max(24, bot - top);
        int rh = Math.max(22, avail / 4);
        g.setClip(0, top, w, Math.max(0, bot - top));
        for (int i = 0; i < recs.size(); i++) {
            int ry = top - rscroll + i * rh;
            if (ry + rh < top || ry > bot) continue;
            drawRow(g, (Vid) recs.elementAt(i), recFocus && i == rsel, ry, rh);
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
            g.fillRoundRect(cx, y, cw, rh - 2, 6, 6);
            g.setColor(0x3EA6FF);
            g.drawRoundRect(cx, y, cw, rh - 2, 6, 6);
        }
        int tx = 6;
        int ty = y + 3;
        int th = Math.max(14, rh - 7);
        int tw = th * 16 / 9;
        if (v.thumb != null) {
            g.setColor(0x000000);
            g.fillRect(tx, ty, tw, th);
            g.drawImage(v.thumb, tx + (tw - v.thumb.getWidth()) / 2, ty + (th - v.thumb.getHeight()) / 2, Graphics.TOP | Graphics.LEFT);
        } else {
            g.setColor(0x202020);
            g.fillRect(tx, ty, tw, th);
            g.setColor(0xFFFFFF);
            g.fillTriangle(tx + tw / 2 - 3, ty + th / 2 - 4, tx + tw / 2 - 3, ty + th / 2 + 4, tx + tw / 2 + 4, ty + th / 2);
        }

        int nx = tx + tw + 5;
        String durStr = (v.dur >= 0) ? fmtTime(v.dur) : "";
        int durW = durStr.length() > 0 ? fM.stringWidth(durStr) + 6 : 0;
        String[] ls = wrap(v.title != null ? v.title : "", fT, Math.max(10, w - nx - durW - 6), 1);
        int tyText = y + (rh - fT.getHeight()) / 2;
        g.setFont(fT);
        g.setColor(0xFFFFFF);
        g.drawString(ls[0], nx, tyText, Graphics.TOP | Graphics.LEFT);

        if (durStr.length() > 0) {
            g.setFont(fM);
            g.setColor(0xAAAAAA);
            g.drawString(durStr, w - 6, tyText, Graphics.TOP | Graphics.RIGHT);
        }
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
        if (state == PLAY && (k == KEY_NUM1 || k == KEY_NUM3 || k == KEY_NUM7 || k == KEY_NUM9 || k == -10 || k == -11 || k == -36 || k == -37)) {
            handleKey(k);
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
        int viewH = Math.max(1, h - 22 - 28);
        int yt = sel * ch;
        if (yt < scroll) scroll = yt;
        if (yt + ch > scroll + viewH) scroll = yt + ch - viewH;
        if (scroll < 0) scroll = 0;
    }

    private void ensureRecVisible() {
        int top = listTop();
        int bot = h - 22;
        int avail = Math.max(24, bot - top);
        int rh = Math.max(22, avail / 4);
        int yt = rsel * rh;
        if (yt < rscroll) rscroll = yt;
        if (yt + rh > rscroll + avail) rscroll = yt + rh - avail;
        if (rscroll < 0) rscroll = 0;
    }

    private void ensureSearchVisible() {
        int rh = 34;
        int viewH = Math.max(1, h - 22 - 28);
        int yt = ssel * rh;
        if (yt < sscroll) sscroll = yt;
        if (yt + rh > sscroll + viewH) sscroll = yt + rh - viewH;
        if (sscroll < 0) sscroll = 0;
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
        if (state == SEARCH) {
            handleSearchKey(k, ga);
            return;
        }

        boolean up = (k == -1 || ga == UP || k == KEY_NUM2);
        boolean down = (k == -2 || ga == DOWN || k == KEY_NUM8);
        boolean ok = (k == -5 || k == -6 || ga == FIRE || k == KEY_NUM5);
        boolean searchKey = (k == -7);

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
        } else if (searchKey) {
            midlet.openSearch(searchQuery);
        }
    }

    private void handleSearchKey(int k, int ga) {
        boolean up = (k == -1 || ga == UP || k == KEY_NUM2);
        boolean down = (k == -2 || ga == DOWN || k == KEY_NUM8);
        boolean ok = (k == -5 || k == -6 || ga == FIRE || k == KEY_NUM5);
        boolean back = (k == -7);

        int n = searchHits.size();
        if (up && n > 0) {
            ssel = (ssel + n - 1) % n;
            ensureSearchVisible();
            repaint();
        } else if (down && n > 0) {
            ssel = (ssel + 1) % n;
            ensureSearchVisible();
            repaint();
        } else if (ok) {
            if (n > 0 && ssel >= 0 && ssel < n) {
                play((Vid) searchHits.elementAt(ssel));
            } else {
                midlet.openSearch(searchQuery);
            }
        } else if (back) {
            state = HOME;
            repaint();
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
        if (k == KEY_NUM7) {
            volume(-5);
            return;
        }
        if (k == KEY_NUM9) {
            volume(5);
            return;
        }
        if (k == KEY_NUM1 || k == -11 || k == -37) {
            volume(-10);
            return;
        }
        if (k == KEY_NUM3 || k == -10 || k == -36) {
            volume(10);
            return;
        }
        boolean left = (k == -3 || ga == LEFT || k == KEY_NUM4);
        boolean right = (k == -4 || ga == RIGHT || k == KEY_NUM6);
        if (left) {
            triggerSeekTap(true);
            return;
        }
        if (right) {
            triggerSeekTap(false);
            return;
        }
        if (k == -5 || ga == FIRE || k == KEY_NUM5) {
            if (!full && recFocus && recs.size() > 0 && rsel >= 0 && rsel < recs.size()) {
                play((Vid) recs.elementAt(rsel));
            } else {
                togglePause();
            }
            return;
        }
        if (full) return;
        int n = recs.size();
        if (n == 0) return;
        if (k == -1 || ga == UP || k == KEY_NUM2) {
            if (!recFocus) {
                recFocus = true;
                rsel = 0;
            } else {
                rsel = (rsel + n - 1) % n;
            }
            ensureRecVisible();
            repaint();
        } else if (k == -2 || ga == DOWN || k == KEY_NUM8) {
            if (!recFocus) {
                recFocus = true;
                rsel = 0;
            } else {
                rsel = (rsel + 1) % n;
            }
            ensureRecVisible();
            repaint();
        }
    }
}