
import java.util.Enumeration;
import java.util.Vector;

import javax.microedition.midlet.*;
import javax.microedition.lcdui.*;
import javax.microedition.io.*;
import javax.microedition.io.file.*;

public class YT extends MIDlet {

    static Display display;
    VideoList list;
    PlayerScreen screen;

    public void startApp() {
        display = Display.getDisplay(this);
        list = new VideoList(this);
        display.setCurrent(list);
        list.scan();
    }

    public void pauseApp() {}

    public void destroyApp(boolean b) {
        if (screen != null) screen.stop();
    }

    void playVideo(String path) {
        screen = new PlayerScreen(this, path);
        display.setCurrent(screen);
        screen.start();
    }
}

class VideoList extends List implements CommandListener {

    YT app;
    Vector files = new Vector();

    Command open = new Command("Ochish", Command.OK, 1);
    Command refresh = new Command("Yangilash", Command.SCREEN, 2);
    Command exit = new Command("Chiqish", Command.EXIT, 3);

    VideoList(YT a) {
        super("YouTube Offline", List.IMPLICIT);

        app = a;

        addCommand(open);
        addCommand(refresh);
        addCommand(exit);

        setCommandListener(this);
    }

    void scan() {
        deleteAll();
        files.removeAllElements();

        try {
            Enumeration roots = FileSystemRegistry.listRoots();

            while (roots.hasMoreElements()) {
                String root = (String) roots.nextElement();
                scanFolder("file:///" + root, 0);
            }

        } catch (Exception e) {
            append("Xotira xatosi", null);
        }

        if (files.size() == 0) {
            append("Video topilmadi", null);
        }
    }

    void scanFolder(String path, int depth) {

        if (depth > 5) return;

        FileConnection fc = null;

        try {
            fc = (FileConnection) Connector.open(path);

            if (!fc.exists() || !fc.isDirectory()) return;

            Enumeration en = fc.list();

            while (en.hasMoreElements()) {

                String name = (String) en.nextElement();
                String full = path + name;

                if (name.endsWith("/")) {
                    scanFolder(full, depth + 1);
                } else if (isVideo(name)) {

                    files.addElement(full);
                    append(name, null);
                }
            }

        } catch (Exception e) {

        } finally {

            try {
                if (fc != null) fc.close();
            } catch (Exception e) {}
        }
    }

    boolean isVideo(String name) {

        String s = name.toLowerCase();

        return s.endsWith(".3gp") ||
               s.endsWith(".3gpp") ||
               s.endsWith(".mp4") ||
               s.endsWith(".3g2");
    }

    public void commandAction(Command c, Displayable d) {

        if (c == exit) {
            app.destroyApp(true);
            app.notifyDestroyed();

        } else if (c == refresh) {
            scan();

        } else if (c == open) {

            int i = getSelectedIndex();

            if (i >= 0 && i < files.size()) {
                app.playVideo((String) files.elementAt(i));
            }
        }
    }
}

import javax.microedition.media.*;
import javax.microedition.media.control.*;

class PlayerScreen extends Canvas implements CommandListener {

    YT app;
    String path;

    Player player;
    VideoControl video;
    VolumeControl volume;

    boolean paused = false;
    String message = "Video yuklanmoqda...";

    Command back = new Command("Orqaga", Command.BACK, 1);
    Command pause = new Command("Pauza", Command.OK, 2);

    PlayerScreen(YT a, String p) {

        app = a;
        path = p;

        addCommand(back);
        addCommand(pause);

        setCommandListener(this);
        setFullScreenMode(true);
    }

    void start() {

        try {

            player = Manager.createPlayer(path);
            player.realize();

            video = (VideoControl)
                player.getControl("VideoControl");

            if (video != null) {

                video.initDisplayMode(
                    VideoControl.USE_DIRECT_VIDEO,
                    this
                );
            }

            volume = (VolumeControl)
                player.getControl("VolumeControl");

            player.prefetch();

            if (video != null) {

                try {
                    video.setDisplaySize(
                        getWidth(),
                        getHeight()
                    );

                    video.setDisplayLocation(0, 0);
                    video.setVisible(true);

                } catch (Exception e) {}
            }

            player.start();

            message = "Ijro etilmoqda";

        } catch (Exception e) {

            message = "Video ochilmadi";

            closePlayer();
        }

        repaint();
    }

    void closePlayer() {

        try {
            if (video != null) {
                video.setVisible(false);
            }
        } catch (Exception e) {}

        try {
            if (player != null) {
                player.close();
            }
        } catch (Exception e) {}

        player = null;
        video = null;
        volume = null;
    }

    void stop() {
        closePlayer();
    }

    protected void paint(Graphics g) {

        g.setColor(0x000000);

        g.fillRect(
            0, 0,
            getWidth(),
            getHeight()
        );

        g.setColor(0xFFFFFF);

        if (player == null) {

            g.drawString(
                message,
                getWidth() / 2,
                getHeight() / 2,
                Graphics.HCENTER | Graphics.TOP
            );
        }
    }

    protected void keyPressed(int key) {

        int action = getGameAction(key);

        if (action == LEFT) {

            seek(-10000000L);

        } else if (action == RIGHT) {

            seek(10000000L);

        } else if (action == UP) {

            changeVolume(10);

        } else if (action == DOWN) {

            changeVolume(-10);

        } else if (action == FIRE || key == KEY_NUM0) {

            togglePause();
        }
    }

    void seek(long amount) {

        try {

            if (player == null) return;

            long now = player.getMediaTime();

            long target = now + amount;

            if (target < 0) target = 0;

            player.setMediaTime(target);

        } catch (Exception e) {}
    }

    void togglePause() {

        try {

            if (player == null) return;

            if (paused) {

                player.start();
                paused = false;
                message = "Ijro etilmoqda";

            } else {

                player.stop();
                paused = true;
                message = "Pauza";
            }

            repaint();

        } catch (Exception e) {}
    }

    void changeVolume(int amount) {

        try {

            if (volume == null) return;

            int v = volume.getLevel() + amount;

            if (v > 100) v = 100;
            if (v < 0) v = 0;

            volume.setLevel(v);

        } catch (Exception e) {}
    }

    public void commandAction(Command c, Displayable d) {

        if (c == back) {

            stop();
            YT.display.setCurrent(app.list);

        } else if (c == pause) {

            togglePause();
        }
    }
}

