package app.reardeck.kit;

import android.app.Activity;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Bundle;
import android.view.Display;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;

/**
 * Makes an app fill the whole rear screen, with its background running behind the cameras and its
 * content kept where it can be seen and touched. On the front screen it does nothing at all.
 *
 * Patched APKs need no code change: declaring {@link RearFitProvider} in the manifest applies this to
 * every activity. Apps built from source can call the methods here for finer control.
 */
public final class RearFit {
    /** HyperOS's built-in rear display. */
    public static final int REAR_DISPLAY = 1;

    private RearFit() { }

    public static boolean isOnRear(Activity activity) {
        Display display = activity.getDisplay();
        return display != null && display.getDisplayId() == REAR_DISPLAY;
    }

    /**
     * Extends the window behind the cameras and pads the app's root view clear of them. A view's
     * background is drawn under its padding, so the root's colour or image carries on to the edge.
     */
    public static void extend(Activity activity) {
        if (!isOnRear(activity)) return;
        fillPanel(activity);
        View content = activity.findViewById(android.R.id.content);
        if (!(content instanceof ViewGroup)) return;
        View root = ((ViewGroup) content).getChildAt(0);
        if (root != null) keepClear(root);
    }

    /** Only extends the window. Use with {@link #keepClear} on the views that must stay visible. */
    public static void fillPanel(Activity activity) {
        Window window = activity.getWindow();
        window.setDecorFitsSystemWindows(false);
        WindowManager.LayoutParams params = window.getAttributes();
        if (params.layoutInDisplayCutoutMode != WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS) {
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            window.setAttributes(params);
        }
    }

    /**
     * Stops two quick taps from turning the rear screen off, which HyperOS does by default. Without
     * this, double-tapping a button or typing the same letter twice puts the screen to sleep.
     */
    public static void keepDoubleTaps(Activity activity) {
        if (!isOnRear(activity)) return;
        try {
            // The flag for this is out of reach of ordinary apps. Rear Deck can set it on our behalf.
            Bundle window = new Bundle();
            window.putParcelable("params", activity.getWindow().getAttributes());
            Bundle answer = activity.getContentResolver().call(Uri.parse("content://app.reardeck.contract"), "keepDoubleTaps", null, window);
            if (answer == null) return;
            answer.setClassLoader(WindowManager.LayoutParams.class.getClassLoader());
            WindowManager.LayoutParams changed = answer.getParcelable("params");
            if (changed != null) activity.getWindow().setAttributes(changed);
        } catch (RuntimeException rearDeckMissing) { /* Then double taps keep their usual meaning. */ }
    }

    /** Pads one view clear of the cameras, on top of whatever padding it already has. */
    public static void keepClear(View view) {
        if (view.getTag(TAG) != null) return;
        int[] own = {view.getPaddingLeft(), view.getPaddingTop(), view.getPaddingRight(), view.getPaddingBottom()};
        view.setTag(TAG, own);
        view.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets clear = insets.getInsets(WindowInsets.Type.displayCutout() | WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
            v.setPadding(own[0] + clear.left, own[1] + clear.top, own[2] + clear.right, own[3] + clear.bottom);
            // Handled here, so children that also respect the cutout do not step in twice.
            return WindowInsets.CONSUMED;
        });
        view.requestApplyInsets();
    }

    // Any id the host app cannot also be using; setTag requires the package byte to be non-zero.
    private static final int TAG = 0x7e5ea201;
}
