package app.reardeck.server;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.UiAutomation;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;

/**
 * Reads and presses the controls of the real, unmodified ChatGPT app running on the stage.
 *
 * It uses the same channel as Android's own UI testing tools and only ever looks at ChatGPT's windows
 * on the stage display. It is connected while Rear Deck's ChatGPT screen is open and not otherwise.
 * Controls are found by the descriptions the app gives screen readers, so if an update renames them
 * the affected button stops working and the full app is still there to fall back on.
 */
final class ChatBridge {
    static final String PACKAGE = "com.openai.chatgpt";

    interface Callback { void onChat(Bundle state); }
    interface Scroller { void drag(int x, int fromY, int toY); }

    private static final String TAG = "RearDeckServer";
    private static final String DICTATE = "Dictation", CANCEL = "Cancel Recording", TICK = "Stop recording",
            SEND_RECORDING = "Tap to send recording", SEND = "Send Message", STOP = "Stop", MODEL = "Model selector",
            EFFORT = "Adjust intelligence", MODEL_LIST = "Select model";

    private final IntSupplier display;
    private final Callback callback;
    private final Scroller scroller;
    private final HandlerThread thread = new HandlerThread("chat-bridge");
    private final Handler handler;
    private final HandlerThread events = new HandlerThread("chat-events");
    private UiAutomation automation;
    private String model = "", last = "";
    private boolean busy;

    ChatBridge(IntSupplier display, Scroller scroller, Callback callback) {
        this.display = display;
        this.scroller = scroller;
        this.callback = callback;
        thread.start();
        events.start();
        handler = new Handler(thread.getLooper());
    }

    void open() { handler.post(this::openNow); }

    void close() {
        handler.removeCallbacksAndMessages(null);
        handler.post(() -> {
            if (automation == null) return;
            try { UiAutomation.class.getMethod("disconnect").invoke(automation); } catch (Exception e) { Log.w(TAG, "chat bridge close", e); }
            automation = null;
            last = "";
        });
    }

    private void openNow() {
        last = "";
        if (automation == null) try {
            Object connection = Class.forName("android.app.UiAutomationConnection").getConstructor().newInstance();
            automation = (UiAutomation) UiAutomation.class
                    .getDeclaredConstructor(Looper.class, Class.forName("android.app.IUiAutomationConnection"))
                    .newInstance(events.getLooper(), connection);
            UiAutomation.class.getMethod("connect", int.class)
                    .invoke(automation, UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
            AccessibilityServiceInfo info = automation.getServiceInfo();
            info.flags |= AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                    | AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
            info.packageNames = new String[]{PACKAGE};
            automation.setServiceInfo(info);
            automation.setOnAccessibilityEventListener(e -> {
                if (PACKAGE.contentEquals(String.valueOf(e.getPackageName()))) soon(90);
            });
        } catch (Exception e) { Log.e(TAG, "cannot read ChatGPT's screen", e); automation = null; return; }
        handler.removeCallbacks(tick);
        handler.post(tick);
    }

    private final Runnable look = this::report;
    /** Events cover nearly everything; this catches what they miss. */
    private final Runnable tick = new Runnable() {
        @Override public void run() { report(); handler.postDelayed(this, 1000); }
    };

    private void soon(long ms) { if (!handler.hasCallbacks(look)) handler.postDelayed(look, ms); }

    // ---- reading --------------------------------------------------------------------------------

    private static final class Screen {
        boolean any, messages, typing;
        String draft = "", model;
        final List<AccessibilityNodeInfo> nodes = new ArrayList<>();

        AccessibilityNodeInfo named(String name) {
            for (AccessibilityNodeInfo n : nodes) if (name.contentEquals(String.valueOf(n.getContentDescription()))) return n;
            return null;
        }
        AccessibilityNodeInfo text(String text) {
            for (AccessibilityNodeInfo n : nodes) if (text.contentEquals(String.valueOf(n.getText()))) return n;
            return null;
        }
        boolean has(String name) { return named(name) != null; }
        AccessibilityNodeInfo input() { for (AccessibilityNodeInfo n : nodes) if (n.isEditable()) return n; return null; }
    }

    private Screen read() {
        Screen s = new Screen();
        UiAutomation ua = automation;
        int id = display.getAsInt();
        if (ua == null || id < 0) return s;
        ua.clearCache();
        List<AccessibilityWindowInfo> windows = ua.getWindowsOnAllDisplays().get(id);
        if (windows == null) return s;
        for (AccessibilityWindowInfo w : windows) {
            AccessibilityNodeInfo root = w.getRoot();
            if (root != null && PACKAGE.contentEquals(String.valueOf(root.getPackageName()))) { s.any = true; collect(root, s, 0); }
        }
        AccessibilityNodeInfo input = s.input();
        if (input != null) {
            s.typing = true;
            s.draft = input.isShowingHintText() || input.getText() == null ? "" : input.getText().toString();
        }
        AccessibilityNodeInfo m = s.named(MODEL);
        if (m != null) {
            for (AccessibilityNodeInfo n = m; n != null && s.model == null; n = n.getParent()) if (n.getStateDescription() != null) s.model = n.getStateDescription().toString();
        }
        s.messages = s.has("Copy") || s.has("Good response") || s.has("Edit Menu");
        return s;
    }

    private static void collect(AccessibilityNodeInfo n, Screen s, int depth) {
        if (n == null || depth > 60) return;
        s.nodes.add(n);
        for (int i = 0; i < n.getChildCount(); i++) collect(n.getChild(i), s, depth + 1);
    }

    private void report() {
        handler.removeCallbacks(look);
        if (busy || automation == null) return;
        try { report(read()); } catch (Exception e) { Log.w(TAG, "chat screen unreadable", e); }
    }

    private void report(Screen s) {
        if (s.model != null) model = s.model;
        String phase = !s.any ? "opening"
                : s.has(CANCEL) ? "recording"
                : s.text("Transcribing…") != null ? "transcribing"
                : s.has(STOP) ? "answering"
                : s.has(DICTATE) || s.has(SEND) ? "ready"
                // No text box: a photo, a sign-in page or a dialog. Only the app itself can show that.
                : "other";
        boolean signIn = phase.equals("other") && (s.text("Log in") != null || s.text("Sign up") != null || s.text("Sign in") != null
                || s.text("Continue with Google") != null || s.text("Log in or sign up") != null);
        String now = phase + '|' + signIn + '|' + model + '|' + s.messages + '|' + s.draft;
        if (now.equals(last)) return;
        last = now;
        Bundle b = new Bundle();
        b.putString("phase", phase);
        b.putString("model", model);
        b.putString("draft", s.draft);
        b.putBoolean("messages", s.messages);
        b.putBoolean("signIn", signIn);
        callback.onChat(b);
    }

    // ---- pressing -------------------------------------------------------------------------------

    void act(String action, String arg) {
        handler.post(() -> {
            if (automation == null) return;
            busy = true;
            try { perform(action, arg); }
            catch (Exception e) { Log.w(TAG, "chat action " + action, e); }
            finally { busy = false; last = ""; report(); }
        });
    }

    private void perform(String action, String arg) {
        switch (action) {
            case "dictate": press(DICTATE); break;
            case "cancel": press(CANCEL); break;
            case "tick": press(TICK); break;
            case "sendRecording": press(SEND_RECORDING); break;
            case "send": press(SEND); break;
            case "stop": press(STOP); break;
            // Afterwards the state is always sent again, changed or not.
            case "refresh": SystemClock.sleep(500); break;
            case "clear": write(""); break;
            // Puts away a keyboard that is already up.
            case "leaveText": {
                AccessibilityNodeInfo input = read().input();
                if (input != null) input.performAction(AccessibilityNodeInfo.ACTION_CLEAR_FOCUS);
                break;
            }
            case "type": write(arg); break;
            case "readModel": withModelButton(() -> true); break;
            case "models": withModelButton(this::listModels); break;
            case "model": withModelButton(() -> chooseModel(arg)); break;
            case "effort": withModelButton(() -> setEffort(Integer.parseInt(arg))); break;
            default: Log.w(TAG, "unknown chat action " + action);
        }
    }

    private boolean press(String name) { return click(read().named(name)); }

    /** The description often sits on an icon inside the thing that takes the click. */
    private static boolean click(AccessibilityNodeInfo n) {
        if (n == null) return false;
        Rect at = new Rect(), box = new Rect();
        n.getBoundsInScreen(at);
        for (AccessibilityNodeInfo p = n; p != null; p = p.getParent()) if (p.isClickable()) return p.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        // Compose sometimes reports the clickable box as a sibling just before its icon.
        AccessibilityNodeInfo parent = n.getParent();
        if (parent != null) for (int i = 0; i < parent.getChildCount(); i++) {
            AccessibilityNodeInfo c = parent.getChild(i);
            if (c == null || !c.isClickable()) continue;
            c.getBoundsInScreen(box);
            if (box.contains(at)) return c.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        }
        return false;
    }

    private void write(String text) {
        AccessibilityNodeInfo input = read().input();
        if (input == null) return;
        Bundle b = new Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        input.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
    }

    private boolean until(long ms, BooleanSupplier done) {
        long end = SystemClock.uptimeMillis() + ms;
        do { if (done.getAsBoolean()) return true; SystemClock.sleep(70); } while (SystemClock.uptimeMillis() < end);
        return false;
    }

    /** ChatGPT only shows its model button once something is typed, so type a letter and take it back. */
    private void withModelButton(BooleanSupplier work) {
        Screen s = read();
        if (!s.typing) return;
        boolean borrowed = s.draft.isEmpty() || s.draft.equals("x");
        if (borrowed && !s.has(MODEL)) write("x");
        try { if (until(2500, () -> read().has(MODEL))) work.getAsBoolean(); }
        finally {
            Screen end = read();
            if (end.model != null) model = end.model;
            if (borrowed) for (int i = 0; i < 5 && !read().draft.isEmpty(); i++) { write(""); SystemClock.sleep(200); }
        }
    }

    private boolean openSlider() {
        press(MODEL);
        return until(2500, () -> read().has(EFFORT));
    }

    private boolean openList() {
        if (!openSlider()) return false;
        // The slider's title is "model and level", and tapping it opens the full list.
        Screen s = read();
        AccessibilityNodeInfo title = s.text(model);
        return title != null && click(title) && until(2500, () -> read().text(MODEL_LIST) != null);
    }

    /** Closes the list, then the slider under it. Both leave the choice as it stands. */
    private void dismiss() {
        for (int i = 0; i < 6; i++) {
            Screen s = read();
            AccessibilityNodeInfo out;
            if (s.text(MODEL_LIST) != null) out = s.text("Done") != null ? s.text("Done") : s.named("Close sheet");
            else if (s.has(EFFORT)) out = s.named("Close");
            else return;
            click(out);
            SystemClock.sleep(450);
        }
    }

    /** Runs [visit] on every row, scrolling the list along, until it returns true. */
    private boolean eachModel(java.util.function.Predicate<AccessibilityNodeInfo> visit) {
        String before = "";
        for (int page = 0; page < 6; page++) {
            // The sheet slides in, so wait until two looks in a row agree.
            for (int i = 0; i < 12; i++) {
                String now = names(rows(read()));
                SystemClock.sleep(160);
                if (!now.isEmpty() && now.equals(names(rows(read())))) break;
            }
            List<AccessibilityNodeInfo> rows = rows(read());
            String now = names(rows);
            if (page > 0 && now.equals(before)) return false;
            before = now;
            for (AccessibilityNodeInfo n : rows) if (visit.test(n)) return true;
            if (rows.isEmpty()) return false;
            // The sheet does not always say it can scroll, so drag it like a finger would.
            Rect first = new Rect(), end = new Rect();
            rows.get(0).getBoundsInScreen(first);
            rows.get(rows.size() - 1).getBoundsInScreen(end);
            scroller.drag(first.centerX(), end.centerY(), first.centerY());
            SystemClock.sleep(500);
        }
        return false;
    }

    private static String names(List<AccessibilityNodeInfo> rows) {
        StringBuilder b = new StringBuilder();
        for (AccessibilityNodeInfo n : rows) { Rect r = new Rect(); n.getBoundsInScreen(r); b.append(n.getText()).append(r.top).append('|'); }
        return b.toString();
    }

    private boolean listModels() {
        Bundle b = new Bundle();
        b.putString("phase", "models");
        if (openSlider()) {
            AccessibilityNodeInfo.RangeInfo r = range(read());
            if (r != null) {
                b.putInt("effortMin", Math.round(r.getMin()));
                b.putInt("effortMax", Math.round(r.getMax()));
                b.putInt("effort", Math.round(r.getCurrent()));
            }
            AccessibilityNodeInfo title = read().text(model);
            if (title != null && click(title) && until(2500, () -> read().text(MODEL_LIST) != null)) {
                ArrayList<String> names = new ArrayList<>();
                eachModel(n -> { String name = n.getText().toString(); if (!names.contains(name)) names.add(name); return false; });
                b.putStringArrayList("models", names);
            }
        }
        dismiss();
        b.putString("model", model);
        callback.onChat(b);
        return true;
    }

    /** Model names, top to bottom: every text between the list's title and its Done button. */
    private static List<AccessibilityNodeInfo> rows(Screen s) {
        List<AccessibilityNodeInfo> out = new ArrayList<>();
        AccessibilityNodeInfo title = s.text(MODEL_LIST), done = s.text("Done");
        if (title == null) return out;
        Rect t = new Rect(), d = new Rect(), r = new Rect();
        title.getBoundsInScreen(t);
        if (done != null) done.getBoundsInScreen(d); else d.top = Integer.MAX_VALUE;
        for (AccessibilityNodeInfo n : s.nodes) {
            if (n.getText() == null || n.getText().length() == 0 || "Older models".contentEquals(n.getText())) continue;
            n.getBoundsInScreen(r);
            if (r.top >= t.bottom && r.bottom <= d.top && r.height() > 20) out.add(n);
        }
        return out;
    }

    private boolean chooseModel(String name) {
        if (!openList()) { dismiss(); return false; }
        eachModel(n -> name.contentEquals(n.getText()) && click(n));
        SystemClock.sleep(300);
        dismiss();
        return until(1500, () -> read().model != null);
    }

    private static AccessibilityNodeInfo.RangeInfo range(Screen s) {
        for (AccessibilityNodeInfo n : s.nodes) if (n.getRangeInfo() != null && EFFORT.contentEquals(String.valueOf(n.getContentDescription()))) return n.getRangeInfo();
        return null;
    }

    private boolean setEffort(int step) {
        if (!openSlider()) { dismiss(); return false; }
        Bundle b = new Bundle();
        b.putFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE, step);
        for (AccessibilityNodeInfo n : read().nodes) {
            if (n.getRangeInfo() == null) continue;
            n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_PROGRESS.getId(), b);
            break;
        }
        SystemClock.sleep(450);
        dismiss();
        return until(1500, () -> read().model != null);
    }
}
