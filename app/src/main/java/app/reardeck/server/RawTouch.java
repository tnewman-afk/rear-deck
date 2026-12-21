package app.reardeck.server;

import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Watches the rear touch panel for swipes that start at an edge.
 *
 * HyperOS does not let an app put a touch-catching window over the rear home, but the shell user may
 * read the panel itself. Nothing is taken away from Xiaomi's side: it sees every touch as before, so
 * only edges it leaves unused are worth listening to. Touches elsewhere are never passed on; they are
 * reported just as "something was touched", without a position.
 */
final class RawTouch {
    static final int EDGE_BOTTOM = 0;
    static final int EDGE_RIGHT = 1;
    static final int EDGE_TOP = 2;
    static final int ELSEWHERE = -1;

    interface Callback { void onTouch(int edge, int action, float x, float y, long time); }

    private static final String TAG = "RearDeckServer";
    // linux/input-event-codes.h
    private static final int EV_SYN = 0, EV_ABS = 3;
    private static final int ABS_MT_SLOT = 0x2f, ABS_MT_X = 0x35, ABS_MT_Y = 0x36, ABS_MT_ID = 0x39;
    /** struct input_event on a 64-bit kernel: 16 bytes of time, then type, code and value. */
    private static final int EVENT_BYTES = 24;

    private final Callback callback;
    private final float width, height, unit;
    private volatile boolean bottom, right, top;
    private volatile FileInputStream input;

    RawTouch(int width, int height, Callback callback) {
        this.width = width;
        this.height = height;
        this.unit = width / 976f; // Edge sizes are written for the 17 Pro Max's panel.
        this.callback = callback;
    }

    void listen(boolean bottom, boolean right, boolean top) {
        this.bottom = bottom;
        this.right = right;
        this.top = top;
    }

    void start(String geteventDump) {
        Panel panel = find(geteventDump);
        if (panel == null) { Log.e(TAG, "rear touch panel not found; edge swipes are off"); return; }
        Log.i(TAG, "watching " + panel.path);
        Thread t = new Thread(() -> read(panel), "rear-touch");
        t.setDaemon(true);
        t.start();
    }

    void stop() {
        FileInputStream in = input;
        input = null;
        if (in != null) try { in.close(); } catch (IOException ignored) { }
    }

    private static final class Panel { String path; float maxX, maxY; }

    /** The panel reports hundredths of a pixel, so its range identifies which screen it belongs to. */
    private Panel find(String dump) {
        for (String block : dump.split("add device ")) {
            Matcher path = Pattern.compile("(/dev/input/event\\d+)").matcher(block);
            Matcher x = Pattern.compile("0035\\s+:.*?max (\\d+)").matcher(block);
            Matcher y = Pattern.compile("0036\\s+:.*?max (\\d+)").matcher(block);
            if (!path.find() || !x.find() || !y.find()) continue;
            Panel p = new Panel();
            p.path = path.group(1);
            p.maxX = Float.parseFloat(x.group(1)) + 1;
            p.maxY = Float.parseFloat(y.group(1)) + 1;
            if (Math.abs(p.maxX / p.maxY - width / height) < 0.01f) return p;
        }
        return null;
    }

    private void read(Panel panel) {
        byte[] bytes = new byte[EVENT_BYTES * 64];
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        int slot = 0, edge = ELSEWHERE;
        float x = 0, y = 0;
        boolean down = false, reported = false, moved = false;
        try (FileInputStream in = new FileInputStream(panel.path)) {
            input = in;
            int filled = 0;
            while (input != null) {
                int n = in.read(bytes, filled, bytes.length - filled);
                if (n <= 0) break;
                filled += n;
                int at = 0;
                for (; at + EVENT_BYTES <= filled; at += EVENT_BYTES) {
                    int type = buffer.getShort(at + 16) & 0xffff, code = buffer.getShort(at + 18) & 0xffff, value = buffer.getInt(at + 20);
                    if (type == EV_ABS) {
                        if (code == ABS_MT_SLOT) slot = value;
                        else if (slot != 0) continue; // One finger is all a swipe needs.
                        else if (code == ABS_MT_X) { x = value * width / panel.maxX; moved = true; }
                        else if (code == ABS_MT_Y) { y = value * height / panel.maxY; moved = true; }
                        else if (code == ABS_MT_ID) down = value != -1;
                    } else if (type == EV_SYN && code == 0) {
                        long now = SystemClock.uptimeMillis();
                        if (down && !reported) {
                            reported = true;
                            edge = edgeAt(x, y);
                            if (edge != ELSEWHERE) callback.onTouch(edge, MotionEvent.ACTION_DOWN, x, y, now);
                        } else if (down && moved && edge != ELSEWHERE) {
                            callback.onTouch(edge, MotionEvent.ACTION_MOVE, x, y, now);
                        } else if (!down && reported) {
                            reported = false;
                            if (edge != ELSEWHERE) callback.onTouch(edge, MotionEvent.ACTION_UP, x, y, now);
                            else callback.onTouch(ELSEWHERE, MotionEvent.ACTION_UP, 0, 0, now);
                            edge = ELSEWHERE;
                        }
                        moved = false;
                    }
                }
                System.arraycopy(bytes, at, bytes, 0, filled - at);
                filled -= at;
            }
        } catch (IOException e) { if (input != null) Log.e(TAG, "lost the rear touch panel", e); }
    }

    private int edgeAt(float x, float y) {
        boolean clear = x > 296 * unit; // To the right of the lenses.
        if (bottom && clear && y > height - 40 * unit) return EDGE_BOTTOM;
        if (top && clear && y < 30 * unit) return EDGE_TOP;
        if (right && x > width - 40 * unit && y > 90 * unit && y < height - 90 * unit) return EDGE_RIGHT;
        return ELSEWHERE;
    }
}
