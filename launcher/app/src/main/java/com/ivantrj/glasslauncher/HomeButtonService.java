package com.ivantrj.glasslauncher;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

/**
 * Fire OS protects its launcher, so it can't be disabled and stays the system
 * home. This service makes Glass the effective home screen instead:
 *  - the remote's Home button is consumed and opens Glass;
 *  - whenever the Amazon launcher comes to the front anyway (after boot, or when
 *    an app exits), Glass is brought straight back on top.
 * Event-driven only: it receives window changes from the Amazon launcher's
 * package and key events, and does nothing in between.
 */
public class HomeButtonService extends AccessibilityService {

    private static final String AMAZON_LAUNCHER = "com.amazon.tv.launcher";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable pending;
    private long lastLaunch;
    private long lastSettings;

    @Override
    protected boolean onKeyEvent(KeyEvent event) {
        if (event.getKeyCode() != KeyEvent.KEYCODE_HOME) return false;
        if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) openGlass();
        return true; // swallow both down and up so Fire OS never sees Home
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        if (!AMAZON_LAUNCHER.contentEquals(event.getPackageName())) return;

        CharSequence cls = event.getClassName();
        long now = SystemClock.uptimeMillis();

        // Fire OS hosts its whole Settings UI inside the launcher package
        // (com.amazon.tv.launcher/.ui.SettingsActivity). Opening it also brings the
        // launcher's task forward first, so a package-only check steals the Settings
        // button and bounces straight back to the dock. Remember the Settings window
        // and debounce the redirect: if Settings follows, stay out of the way.
        if (cls != null && cls.toString().contains("Settings")) {
            lastSettings = now;
            if (pending != null) handler.removeCallbacks(pending);
            return;
        }

        if (pending != null) handler.removeCallbacks(pending);
        pending = () -> {
            if (SystemClock.uptimeMillis() - lastSettings > 500) openGlass();
        };
        handler.postDelayed(pending, 300);
    }

    private void openGlass() {
        long now = SystemClock.uptimeMillis();
        if (now - lastLaunch < 600) return; // one launch per Home press / launcher flash
        lastLaunch = now;
        startActivity(new Intent(this, HomeActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
    }

    @Override public void onInterrupt() {}
}
