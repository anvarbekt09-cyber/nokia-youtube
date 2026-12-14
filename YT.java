
import java.util.Enumeration;
import java.util.Vector;

import javax.microedition.midlet.*;
import javax.microedition.lcdui.*;
import javax.microedition.io.*;
import javax.microedition.io.file.*;

import javax.microedition.media.*;
import javax.microedition.media.control.*;

public class YT extends MIDlet {

    static Display display;

    VideoList list;
    PlayerScreen screen;

    public void startApp() {
        display = Display.getDisplay(this);

        if (list == null) {
            list = new VideoList(this);
        }

        display.setCurrent(list);
        list.scan();
    }

    public void pauseApp() {
        if (screen != null) {
            screen.pauseForApp();
        }
    }

    public void destroyApp(boolean unconditional) {
        if (screen != null) {
            screen.stop();
        }
    }

    void playVideo(String path) {
        screen = new PlayerScreen(this, path);
        display.setCurrent(screen);
        screen.start();
    }

    void backToList() {
        if (screen != null) {
            screen.stop();
            screen = null;
        }

        display.setCurrent(list);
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

            if (!fc.exists() || !fc.isDirectory()) {
                return;
            }

            Enumeration en = fc.list();

            while (en.hasMoreElements()) {
                String name = (String) en.nextElement();

                if (name == null) continue;

                String fullPath = path + name;

                if (name.endsWith("/")) {
                    scanFolder(fullPath, depth + 1);
                } else if (isVideo(name)) {
                    files.addElement(fullPath);
                    append(name, null);
                }
            }

        } catch (Exception e) {
            // Ruxsat berilmagan papkalar o'tkazib yuboriladi.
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
            int index = getSelectedIndex();

            if (index >= 0 && index < files.size()) {
                app.playVideo(
                    (String) files.elementAt(index)
                );
            }
        }
    }
}

class PlayerScreen extends Canvas
        implements CommandListener, PlayerListener {

    YT app;
    String path;

    Player player;
    VideoControl video;
    VolumeControl volume;

    boolean paused = false;
    boolean fullScreen = false;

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
            message = "Video ochilmoqda...";
            repaint();

            player = Manager.createPlayer(path);
            player.addPlayerListener(this);

            player.realize();

            // Video boshqaruvi
            video = (VideoControl)
                player.getControl("VideoControl");

            // Ovoz boshqaruvi
            volume = (VolumeControl)
                player.getControl("VolumeControl");

            if (volume != null) {
                volume.setMute(false);
                volume.setLevel(100);
            }

            player.prefetch();

            if (video != null) {
                video.initDisplayMode(
                    VideoControl.USE_DIRECT_VIDEO,
                    this
                );

                try {
                    video.setDisplayLocation(0, 0);
                    video.setDisplaySize(
                        getWidth(),
                        getHeight()
                    );
                    video.setVisible(true);
                } catch (Exception e) {
                    // Ayrim telefonlarda o'lcham boshqacha ishlaydi.
                }
            }

            player.start();

            paused = false;
            message = "Ijro etilmoqda";

        } catch (Exception e) {
            message = "Video yoki audio ochilmadi";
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
                player.removePlayerListener(this);
                player.close();
            }
        } catch (Exception e) {}

        player = null;
        video = null;
        volume = null;
        paused = false;
    }

    void stop() {
        closePlayer();
    }

    void pauseForApp() {
        try {
            if (player != null && !paused) {
                player.stop();
                paused = true;
            }
        } catch (Exception e) {}
    }

    protected void paint(Graphics g) {
        g.setColor(0x000000);
        g.fillRect(0, 0, getWidth(), getHeight());

        if (player == null) {
            g.setColor(0xFFFFFF);

            g.drawString(
                message,
                getWidth() / 2,
                getHeight() / 2,
                Graphics.HCENTER | Graphics.TOP
            );
        }
    }

    protected void keyPressed(int keyCode) {

        int action = getGameAction(keyCode);

        if (keyCode == KEY_POUND) {
            toggleScreenMode();
            return;
        }

        if (action == LEFT) {
            seek(-10000000L);

        } else if (action == RIGHT) {
            seek(10000000L);

        } else if (action == UP) {
            changeVolume(10);

        } else if (action == DOWN) {
            changeVolume(-10);

        } else if (action == FIRE || keyCode == KEY_NUM0) {
            togglePause();
        }
    }

    // # tugmasi: oddiy va to'liq ekran rejimi
    void toggleScreenMode() {
        try {
            if (video == null) return;

            fullScreen = !fullScreen;

            video.setDisplayFullScreen(fullScreen);

            if (!fullScreen) {
                video.setDisplayLocation(0, 0);
                video.setDisplaySize(
                    getWidth(),
                    getHeight()
                );
            }

            repaint();

        } catch (Exception e) {
            message = "Ekran rejimi ishlamadi";
            repaint();
        }
    }

    void seek(long amount) {
        try {
            if (player == null) return;

            long current = player.getMediaTime();
            long target = current + amount;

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

        } catch (Exception e) {
            message = "Pauza xatosi";
            repaint();
        }
    }

    void changeVolume(int amount) {
        try {
            if (volume == null) return;

            volume.setMute(false);

            int level = volume.getLevel() + amount;

            if (level > 100) level = 100;
            if (level < 0) level = 0;

            volume.setLevel(level);

        } catch (Exception e) {}
    }

    public void playerUpdate(
        Player p,
        String event,
        Object data
    ) {
        if (event.equals(PlayerListener.END_OF_MEDIA)) {
            paused = true;
            message = "Video tugadi";
            repaint();
        }
    }

    public void commandAction(Command c, Displayable d) {

        if (c == back) {
            app.backToList();

        } else if (c == pause) {
            togglePause();
        }
    }
}
