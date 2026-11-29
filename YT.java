import javax.microedition.lcdui.*;
import javax.microedition.midlet.MIDlet;

public class YT extends MIDlet {
    private Splash sp;

    protected void startApp() {
        if (sp == null) sp = new Splash();
        Display.getDisplay(this).setCurrent(sp);
    }
    protected void pauseApp() { }
    protected void destroyApp(boolean u) {
        if (sp != null) sp.stop();
    }
}

class Splash extends Canvas implements Runnable {
    private int t = 0;
    private boolean alive = true;
    private String info = "Istalgan tugmani bosing";

    Splash() {
        setFullScreenMode(true);
        new Thread(this).start();
    }

    void stop() { alive = false; }

    public void run() {
        while (alive) {
            try { Thread.sleep(50); } catch (InterruptedException e) { }
            if (t < 400) t++;
            repaint();
        }
    }

    protected void keyPressed(int k) {
        String n = "";
        try { n = getKeyName(k); } catch (Exception e) { }
        info = "Kod: " + k + " " + n;
        repaint();
    }

    protected void paint(Graphics g) {
        int w = getWidth(), h = getHeight();
        g.setClip(0, 0, w, h);
        g.setColor(0x0F0F0F);
        g.fillRect(0, 0, w, h);

        int sc = t < 12 ? t * 100 / 12 : 100;
        int lw = 64 * sc / 100, lh = 45 * sc / 100;
        int p = t < 20 ? 0 : (t >= 40 ? 100 : (t - 20) * 5);

        Font f = Font.getFont(Font.FACE_SYSTEM, Font.STYLE_BOLD, Font.SIZE_LARGE);
        int tw = f.stringWidth("YouTube");
        int x0 = (w - 64) / 2;
        int x1 = (w - (64 + 6 + tw)) / 2;
        int baseX = x0 - (x0 - x1) * p / 100;
        int lx = baseX + (64 - lw) / 2;
        int ly = (h - 45) / 2 + (45 - lh) / 2;

        if (lw > 2 && lh > 2) {
            g.setColor(0xFF0033);
            g.fillRoundRect(lx, ly, lw, lh, 13 * sc / 100, 13 * sc / 100);
            int cx = lx + lw / 2, cy = ly + lh / 2;
            int a = 10 * sc / 100, b = 17 * sc / 100;
            g.setColor(0xFFFFFF);
            g.fillTriangle(cx - b / 3, cy - a, cx - b / 3, cy + a, cx + b * 2 / 3, cy);
        }
        if (p > 0) {
            int tx = baseX + 64 + 6;
            g.setClip(tx, 0, (tw + 2) * p / 100, h);
            g.setFont(f);
            g.setColor(0xFFFFFF);
            g.drawString("YouTube", tx, (h - f.getHeight()) / 2, Graphics.TOP | Graphics.LEFT);
            g.setClip(0, 0, w, h);
        }
        if (t > 50) {
            g.setFont(Font.getFont(Font.FACE_SYSTEM, Font.STYLE_PLAIN, Font.SIZE_SMALL));
            g.setColor(0xAAAAAA);
            g.drawString(info, w / 2, h - 6, Graphics.BOTTOM | Graphics.HCENTER);
        }
    }
}