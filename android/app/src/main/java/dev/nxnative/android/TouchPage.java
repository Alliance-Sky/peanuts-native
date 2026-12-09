package dev.nxnative.android;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import dev.peanuts.touch.Colors;
import dev.peanuts.touch.ControllerSettings;
import dev.peanuts.touch.GameLayouts;
import dev.peanuts.ui.Icons;
import dev.peanuts.ui.PUi;

/**
 * Settings › Controls › On-screen controller: a preview of the layout a game gets on this screen (TouchControls.withoutHost, laid out for the game's
 * landscape window and drawn smaller; a touch lights the control), then the rows. Layout: Edit layout (TouchEditor, the editor without a game: the layout for
 * all games), Games with their own layout (each one's pref "layout@<title ID>", GameLayouts; opening one resets it) and Buttons shown. Show: Auto / On / Off and the show / hide button. Look: Size, Opacity, Fit to screen, Spacing and offset (for landscape and portrait). Feel: Vibrate
 * on press. Editor: Snap to grid and Grid size. Every row is kept at once in the touch_controls prefs, for every game (commit: a game's process reads them);
 * the defaults are ControllerSettings'. Look also has Colors (TouchColors). The in-game quick menu keeps Show, Opacity, Size and Edit layout (TouchControls.controlRows).
 */
public final class TouchPage extends Activity {
    private static final int SLIDER_STEP = 5;
    private static final String[][] SHIFT_WORDS = {{"Spacing across", "Closer", "Wider"}, {"Spacing up and down", "Closer", "Wider"},
            {"Offset across", "Left", "Right"}, {"Offset up and down", "Up", "Down"}};

    private TouchControls preview;
    private PUi.Setting shownRow, gamesRow, colorsRow;

    static void open(Activity a) { a.startActivity(new Intent(a, TouchPage.class)); }

    private SharedPreferences prefs() { return Prefs.open(this, "touch_controls"); }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(PUi.col(this, R.color.bn_bg));
        frame.addView(new BananaBackgroundView(this), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(frame);
        LinearLayout content = PUi.page(this, frame, 900);
        content.addView(PUi.header(this, PUi.back(this, v -> finish()), "On-screen controller", null));
        preview = TouchControls.withoutHost(this);
        preview.onLaidOut = () -> preview.post(() -> shownRow.value(ControllerSettings.shownLabel(preview.laidOut())));   // after the layout pass it runs in
        preview.onTap = () -> { if (!oldLayoutWaits()) TouchEditor.open(this); };   // full screen: edit, or Try the controls there
        PUi.add(content, previewBox(this, preview), 8);
        PUi.add(content, PUi.small(this, "Tap the preview to edit and try the controls full screen."), 6);

        LinearLayout layout = card(content, "Layout");
        layout.addView(row("touch-controls", "Edit layout", "For all games. A game's own layout is edited in the game.", v -> { if (!oldLayoutWaits()) TouchEditor.open(this); }).chevron(this).view);
        gamesRow = row("game", "Games with their own layout", null, v -> games()).chevron(this);
        layout.addView(gamesRow.view);
        shownRow = row("buttons", "Buttons shown", null, v -> { if (!oldLayoutWaits()) preview.buttons(() -> {}); }).chevron(this);
        layout.addView(shownRow.view);

        LinearLayout show = card(content, "Show");
        PUi.Setting mode = row("eye", "Show", modeLabel(TouchControls.mode(this)), null).chevron(this);
        mode.view.setOnClickListener(v -> new dev.peanuts.ui.Sheet(this).setTitle("Show")
                .setSingleChoiceItems(TouchControls.MODE_NAMES, TouchControls.mode(this), (d, w) -> { TouchControls.mode(this, w); mode.value(modeLabel(w)); d.dismiss(); })
                .setNegativeButton("Cancel", null).show());
        show.addView(mode.view);
        PUi.Setting after = row("clock", "Hide after no touch", afterLabel(prefs().getInt("hide_after", ControllerSettings.HIDE_AFTER)), null).chevron(this);
        after.view.setOnClickListener(v -> {
            int[] secs = dev.peanuts.touch.AutoHide.AFTER;
            String[] names = new String[secs.length];
            int at = 0, now = prefs().getInt("hide_after", ControllerSettings.HIDE_AFTER);
            for (int k = 0; k < secs.length; k++) { names[k] = secs[k] == 0 ? "Off" : secs[k] + " s"; if (secs[k] == now) at = k; }
            new dev.peanuts.ui.Sheet(this).setTitle("Hide after no touch").setSingleChoiceItems(names, at, (d, w) -> {
                prefs().edit().putInt("hide_after", secs[w]).commit();
                after.value(afterLabel(secs[w]));
                d.dismiss();
            }).setNegativeButton("Cancel", null).show();
        });
        show.addView(after.view);
        PUi.Setting button = toggle("eye", "Show / hide button", "The small button at the top centre that hides the controls", "button", ControllerSettings.BUTTON);
        button.toggle.setOnCheckedChangeListener((b, on) -> { TouchControls.toggleButton(this, on); Icons.tile(tile(button), on ? "eye" : "eye-off"); preview.reload(); });
        Icons.tile(tile(button), button.toggle.isChecked() ? "eye" : "eye-off");
        show.addView(button.view);

        LinearLayout look = card(content, "Look");
        look.addView(slider("scale", "Size", "scale", ControllerSettings.SIZE, 60, 150));
        look.addView(slider("layers", "Opacity", "opacity", ControllerSettings.OPACITY, 10, 100));
        look.addView(toggle("aspect", "Fit to screen", "Shrinks the controls on a short screen", "fit", ControllerSettings.FIT).view);
        look.addView(row("aim", "Spacing and offset", "Landscape and portrait", v -> spacing()).chevron(this).view);
        colorsRow = row("prism", "Colors", null, v -> TouchColors.open(this)).chevron(this);
        look.addView(colorsRow.view);

        LinearLayout feel = card(content, "Feel");
        feel.addView(toggle("haptics", "Vibrate on press", null, "haptics", ControllerSettings.HAPTICS).view);
        feel.addView(toggle("beside", "Touch beside the buttons", "Goes to the game's touch screen", "beside", ControllerSettings.BESIDE).view);
        feel.addView(stickRow(false));
        feel.addView(stickRow(true));
        feel.addView(slider("motion", "Swipe sensitivity", "swipe", ControllerSettings.SWIPE, 25, 300));

        LinearLayout editor = card(content, "Editor");
        editor.addView(toggle("view-covers", "Snap to grid", "A moved control lands on the grid", "grid", ControllerSettings.GRID).view);
        PUi.Setting grid = row("display", "Grid size", prefs().getInt("grid_size", ControllerSettings.GRID_DP) + " dp", null).chevron(this);
        grid.view.setOnClickListener(v -> {
            int[] sizes = ControllerSettings.GRID_SIZES;
            String[] names = new String[sizes.length];
            int at = 0, now = prefs().getInt("grid_size", ControllerSettings.GRID_DP);
            for (int k = 0; k < sizes.length; k++) { names[k] = sizes[k] + " dp"; if (sizes[k] == now) at = k; }
            new dev.peanuts.ui.Sheet(this).setTitle("Grid size").setSingleChoiceItems(names, at, (d, w) -> {
                prefs().edit().putInt("grid_size", sizes[w]).commit();
                grid.value(names[w]);
                d.dismiss();
            }).setNegativeButton("Cancel", null).show();
        });
        editor.addView(grid.view);

        LinearLayout reset = card(content, "Reset");
        reset.addView(row("undo", "Reset the controls", "Size, Opacity, Fit, Vibrate and Spacing back to the defaults; the layout stays", v -> PUi.confirmDanger(this, "Reset the controls?",
                "Size, Opacity, Fit to screen, Vibrate on press and Spacing and offset go back to their defaults, for every game. The layout, Show and the grid stay.", "Reset", this::resetSettings)).chevron(this).view);
        PadFocus.watch(getWindow());
    }

    @Override protected void onResume() {
        super.onResume();
        preview.reload();   // back from the editor: its changes
        gamesRow.value(gamesLabel(GameLayouts.games(prefs().getAll()).size()));   // a game may have made its own since
        colorsRow.value(Colors.name(TouchColors.look(this)));
    }

    /** Left stick / Right stick: Fixed, Floating, Hidden (and Swipe for the right one), for every game; the line under it says what the mode does */
    private View stickRow(boolean right) {
        int count = right ? 4 : 3;
        String[] names = java.util.Arrays.copyOf(TouchControls.STICK_NAMES, count);
        PUi.Setting row = row("controller", right ? "Right stick" : "Left stick", null, null).chevron(this);
        Runnable value = () -> row.value(stickLabel(StickFloat.mode(TouchControls.stickMode(this, right))));
        value.run();
        row.view.setOnClickListener(v -> new dev.peanuts.ui.Sheet(this).setTitle(right ? "Right stick" : "Left stick")
                .setSingleChoiceItems(names, StickFloat.mode(TouchControls.stickMode(this, right)), (d, w) -> {
                    TouchControls.stickMode(this, right, StickFloat.MODES[w]); value.run(); preview.reload(); d.dismiss();
                })
                .setNegativeButton("Cancel", null).show());
        return row.view;
    }

    /** A stick mode's value: what it does */
    private static String stickLabel(int m) {
        return m == StickFloat.FLOATING ? "Floating: it comes to your thumb near it" : m == StickFloat.HIDDEN ? "Hidden: anywhere on its half, drawn under your thumb"
                : m == StickFloat.SWIPE ? "Swipe: turns the camera as you swipe its half" : "Fixed: where it is drawn";
    }

    /** Games with their own layout's value: how many */
    private static String gamesLabel(int n) { return n == 0 ? "None" : n == 1 ? "1 game" : n + " games"; }

    /** Games with their own layout: each by name; open one to reset it, so it uses the layout for all games again */
    private void games() {
        java.util.List<String> ids = new java.util.ArrayList<>(GameLayouts.games(prefs().getAll()));
        if (ids.isEmpty()) {
            new dev.peanuts.ui.Sheet(this).setTitle("Games with their own layout")
                    .setMessage("None yet. In a game, Edit layout changes that game's own layout first.").setPositiveButton("OK", null).show();
            return;
        }
        String[] names = new String[ids.size()];
        for (int k = 0; k < names.length; k++) names[k] = dev.peanuts.build.BuildLogShare.gameName(this, ids.get(k));
        new dev.peanuts.ui.Sheet(this).setTitle("Games with their own layout")
                .setItems(names, (d, k) -> Ui.confirmDanger(this, "Reset " + names[k] + "'s layout?", "It uses the layout for all games again.", "Reset", () -> {
                    prefs().edit().remove(GameLayouts.key(ids.get(k))).commit();   // only that game's own layout
                    gamesRow.value(gamesLabel(GameLayouts.games(prefs().getAll()).size()));
                }))
                .setNegativeButton("Close", null).show();
    }

    /** Reset the controls: the Look and Feel rows back to ControllerSettings' defaults (their prefs removed), the layout untouched; the page is built again to show them */
    private void resetSettings() {
        SharedPreferences.Editor e = prefs().edit().remove("scale").remove("opacity").remove("fit").remove("haptics");
        for (String shift : ControllerSettings.SHIFTS) e.remove(ControllerSettings.shiftKey(shift, true)).remove(ControllerSettings.shiftKey(shift, false));
        e.commit();
        recreate();
    }

    /** A layout moved in groups by an earlier version moves over in the first game, where the picture's place is known: editing here would keep it for a guessed picture */
    private boolean oldLayoutWaits() {
        if (!preview.legacyPending()) return false;
        new dev.peanuts.ui.Sheet(this).setTitle("Start a game first")
                .setMessage("The controls you moved in an earlier version move over to the new layout the first time a game runs, because the picture's place is known only there. Edit the layout after that.")
                .setPositiveButton("OK", null).show();
        return true;
    }

    /** Hide after no touch's value */
    private static String afterLabel(int s) { return s <= 0 ? "Off" : "After " + s + " s. Tap the screen to bring it back"; }

    /** Show's value: what each choice does */
    private static String modeLabel(int m) {
        return m == TouchControls.MODE_AUTO ? "Auto: hides when you use a controller, back when it disconnects"
                : m == TouchControls.MODE_ON ? "On: also while you use a controller" : "Off: never shown";
    }

    /** The preview: the controls laid out for the game's window in landscape (so for the layout a game gets), drawn smaller, at most 480 dp wide */
    static View previewBox(Activity a, TouchControls preview) {
        android.graphics.Rect b = a.getWindowManager().getMaximumWindowMetrics().getBounds();
        int gameW = Math.max(b.width(), b.height()), gameH = Math.min(b.width(), b.height());
        preview.setPivotX(0);
        preview.setPivotY(0);
        FrameLayout box = new FrameLayout(a) {
            @Override protected void onMeasure(int ws, int hs) {
                int w = Math.min(MeasureSpec.getSize(ws), PUi.dp(getContext(), 480));
                float s = w / (float) gameW;
                preview.setScaleX(s);
                preview.setScaleY(s);
                super.onMeasure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(Math.round(gameH * s), MeasureSpec.EXACTLY));
            }
        };
        box.setContentDescription("Preview of the on-screen controller");
        box.setBackground(PUi.round(Color.BLACK, PUi.dp(a, 12), 0, 0));
        box.setClipToOutline(true);
        box.addView(preview, new FrameLayout.LayoutParams(gameW, gameH));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = android.view.Gravity.CENTER_HORIZONTAL;
        box.setLayoutParams(lp);
        return box;
    }

    // ---- Rows ----
    private LinearLayout card(LinearLayout content, String label) { return card(this, content, label); }
    static LinearLayout card(Activity a, LinearLayout content, String label) {
        PUi.add(content, PUi.section(a, label), PUi.SECTION_GAP);
        return PUi.add(content, PUi.listCard(a), 8);
    }

    private static TextView tile(PUi.Setting s) { return (TextView) s.view.getChildAt(0); }

    /** A row with its Peanuts icon, its title and the line under it */
    private PUi.Setting row(String icon, String title, String line, View.OnClickListener l) { return row(this, icon, title, line, l); }
    static PUi.Setting row(Activity a, String icon, String title, String line, View.OnClickListener l) {
        PUi.Setting s = new PUi.Setting(a, "", title, l).value(line);
        Icons.tile(tile(s), icon);
        return s;
    }

    /** A row with a switch, kept in the pref key at once; the whole row flips it */
    private PUi.Setting toggle(String icon, String title, String line, String key, boolean dflt) {
        PUi.Setting s = row(icon, title, line, null);
        s.toggle(this, prefs().getBoolean(key, dflt), (b, on) -> { prefs().edit().putBoolean(key, on).commit(); preview.reload(); });
        s.view.setOnClickListener(v -> s.toggle.toggle());
        return s;
    }

    /** A row with a slider under it, lo to hi % in steps of 5, kept in the float pref key at once (a fraction) */
    private View slider(String icon, String title, String key, float dflt, int lo, int hi) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        PUi.Setting s = row(icon, title, null, null);
        s.view.setClickable(false);
        s.view.setFocusable(false);
        SeekBar sb = new SeekBar(this);
        sb.setMax((hi - lo) / SLIDER_STEP);
        sb.setProgress(Math.round((prefs().getFloat(key, dflt) * 100 - lo) / SLIDER_STEP));
        sb.setContentDescription(title);
        Runnable value = () -> s.value((lo + sb.getProgress() * SLIDER_STEP) + " %");
        value.run();
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int v, boolean user) {
                value.run();
                if (!user) return;
                prefs().edit().putFloat(key, (lo + v * SLIDER_STEP) / 100f).commit();
                preview.reload();
            }
            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {}
        });
        box.addView(s.view);
        int p = PUi.dp(this, 8);
        sb.setPadding(sb.getPaddingLeft() + p, sb.getPaddingTop(), sb.getPaddingRight() + p, sb.getPaddingBottom() + p);
        box.addView(sb);
        return box;
    }

    /** Spacing and offset, for landscape and portrait apart: four sliders of -20 to 20 % of the screen each, kept at once */
    private void spacing() {
        int max = ControllerSettings.SHIFT_MAX;
        String[] steps = new String[2 * max + 1];
        for (int i = -max; i <= max; i++) steps[i + max] = (i > 0 ? "+" : "") + i + " %";
        dev.peanuts.ui.Sheet.Body box = new dev.peanuts.ui.Sheet.Body(this), sliders = new dev.peanuts.ui.Sheet.Body(this);
        boolean[] land = {true};
        Runnable fill = () -> {
            sliders.removeAllViews();
            for (int k = 0; k < ControllerSettings.SHIFTS.length; k++) {
                String key = ControllerSettings.shiftKey(ControllerSettings.SHIFTS[k], land[0]);
                sliders.group(dev.peanuts.ui.Sheet.slider(this, SHIFT_WORDS[k][0], steps, Math.round(prefs().getFloat(key, 0) * 100) + max,
                        SHIFT_WORDS[k][1], SHIFT_WORDS[k][2], i -> { prefs().edit().putFloat(key, (i - max) / 100f).commit(); preview.reload(); }));
            }
        };
        box.group(dev.peanuts.ui.Sheet.tabs(this, new String[] {"Landscape", "Portrait"}, 0, i -> { land[0] = i == 0; fill.run(); }));
        box.group(sliders);
        fill.run();
        PUi.sheet(this, "Spacing and offset", box).setPositiveButton("Done", null).show();
    }
}
