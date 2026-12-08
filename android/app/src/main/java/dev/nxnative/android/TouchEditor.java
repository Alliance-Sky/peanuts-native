package dev.nxnative.android;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;

/**
 * Settings › On-screen controller › Edit layout: the layout editor without a game (TouchControls.withoutHost), over a dark sample picture, full screen and
 * turned as a game's window is (landscape on a phone; on a large screen, or with Screen rotation Automatic, the display as it is), so it edits the layout of
 * the screen shape a game gets. The layout is the one for all games (touch_controls pref "layout"), each change kept at once. Done or Back closes it.
 */
public final class TouchEditor extends Activity {
    private TouchControls controls;

    static void open(Activity a) { a.startActivity(new Intent(a, TouchEditor.class)); }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        android.graphics.Rect b = getWindowManager().getMaximumWindowMetrics().getBounds();
        if (!GameOrientation.fixedLandscape(b.width(), b.height(), getResources().getDisplayMetrics().density, Prefs.rotationAuto(this)))
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);   // the manifest's sensorLandscape is for a phone, as GameActivity's
        getWindow().getAttributes().layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        getWindow().setDecorFitsSystemWindows(false);
        controls = TouchControls.withoutHost(this);
        controls.onEditEnd = this::finish;
        setContentView(controls);
        controls.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {   // the editor opens once the controls are laid out for this window
            @Override public void onLayoutChange(View v, int l, int t, int r, int bm, int ol, int ot, int or, int ob) {
                v.removeOnLayoutChangeListener(this);
                controls.startEditLayout();
            }
        });
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        WindowInsetsController c = getWindow().getInsetsController();
        if (!hasFocus || c == null) return;   // as a game: the bars hidden, a swipe from the edge shows them for a moment
        c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        c.hide(WindowInsets.Type.systemBars());
    }

    @Override public void onBackPressed() { if (controls.editing()) controls.endEditLayout(); else finish(); }
}
