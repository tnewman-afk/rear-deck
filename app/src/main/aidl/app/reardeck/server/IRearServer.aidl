package app.reardeck.server;

import app.reardeck.server.IRearListener;
import android.app.PendingIntent;
import android.view.MotionEvent;
import android.view.Surface;

/** Runs as the shell user through Shizuku. Never exported to other apps. */
interface IRearServer {
    void destroy() = 16777114;

    /** What the rear screen and the stage are showing right now. */
    Bundle state(boolean includeAssistant) = 1;
    void setListener(IRearListener listener, IBinder owner) = 2;

    /** Which edges of the rear panel to report swipes from. */
    oneway void setEdges(boolean bottom, boolean right, boolean top) = 3;
    /** Brings Rear Deck's own see-through activity to the front of the rear display. */
    int showRear() = 4;
    /** Returns the given window settings (key "params") with HyperOS's double-tap-to-sleep opted out. */
    Bundle keepDoubleTaps(in Bundle window) = 5;

    /**
     * The stage is a private display that rear apps run on; its pixels go to [surface]. [chat] asks for
     * the one that is only for ChatGPT. Whichever is not showing keeps its apps, and its size.
     */
    int openStage(in Surface surface, int width, int height, int dpi, boolean keepWhenLocked, boolean chat) = 10;
    void setStageSurface(in Surface surface) = 11;
    void resizeStage(int width, int height, int dpi) = 12;
    void closeStage() = 13;

    /** Each returns 0 on success, or one of RearServer.ERR_*. */
    /** [allowLocked] is only passed once the Rear PIN, or the user's settings, permit this app. */
    int launchOnStage(String component, boolean allowLocked) = 20;
    int sendOnStage(in PendingIntent intent, boolean allowLocked) = 21;
    /** Waits for the last launch to arrive on the stage, fetching it from the front if it went there. */
    boolean arrived(String pkg, int timeoutMs) = 30;
    int launchNative(String component) = 22;
    int sendNative(in PendingIntent intent) = 23;
    int stageToFront() = 24;
    int rearToFront() = 25;
    int closeStageApp() = 26;
    int goRearHome() = 27;
    int launchOnFront(String component) = 28;
    int sendOnFront(in PendingIntent intent) = 29;

    /** Rear Deck's own screen for ChatGPT. Actions are listed in ChatBridge.perform. */
    void chatOpen(boolean open) = 60;
    void chatAct(String action, String arg) = 61;
    /** A fresh conversation on the stage. */
    int chatNew() = 62;
    /** Whether text fields on the stage bring up the keyboard. */
    void stageKeyboard(boolean on) = 63;

    oneway void injectTouch(in MotionEvent event) = 40;
    oneway void injectKey(int keyCode, boolean onStage) = 41;
    void wake(int displayId) = 42;
    void holdAwake(boolean rear, boolean stage, IBinder owner) = 43;

    /** One-tap setup for this app only: notification access, overlay, background running. */
    Bundle setUp() = 50;
    /** Whether HyperOS's battery saver is set to "No restrictions" for Rear Deck. */
    boolean batteryUnrestricted() = 51;
}
