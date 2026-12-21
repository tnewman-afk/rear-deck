package app.reardeck.kit;

import android.app.Activity;
import android.app.Application;
import android.content.ComponentName;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

/**
 * Starts {@link RearFit} without touching the app's code: Android creates providers before anything
 * else in a process, which is early enough to follow every activity. It provides no data.
 *
 * An activity, or the whole app, can opt out or choose with the {@code reardeck.fit} meta-data value:
 * {@code extend} (the default), {@code fill} to only extend the window, or {@code none}.
 */
public final class RearFitProvider extends ContentProvider implements Application.ActivityLifecycleCallbacks {
    static final String FIT = "reardeck.fit";

    @Override public boolean onCreate() {
        if (getContext().getApplicationContext() instanceof Application) {
            ((Application) getContext().getApplicationContext()).registerActivityLifecycleCallbacks(this);
        } else if (getContext() instanceof Application) {
            ((Application) getContext()).registerActivityLifecycleCallbacks(this);
        }
        return true;
    }

    private static String choice(Activity activity) {
        PackageManager pm = activity.getPackageManager();
        try {
            Bundle own = pm.getActivityInfo(new ComponentName(activity, activity.getClass()), PackageManager.GET_META_DATA).metaData;
            if (own != null && own.getString(FIT) != null) return own.getString(FIT);
            Bundle app = pm.getApplicationInfo(activity.getPackageName(), PackageManager.GET_META_DATA).metaData;
            if (app != null && app.getString(FIT) != null) return app.getString(FIT);
        } catch (PackageManager.NameNotFoundException ignored) { }
        return "extend";
    }

    private static void apply(Activity activity) {
        switch (choice(activity)) {
            case "none": return;
            case "fill": if (RearFit.isOnRear(activity)) RearFit.fillPanel(activity); return;
            default: RearFit.extend(activity);
        }
    }

    // The app has set its content by the time onCreate has returned; resuming catches later changes.
    @Override public void onActivityPostCreated(Activity activity, Bundle state) { apply(activity); }
    @Override public void onActivityResumed(Activity activity) { apply(activity); }
    @Override public void onActivityCreated(Activity activity, Bundle state) { }
    // Before the window gains focus, which is the only moment HyperOS checks this.
    @Override public void onActivityStarted(Activity activity) { RearFit.keepDoubleTaps(activity); }
    @Override public void onActivityPaused(Activity activity) { }
    @Override public void onActivityStopped(Activity activity) { }
    @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) { }
    @Override public void onActivityDestroyed(Activity activity) { }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) { return null; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { return 0; }
    @Override public int delete(Uri uri, String selection, String[] args) { return 0; }
}
