package app.reardeck.server;

import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.content.AttributionSource;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.os.Binder;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Parcel;
import android.os.PowerManager;
import android.os.Process;
import android.os.RemoteException;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Display;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.WindowManager;

import androidx.annotation.Keep;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * The privileged half of Rear Deck. Shizuku starts it as the shell user, so it can do what a normal
 * app cannot: own a trusted virtual display, move tasks between displays and inject touches.
 *
 * HyperOS refuses to start an app on the rear display unless its manifest declares
 * {@code miui.rear.policy}. Ordinary apps therefore run on the "stage", a virtual display sized to
 * the part of the rear panel beside the cameras, whose surface is drawn inside Rear Deck's window.
 * Apps that do declare the policy are started on the real rear display.
 */
@Keep
public final class RearServer extends IRearServer.Stub {
    private static final String TAG = "RearDeckServer";
    private static final String SELF = "app.reardeck";
    private static final String REAR_WINDOW = SELF + ".ui.RearActivity";
    private static final String REAR_HOME = "com.xiaomi.subscreencenter";
    private static final String REAR_HOME_ACTIVITY = REAR_HOME + "/.SubScreenLauncher";
    private static final int FRONT = 0;
    private static final int REAR = 1;

    public static final int OK = 0;
    public static final int ERR_LOCKED = 1;
    public static final int ERR_NOT_FOUND = 2;
    public static final int ERR_NO_STAGE = 3;
    public static final int ERR_FAILED = 4;

    // DisplayManager.VIRTUAL_DISPLAY_FLAG_*; the last four are hidden from the public SDK.
    // Never FLAG_PRESENTATION: HyperOS leaves the rear display out of the presentation displays, and its
    // camera only falls back to it if there are none. With one, its rear preview goes there, unseen.
    private static final int FLAG_PUBLIC = 1;
    private static final int FLAG_OWN_CONTENT_ONLY = 1 << 3;
    private static final int FLAG_SUPPORTS_TOUCH = 1 << 6;
    private static final int FLAG_TRUSTED = 1 << 10;
    private static final int FLAG_OWN_DISPLAY_GROUP = 1 << 11;
    private static final int FLAG_ALWAYS_UNLOCKED = 1 << 12;

    private final Context shell;
    private final Object tasks;
    private final Class<?> tasksApi;
    private final HandlerThread thread = new HandlerThread("rear-deck");
    private final Handler handler;
    private final Map<String, Object> locks = new HashMap<>();

    /** The stage that is showing, or was last. */
    private volatile VirtualDisplay stage;
    private boolean stageKeepsWhenLocked;
    /**
     * ChatGPT draws the replies in all of its windows, the front one included, at the density of
     * whichever was set up last. So it has a stage to itself that always matches the front, and other
     * apps never resize it. This is the stage that is not showing, if it exists yet.
     */
    private volatile VirtualDisplay otherStage;
    private boolean otherKeepsWhenLocked;
    private volatile boolean stageIsChat;
    private IRearListener listener;
    private IBinder listenerOwner;
    private final IBinder.DeathRecipient ownerDied = this::onOwnerDied;
    private Object taskListener;
    private RawTouch touch;

    @Keep
    public RearServer(Context context) throws Exception {
        Object activityThread = Class.forName("android.app.ActivityThread").getMethod("currentActivityThread").invoke(null);
        Context system = (Context) activityThread.getClass().getMethod("getSystemContext").invoke(activityThread);
        // The system checks the package name against the uid, so it has to be the shell's own.
        shell = new ShellContext(system.createPackageContext("com.android.shell", 0));
        tasks = Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null);
        tasksApi = Class.forName("android.app.IActivityTaskManager");
        thread.start();
        handler = new Handler(thread.getLooper());
        watchTasks();
        watchTouches();
        Log.i(TAG, "started as uid " + Process.myUid());
    }

    /** Presents this process as com.android.shell, which is the package that owns uid 2000. */
    private static final class ShellContext extends ContextWrapper {
        ShellContext(Context base) { super(base); }
        @Override public String getPackageName() { return "com.android.shell"; }
        @Override public String getOpPackageName() { return "com.android.shell"; }
        @Override public Context getApplicationContext() { return this; }
        @Override public AttributionSource getAttributionSource() {
            return new AttributionSource.Builder(Process.myUid()).setPackageName("com.android.shell").build();
        }
    }

    // ---- lifetime -------------------------------------------------------------------------------

    @Override public void destroy() {
        if (touch != null) touch.stop();
        try { closeStage(); } catch (Exception e) { Log.w(TAG, "stage cleanup", e); }
        releaseAll();
        System.exit(0);
    }

    private void onOwnerDied() {
        Log.w(TAG, "Rear Deck went away; cleaning up");
        chatOpen(false);
        setEdges(false, false, false);
        closeStage();
        releaseAll();
        synchronized (this) { listener = null; listenerOwner = null; }
    }

    @Override public synchronized void setListener(IRearListener l, IBinder owner) {
        if (listenerOwner != null) try { listenerOwner.unlinkToDeath(ownerDied, 0); } catch (Exception ignored) { }
        listener = l;
        listenerOwner = owner;
        try { if (owner != null) owner.linkToDeath(ownerDied, 0); }
        catch (RemoteException e) { onOwnerDied(); }
    }

    // ---- tasks ----------------------------------------------------------------------------------

    private static final class Task {
        int id, display;
        ComponentName top;
        String pkg() { return top == null ? null : top.getPackageName(); }
    }

    /** Root tasks, front to back across every display. */
    private List<Task> tasks() {
        List<Task> out = new ArrayList<>();
        try {
            for (Object info : (List<?>) tasksApi.getMethod("getAllRootTaskInfos").invoke(tasks)) {
                Class<?> c = info.getClass();
                Task t = new Task();
                t.id = c.getField("taskId").getInt(info);
                t.display = c.getField("displayId").getInt(info);
                t.top = (ComponentName) c.getField("topActivity").get(info);
                if (t.top == null) t.top = (ComponentName) c.getField("baseActivity").get(info);
                out.add(t);
            }
        } catch (Exception e) { Log.w(TAG, "task list unavailable", cause(e)); }
        return out;
    }

    private Task topOf(int display) {
        for (Task t : tasks()) if (t.display == display && t.top != null) return t;
        return null;
    }

    private static String topOn(VirtualDisplay display, List<Task> all) {
        if (display == null) return null;
        int id = display.getDisplay().getDisplayId();
        for (Task t : all) if (t.display == id && t.top != null) return t.pkg();
        return null;
    }

    private boolean move(int task, int display) {
        try {
            tasksApi.getMethod("moveRootTaskToDisplay", int.class, int.class).invoke(tasks, task, display);
            return true;
        } catch (Exception e) { Log.w(TAG, "cannot move task " + task, cause(e)); return false; }
    }

    private boolean raise(int task) throws Exception {
        for (Method m : tasksApi.getMethods()) {
            if (!m.getName().equals("moveTaskToFront")) continue;
            Class<?>[] types = m.getParameterTypes();
            Object[] args = new Object[types.length];
            boolean idSet = false;
            for (int i = 0; i < types.length; i++) {
                if (types[i] == int.class && !idSet) { args[i] = task; idSet = true; }
                else args[i] = types[i] == String.class ? "com.android.shell" : blank(types[i]);
            }
            m.invoke(tasks, args);
            return true;
        }
        return false;
    }

    private boolean remove(int task) {
        try {
            Method m = null;
            for (Method c : tasksApi.getMethods()) {
                if (c.getName().equals("removeTask") && (m == null
                        || c.getParameterCount() < m.getParameterCount())) m = c;
            }
            if (m == null) return false;
            Class<?>[] types = m.getParameterTypes();
            Object[] args = new Object[types.length];
            for (int i = 0; i < args.length; i++) args[i] = i == 0 ? (Object) task : blank(types[i]);
            m.invoke(tasks, args);
            return true;
        } catch (Exception e) { Log.w(TAG, "cannot remove task", cause(e)); return false; }
    }

    /** Any callback means "look again", so no method layout or transaction code is assumed. */
    private void watchTasks() {
        try {
            Class<?> api = Class.forName("android.app.ITaskStackListener");
            Binder sink = new Binder() {
                @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
                    if (code < FIRST_CALL_TRANSACTION || code > LAST_CALL_TRANSACTION) return super.onTransact(code, data, reply, flags);
                    handler.removeCallbacks(notifyTasks);
                    handler.postDelayed(notifyTasks, 60);
                    return true;
                }
            };
            taskListener = Proxy.newProxyInstance(api.getClassLoader(), new Class<?>[]{api}, (self, m, args) -> {
                switch (m.getName()) {
                    case "asBinder": return sink;
                    case "hashCode": return System.identityHashCode(self);
                    case "equals": return self == args[0];
                    case "toString": return "RearDeckTasks";
                    default: return blank(m.getReturnType());
                }
            });
            tasksApi.getMethod("registerTaskStackListener", api).invoke(tasks, taskListener);
        } catch (Exception e) { Log.w(TAG, "no task events", cause(e)); }
    }

    private interface Message { void to(IRearListener listener) throws RemoteException; }

    private void tell(Message message) {
        IRearListener l;
        synchronized (this) { l = listener; }
        if (l != null) try { message.to(l); } catch (RemoteException ignored) { }
    }

    private final Runnable notifyTasks = () -> tell(IRearListener::onTasksChanged);

    @Override public Bundle state(boolean includeAssistant) {
        long id = Binder.clearCallingIdentity();
        try {
            Bundle b = new Bundle();
            List<Task> all = tasks();
            VirtualDisplay s = stage;
            VirtualDisplay o = otherStage;
            boolean chat = stageIsChat;
            Task rear = null;
            for (Task t : all) {
                if (t.top == null) continue;
                // Our own window is see-through; what matters is what it is covering.
                if (rear == null && t.display == REAR && !SELF.equals(t.pkg())) rear = t;
            }
            String showing = topOn(s, all), waiting = topOn(o, all);
            b.putString("rearPackage", rear == null ? null : rear.pkg());
            b.putBoolean("rearIsHome", rear == null || REAR_HOME.equals(rear.pkg()));
            b.putString("stagePackage", chat ? waiting : showing);
            b.putString("chatStagePackage", chat ? showing : waiting);
            b.putBoolean("locked", locked());
            b.putBoolean("rearAwake", interactive(REAR));
            b.putBoolean("frontAwake", interactive(FRONT));
            if (includeAssistant) b.putBoolean("assistant", assistantOpen());
            return b;
        } finally { Binder.restoreCallingIdentity(id); }
    }

    /**
     * Xiaomi's pull-down Assistant closes with a swipe up from the bottom, the same place our drawer
     * opens from, so that gesture has to stand down while it is showing. Its view tree says so.
     */
    private boolean assistantOpen() {
        String dump = run(1500, "dumpsys", "activity", REAR_HOME_ACTIVITY);
        for (String line : dump.split("\n")) {
            if (!line.contains("AssistantPanel{") && !line.contains("GuidePanel{")) continue;
            int flags = line.indexOf(' ', line.indexOf('{'));
            if (flags > 0 && flags + 1 < line.length() && line.charAt(flags + 1) == 'V') return true;
        }
        return false;
    }

    // ---- the rear screen ------------------------------------------------------------------------

    private void watchTouches() {
        Display rear = shell.getSystemService(DisplayManager.class).getDisplay(REAR);
        if (rear == null) { Log.w(TAG, "this phone has no rear display"); return; }
        DisplayMetrics m = new DisplayMetrics();
        rear.getRealMetrics(m);
        touch = new RawTouch(Math.max(m.widthPixels, m.heightPixels), Math.min(m.widthPixels, m.heightPixels),
                (edge, action, x, y, time) -> {
                    if (action == MotionEvent.ACTION_DOWN) thawApp();
                    tell(l -> l.onTouch(edge, action, x, y, time));
                });
        touch.start(run(3000, "getevent", "-p"));
    }

    /**
     * HyperOS freezes background apps, foreground service or not, and one-way messages do not wake
     * them. A call that waits for an answer does.
     */
    private void thawApp() {
        IBinder owner;
        synchronized (this) { owner = listenerOwner; }
        if (owner != null) owner.pingBinder();
    }

    @Override public void setEdges(boolean bottom, boolean right, boolean top) {
        if (touch != null) touch.listen(bottom, right, top);
    }

    /**
     * HyperOS turns the rear screen off on a double tap, and typing the same key twice counts as one.
     * Windows opt out with a flag that ordinary apps cannot reach, though it does travel with the
     * window's settings, so it can be set here and handed back.
     */
    @Override public Bundle keepDoubleTaps(Bundle window) {
        try {
            window.setClassLoader(WindowManager.LayoutParams.class.getClassLoader());
            WindowManager.LayoutParams params = window.getParcelable("params", WindowManager.LayoutParams.class);
            java.lang.reflect.Field flags = WindowManager.LayoutParams.class.getField("miuiFlags");
            flags.setInt(params, flags.getInt(params) | 256); // MIUI_FLAG_DISABLE_SUBSCREEN_DOUBLE_TAP
            Bundle out = new Bundle();
            out.putParcelable("params", params);
            return out;
        } catch (Exception e) { Log.w(TAG, "double taps stay with HyperOS", e); return null; }
    }

    @Override public int showRear() {
        long id = Binder.clearCallingIdentity();
        try {
            for (Task t : tasks()) {
                if (t.display != REAR || t.top == null || !REAR_WINDOW.equals(t.top.getClassName())) continue;
                // Quicker than a launch, and allowed while the phone is locked, which a launch is not.
                // It has to be this call: ones that skip the window transition leave a see-through
                // window focused but drawn underneath whatever full-screen app is showing.
                if (raise(t.id)) return OK;
            }
        } catch (Exception e) { Log.w(TAG, "cannot raise the rear window", cause(e)); }
        finally { Binder.restoreCallingIdentity(id); }
        return start(SELF + "/" + REAR_WINDOW, REAR);
    }

    // ---- the stage ------------------------------------------------------------------------------

    @Override public synchronized int openStage(Surface surface, int width, int height, int dpi, boolean keepWhenLocked, boolean chat) {
        long id = Binder.clearCallingIdentity();
        try {
            boolean swap = chat != stageIsChat;
            if (swap) swapStages();
            VirtualDisplay old = null;
            if (stage != null && stageKeepsWhenLocked != keepWhenLocked) {
                // Whether a display respects the lock screen is fixed when it is made. Make another
                // and carry the open apps across, bottom one first so they keep their order.
                old = stage;
                stage = null;
            }
            if (stage != null) {
                stage.resize(width, height, dpi);
                stage.setSurface(surface);
                if (swap) key(KeyEvent.KEYCODE_WAKEUP, stageId()); // It may have slept while the other one was showing.
                if (chat) fetchChat();
                return stageId();
            }
            java.lang.reflect.Constructor<DisplayManager> make = DisplayManager.class.getDeclaredConstructor(Context.class);
            make.setAccessible(true);
            int flags = FLAG_PUBLIC | FLAG_OWN_CONTENT_ONLY | FLAG_SUPPORTS_TOUCH
                    | FLAG_TRUSTED | FLAG_OWN_DISPLAY_GROUP | (keepWhenLocked ? FLAG_ALWAYS_UNLOCKED : 0);
            stage = make.newInstance(shell).createVirtualDisplay(chat ? "Rear Deck ChatGPT" : "Rear Deck", width, height, dpi, surface, flags);
            stageKeepsWhenLocked = keepWhenLocked;
            configureStage();
            if (old != null) {
                List<Task> all = tasks();
                for (int i = all.size() - 1; i >= 0; i--) {
                    if (all.get(i).display == old.getDisplay().getDisplayId()) move(all.get(i).id, stageId());
                }
                old.release();
            }
            if (chat) fetchChat();
            return stageId();
        } catch (Exception e) {
            Log.e(TAG, "cannot open the stage", cause(e));
            return -1;
        } finally { Binder.restoreCallingIdentity(id); }
    }

    private int stageId() { return stage.getDisplay().getDisplayId(); }

    private void swapStages() {
        VirtualDisplay leaving = stage;
        boolean keeps = stageKeepsWhenLocked;
        if (leaving != null) leaving.setSurface(null);
        synchronized (locks) { release("stage"); } // It was for the display that is leaving.
        stage = otherStage;
        stageKeepsWhenLocked = otherKeepsWhenLocked;
        otherStage = leaving;
        otherKeepsWhenLocked = keeps;
        stageIsChat = !stageIsChat;
    }

    /** Another app can open ChatGPT, by sharing to it for instance, and then it starts on theirs. */
    private void fetchChat() {
        VirtualDisplay other = otherStage;
        if (other == null) return;
        for (Task t : tasks()) if (t.display == other.getDisplay().getDisplayId() && ChatBridge.PACKAGE.equals(t.pkg())) move(t.id, stageId());
    }

    private VirtualDisplay chatStage() { return stageIsChat ? stage : otherStage; }

    /** Keeps portrait-only apps upright and puts the keyboard on the stage instead of the front. */
    private void configureStage() {
        String d = String.valueOf(stageId());
        run(2000, "wm", "fixed-to-user-rotation", "-d", d, "enabled");
        run(2000, "wm", "user-rotation", "-d", d, "lock", "0");
        try {
            Class.forName("android.view.IWindowManager").getMethod("setDisplayImePolicy", int.class, int.class)
                    .invoke(service("window", "android.view.IWindowManager"), stageId(), 0);
        } catch (Exception e) { Log.w(TAG, "keyboard stays on the front screen", cause(e)); }
    }

    @Override public synchronized void setStageSurface(Surface surface) {
        if (stage != null) stage.setSurface(surface);
    }

    @Override public synchronized void resizeStage(int width, int height, int dpi) {
        if (stage != null) stage.resize(width, height, dpi);
    }

    @Override public synchronized void closeStage() {
        if (stage != null) stage.release();
        if (otherStage != null) otherStage.release();
        stage = otherStage = null;
    }

    private int stageBefore = -1, frontBefore = -1;

    private void remember(int stageId) {
        Task onStage = topOf(stageId), front = topOf(FRONT);
        stageBefore = onStage == null ? -1 : onStage.id;
        frontBefore = front == null ? -1 : front.id;
    }

    /**
     * Asking for a display is only a request. Notifications in particular often go through a service
     * or an invisible activity that then opens the app on the front, so check where it really went.
     */
    @Override public boolean arrived(String pkg, int timeoutMs) {
        VirtualDisplay s = stage;
        if (s == null) return false;
        int id = s.getDisplay().getDisplayId();
        long token = Binder.clearCallingIdentity();
        try {
            long end = SystemClock.uptimeMillis() + timeoutMs;
            do {
                Task onStage = topOf(id), front = topOf(FRONT);
                if (onStage != null && (onStage.id != stageBefore || pkg.equals(onStage.pkg()))) return true;
                if (front != null && front.id != frontBefore && pkg.equals(front.pkg())) move(front.id, id);
                SystemClock.sleep(40);
            } while (SystemClock.uptimeMillis() < end);
            Log.i(TAG, pkg + " did not reach the rear");
            return false;
        } finally { Binder.restoreCallingIdentity(token); }
    }

    @Override public int launchOnStage(String component, boolean allowLocked) {
        VirtualDisplay s = stage;
        if (s == null) return ERR_NO_STAGE;
        if (!allowLocked && locked()) return ERR_LOCKED;
        remember(s.getDisplay().getDisplayId());
        return start(component, s.getDisplay().getDisplayId());
    }

    @Override public int sendOnStage(PendingIntent intent, boolean allowLocked) {
        VirtualDisplay s = stage;
        if (s == null) return ERR_NO_STAGE;
        if (!allowLocked && locked()) return ERR_LOCKED;
        remember(s.getDisplay().getDisplayId());
        return send(intent, s.getDisplay().getDisplayId());
    }

    // Lock-screen rules for the real rear display are HyperOS's own; it refuses what it does not allow.
    @Override public int launchNative(String component) { return start(component, REAR); }
    @Override public int sendNative(PendingIntent intent) { return locked() ? ERR_LOCKED : send(intent, REAR); }
    @Override public int launchOnFront(String component) { wake(FRONT); return start(component, FRONT); }
    @Override public int sendOnFront(PendingIntent intent) { wake(FRONT); return send(intent, FRONT); }

    private int start(String component, int display) {
        long id = Binder.clearCallingIdentity();
        try {
            ComponentName c = ComponentName.unflattenFromString(component);
            if (c == null) return ERR_NOT_FOUND;
            Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(c)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            Object am = Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null);
            for (Method m : Class.forName("android.app.IActivityManager").getMethods()) {
                if (!m.getName().equals("startActivityAsUserWithFeature")) continue;
                Class<?>[] types = m.getParameterTypes();
                Object[] args = new Object[types.length];
                boolean packageSet = false;
                for (int n = 0; n < types.length; n++) {
                    if (types[n] == String.class && !packageSet) { args[n] = "com.android.shell"; packageSet = true; }
                    else if (types[n] == Intent.class) args[n] = i;
                    else if (types[n] == Bundle.class) args[n] = options(display);
                    else args[n] = blank(types[n]);
                }
                // ActivityManager.START_*: 0 started, 1..3 delivered to something already running.
                int rc = (Integer) m.invoke(am, args);
                boolean ok = rc >= 0 && rc < 100;
                if (!ok) Log.w(TAG, component + " refused on display " + display + ", code " + rc);
                return ok ? OK : ERR_FAILED;
            }
            return ERR_FAILED;
        } catch (Exception e) {
            Log.w(TAG, "cannot start " + component, cause(e));
            return ERR_FAILED;
        } finally { Binder.restoreCallingIdentity(id); }
    }

    private int send(PendingIntent intent, int display) {
        long id = Binder.clearCallingIdentity();
        try {
            intent.send(shell, 0, null, null, null, null, options(display));
            return OK;
        } catch (Exception e) {
            Log.w(TAG, "cannot open notification", e);
            return ERR_FAILED;
        } finally { Binder.restoreCallingIdentity(id); }
    }

    private static Bundle options(int display) {
        ActivityOptions o = ActivityOptions.makeBasic();
        o.setLaunchDisplayId(display);
        o.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
        return o.toBundle();
    }

    @Override public int stageToFront() {
        VirtualDisplay s = stage;
        return s == null ? ERR_NO_STAGE : toFront(topOf(s.getDisplay().getDisplayId()));
    }

    @Override public int rearToFront() {
        Task t = null;
        for (Task each : tasks()) if (each.display == REAR && each.top != null && !SELF.equals(each.pkg())) { t = each; break; }
        return t == null || REAR_HOME.equals(t.pkg()) ? ERR_NOT_FOUND : toFront(t);
    }

    private int toFront(Task t) {
        if (t == null) return ERR_NOT_FOUND;
        long id = Binder.clearCallingIdentity();
        try { wake(FRONT); return move(t.id, FRONT) ? OK : ERR_FAILED; }
        finally { Binder.restoreCallingIdentity(id); }
    }

    @Override public int closeStageApp() {
        VirtualDisplay s = stage;
        if (s == null) return ERR_NO_STAGE;
        Task t = topOf(s.getDisplay().getDisplayId());
        if (t == null) return ERR_NOT_FOUND;
        long id = Binder.clearCallingIdentity();
        try { return remove(t.id) ? OK : ERR_FAILED; }
        finally { Binder.restoreCallingIdentity(id); }
    }

    @Override public int goRearHome() {
        String out = run(4000, "am", "start", "--display", "1", "-n", REAR_HOME_ACTIVITY);
        return out.contains("Error") ? ERR_FAILED : OK;
    }

    // ---- input and power ------------------------------------------------------------------------

    @Override public void injectTouch(MotionEvent event) {
        VirtualDisplay s = stage;
        if (s != null) {
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            inject(event, s.getDisplay().getDisplayId());
        }
        event.recycle();
    }

    @Override public void injectKey(int keyCode, boolean onStage) {
        VirtualDisplay s = stage;
        if (onStage && s == null) return;
        key(keyCode, onStage ? s.getDisplay().getDisplayId() : REAR);
    }

    @Override public void wake(int displayId) {
        if (displayId == FRONT && interactive(FRONT)) return;
        key(KeyEvent.KEYCODE_WAKEUP, displayId);
    }

    private static void key(int code, int display) {
        long now = SystemClock.uptimeMillis();
        for (int action = KeyEvent.ACTION_DOWN; action <= KeyEvent.ACTION_UP; action++) {
            inject(new KeyEvent(now, now, action, code, 0, 0, KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
                    KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_KEYBOARD), display);
        }
    }

    private static Object input;
    private static Method injectMethod, setDisplay;

    private static void inject(InputEvent event, int display) {
        long id = Binder.clearCallingIdentity();
        try {
            if (injectMethod == null) {
                Class<?> c = Class.forName("android.hardware.input.InputManagerGlobal");
                input = c.getMethod("getInstance").invoke(null);
                setDisplay = InputEvent.class.getMethod("setDisplayId", int.class);
                injectMethod = c.getMethod("injectInputEvent", InputEvent.class, int.class);
            }
            setDisplay.invoke(event, display);
            injectMethod.invoke(input, event, 0);
        } catch (Exception e) { Log.w(TAG, "input rejected", cause(e)); }
        finally { Binder.restoreCallingIdentity(id); }
    }

    /** Wake locks scoped to one display group, so the front screen may still sleep normally. */
    @Override public void holdAwake(boolean rear, boolean onStage, IBinder owner) {
        long id = Binder.clearCallingIdentity();
        try {
            synchronized (locks) {
                if (rear) acquire("rear", REAR); else release("rear");
                VirtualDisplay s = stage;
                if (onStage && s != null) acquire("stage", s.getDisplay().getDisplayId()); else release("stage");
            }
        } finally { Binder.restoreCallingIdentity(id); }
    }

    private void acquire(String name, int display) {
        if (locks.containsKey(name)) return;
        try {
            Object power = power();
            IBinder token = new Binder();
            for (Method m : Class.forName("android.os.IPowerManager").getMethods()) {
                if (!m.getName().equals("acquireWakeLock")) continue;
                Class<?>[] types = m.getParameterTypes();
                Object[] args = new Object[types.length];
                int strings = 0, ints = 0;
                for (int i = 0; i < types.length; i++) {
                    if (types[i] == IBinder.class) args[i] = token;
                    else if (types[i] == int.class) args[i] = ints++ == 0 ? PowerManager.SCREEN_BRIGHT_WAKE_LOCK : display;
                    else if (types[i] == String.class) {
                        args[i] = strings == 0 ? "RearDeck:" + name : strings == 1 ? "com.android.shell" : null;
                        strings++;
                    } else args[i] = blank(types[i]);
                }
                m.invoke(power, args);
                locks.put(name, token);
                return;
            }
        } catch (Exception e) { Log.w(TAG, "cannot keep display " + display + " on", cause(e)); }
    }

    private void release(String name) {
        Object token = locks.remove(name);
        if (token == null) return;
        try {
            Class.forName("android.os.IPowerManager").getMethod("releaseWakeLock", IBinder.class, int.class)
                    .invoke(power(), token, 0);
        } catch (Exception e) { Log.w(TAG, "wake lock release", cause(e)); }
    }

    private void releaseAll() {
        synchronized (locks) { for (String k : new ArrayList<>(locks.keySet())) release(k); }
    }

    private static Object service(String name, String api) throws Exception {
        IBinder b = (IBinder) Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, name);
        return Class.forName(api + "$Stub").getMethod("asInterface", IBinder.class).invoke(null, b);
    }

    private static Object power() throws Exception { return service("power", "android.os.IPowerManager"); }

    private static boolean interactive(int display) {
        try {
            return (Boolean) Class.forName("android.os.IPowerManager").getMethod("isDisplayInteractive", int.class)
                    .invoke(power(), display);
        } catch (Exception e) { return true; }
    }

    private static boolean locked() {
        try {
            return (Boolean) Class.forName("android.view.IWindowManager").getMethod("isKeyguardLocked")
                    .invoke(service("window", "android.view.IWindowManager"));
        } catch (Exception e) {
            return true; // Unknown counts as locked: never open an app past the lock screen.
        }
    }

    // ---- setup ----------------------------------------------------------------------------------

    /** Only ever touches Rear Deck's own permissions. */
    @Override public Bundle setUp() {
        long id = Binder.clearCallingIdentity();
        try {
            run(4000, "cmd", "notification", "allow_listener", SELF + "/" + SELF + ".core.NotificationHub");
            run(4000, "pm", "grant", SELF, "android.permission.POST_NOTIFICATIONS");
            run(4000, "cmd", "deviceidle", "whitelist", "+" + SELF);
            run(4000, "cmd", "appops", "set", SELF, "10008", "allow"); // HyperOS "Autostart"
            return Bundle.EMPTY;
        } finally { Binder.restoreCallingIdentity(id); }
    }

    // ---- ChatGPT --------------------------------------------------------------------------------

    private ChatBridge chat;

    @Override public synchronized void chatOpen(boolean open) {
        if (open && chat == null) chat = new ChatBridge(this::chatStageId,
                (x, from, to) -> run(3000, "input", "-d", String.valueOf(chatStageId()), "swipe", x + "", from + "", x + "", to + "", "500"), state -> tell(l -> l.onChat(state)));
        if (chat != null) { if (open) chat.open(); else chat.close(); }
    }

    private int chatStageId() {
        VirtualDisplay s = chatStage();
        return s == null ? -1 : s.getDisplay().getDisplayId();
    }

    @Override public void chatAct(String action, String arg) { ChatBridge c = chat; if (c != null) c.act(action, arg); }

    @Override public int chatNew() {
        VirtualDisplay s = chatStage();
        if (s == null) return ERR_NO_STAGE;
        // CLEAR_TASK is how the app itself starts fresh; the old conversation stays in its history.
        String out = run(4000, "am", "start", "--display", String.valueOf(s.getDisplay().getDisplayId()), "-f", "0x10008000",
                "-n", ChatBridge.PACKAGE + "/.MainActivity");
        return out.contains("Error") ? ERR_FAILED : OK;
    }

    @Override public void stageKeyboard(boolean on) {
        long id = Binder.clearCallingIdentity();
        try {
            if (chatStage() != null) Class.forName("android.view.IWindowManager").getMethod("setDisplayImePolicy", int.class, int.class)
                    .invoke(service("window", "android.view.IWindowManager"), chatStageId(), on ? 0 : 2);
        } catch (Exception e) { Log.w(TAG, "stage keyboard", cause(e)); }
        finally { Binder.restoreCallingIdentity(id); }
    }

    @Override public boolean batteryUnrestricted() {
        long id = Binder.clearCallingIdentity();
        try {
            for (String line : run(4000, "dumpsys", "activity", "service", "com.miui.powerkeeper").split("\n")) {
                if (line.contains("|" + SELF + "|") && line.contains("|noRestrict|")) return true;
            }
            return false;
        } finally { Binder.restoreCallingIdentity(id); }
    }

    // ---- helpers --------------------------------------------------------------------------------

    private static Object blank(Class<?> type) {
        if (type == boolean.class) return false;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == float.class) return 0f;
        return null;
    }

    private static Throwable cause(Exception e) {
        return e instanceof InvocationTargetException && e.getCause() != null ? e.getCause() : e;
    }

    private static String run(long timeoutMs, String... command) {
        StringBuilder out = new StringBuilder();
        try {
            java.lang.Process p = new ProcessBuilder(command).redirectErrorStream(true).start();
            p.getOutputStream().close();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = r.readLine()) != null && out.length() < 400_000) out.append(line).append('\n');
            }
            if (!p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) p.destroy();
        } catch (Exception e) { Log.w(TAG, command[0] + " failed", e); }
        return out.toString();
    }
}
