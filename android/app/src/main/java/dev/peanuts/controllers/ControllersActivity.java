package dev.peanuts.controllers;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.hardware.input.InputManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import dev.nxnative.android.BananaBackgroundView;
import dev.nxnative.android.R;
import dev.peanuts.ui.PUi;

/**
 * Settings › Controls › Controllers, and the game menu's Controllers: the players as tabs (1 to 8), and for each the controller on it, drawn live (PadView:
 * what you press lights up, the sticks move), its type, buttons, set-up, sticks and rumble. The set-up ("press the button that lights up", SetupSteps)
 * runs on the same page. Settings are kept per controller model (PadPrefs); a running game takes them when it comes back to the screen (GameActivity).
 * Outside a game the players follow the order a game would give them: the chosen player 1, then external controllers, then the handheld's own, by id.
 */
public final class ControllersActivity extends Activity implements InputManager.InputDeviceListener {
    private static final long SETTLE_MS = 700;   // after a step, the next waits this long: one press never fills two steps

    private final Handler ui = new Handler(Looper.getMainLooper());
    private LinearLayout content;
    private InputManager im;
    private final List<InputDevice> pads = new ArrayList<>();
    private int player;            // 0..7
    private PadView live;
    private TextView hint;
    private SetupSteps wizard;     // the set-up while it runs
    private TextView wizardPrompt, wizardCount, wizardNote;
    private View wizardBar;
    private long settleUntil;
    private boolean aByLabel = true;

    public static void open(Context c) { c.startActivity(new Intent(c, ControllersActivity.class)); }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(PUi.col(this, R.color.bn_bg));
        frame.addView(new BananaBackgroundView(this), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(frame);
        content = PUi.page(this, frame, 760);
        ((View) content.getParent()).setFocusable(false);
        try {   // a controller: Settings' focus frame (PadFocus, package-private)
            java.lang.reflect.Method m = Class.forName("dev.nxnative.android.PadFocus").getDeclaredMethod("watch", android.view.Window.class);
            m.setAccessible(true);
            m.invoke(null, getWindow());
        } catch (ReflectiveOperationException | RuntimeException ignored) { }
        im = getSystemService(InputManager.class);
    }

    @Override protected void onStart() { super.onStart(); im.registerInputDeviceListener(this, ui); scan(); render(); }
    @Override protected void onStop() { im.unregisterInputDeviceListener(this); super.onStop(); }

    @Override public void onInputDeviceAdded(int id) { scan(); render(); }
    @Override public void onInputDeviceRemoved(int id) { if (wizard != null && shown() == null) wizard = null; scan(); render(); }
    @Override public void onInputDeviceChanged(int id) { }

    /** The connected controllers in the order a game gives them players */
    private void scan() {
        pads.clear();
        for (int id : im.getInputDeviceIds()) { InputDevice d = InputDevice.getDevice(id); if (PadPrefs.gamepad(d)) pads.add(d); }
        @SuppressWarnings("deprecation") String first = getSharedPreferences("launcher", Context.MODE_MULTI_PROCESS).getString("pad_first", "");
        pads.sort((a, b) -> {
            int ra = a.getDescriptor().equals(first) ? 0 : PadPrefs.kind(a) == PadKind.HANDHELD ? 2 : 1, rb = b.getDescriptor().equals(first) ? 0 : PadPrefs.kind(b) == PadKind.HANDHELD ? 2 : 1;
            return ra != rb ? Integer.compare(ra, rb) : Integer.compare(a.getId(), b.getId());
        });
    }

    private InputDevice shown() { return player < pads.size() ? pads.get(player) : null; }

    // ---- The page ----

    private void render() {
        content.removeAllViews();
        live = null;
        InputDevice d = shown();
        if (wizard != null && d != null) { renderWizard(d); return; }
        content.addView(PUi.header(this, PUi.back(this, v -> finish()), "Controllers", null));
        String[] tabs = {"1", "2", "3", "4", "5", "6", "7", "8"};
        PUi.add(content, new PUi.Segmented(this, tabs, player, i -> { player = i; render(); }), 8);
        if (d == null) { renderEmpty(); return; }
        PadSetup s = PadPrefs.get(this, d);
        PadKind k = PadPrefs.kind(d);

        LinearLayout card = PUi.add(content, PUi.card(this), 12);
        card.setPadding(PUi.dp(this, 16), PUi.dp(this, 12), PUi.dp(this, 16), PUi.dp(this, 14));
        card.addView(PUi.small(this, "Player " + (player + 1)));
        live = padView(s, d);
        card.addView(live, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, PUi.dp(this, phone() ? 180 : 200)));
        TextView name = PUi.text(this, k == PadKind.HANDHELD ? deviceName() : d.getName(), 17, R.color.bn_text, 700);
        name.setGravity(Gravity.CENTER);
        card.addView(name);
        hint = PUi.small(this, "Press anything to test it. What you press lights up.");
        hint.setGravity(Gravity.CENTER);
        card.addView(hint);
        LinearLayout row = PUi.row(this);
        row.setGravity(Gravity.CENTER);
        row.addView(PUi.button(this, "Find", PUi.Kind.TONAL, v -> find(d)), PUi.wrap());
        if (player == 0 && pads.size() > 1) row.addView(PUi.button(this, "Change", PUi.Kind.TONAL, v -> change()), PUi.wrap());
        PUi.add(card, row, 8);

        LinearLayout list = PUi.add(content, PUi.listCard(this), 12);
        list.addView(item("Controller type", k == PadKind.HANDHELD ? "Handheld, the console's own controls" : "Pro Controller", null));
        list.addView(item("Buttons", buttonsLine(s), v -> buttons(d)));
        list.addView(item("Set up", s.setUp ? "Done. Press each button once again" : "Not set up yet. Press each button once, about a minute", v -> startWizard()));
        list.addView(item("Sticks", "Dead zone " + PadSetup.percent(s.dzLeft) + " and " + PadSetup.percent(s.dzRight), v -> sticks(d)));
        list.addView(item("Rumble", PadSetup.RUMBLE_NAMES[s.rumble], v -> rumble(d)));
        list.addView(item("Motion", motionLine(d), null));
    }

    private void renderEmpty() {
        LinearLayout card = PUi.add(content, PUi.card(this), 12);
        card.setPadding(PUi.dp(this, 16), PUi.dp(this, 16), PUi.dp(this, 16), PUi.dp(this, 16));
        card.addView(PUi.text(this, "No controller", 17, R.color.bn_text, 700));
        card.addView(PUi.small(this, "Connect a controller by Bluetooth or USB, then press any button on it. Games that ask for players open the Players window when they start: "
                + "what is decided there counts for that game."));
    }

    private PadView padView(PadSetup s, InputDevice d) {
        PadView v = new PadView(this).layout(s.layout).parts(partsOf(PadPrefs.parts(this, d)));
        v.colours(PUi.col(this, R.color.bn_card_stroke), PUi.col(this, R.color.bn_tint), PUi.col(this, R.color.bn_text), PUi.col(this, R.color.bn_banana),
                PUi.col(this, R.color.bn_on_banana), PUi.col(this, R.color.bn_bg));
        return v;
    }

    private View item(String title, String value, View.OnClickListener l) {
        PUi.Setting r = new PUi.Setting(this, "", title, l);
        r.view.removeViewAt(0);   // no emoji tile
        r.value(value);
        if (l != null) r.chevron(this); else { r.view.setClickable(false); r.view.setFocusable(false); }
        return r.view;
    }

    private String buttonsLine(PadSetup s) {
        String l = s.layout == PadSetup.NINTENDO ? "Nintendo layout" : s.layout == PadSetup.PLAYSTATION ? "PlayStation layout" : "Xbox layout";
        if (s.map.isEmpty()) return l + ", the default buttons";
        return l + (s.layout == PadSetup.NINTENDO ? "" : s.aByLabel ? ", A is the button labelled A" : ", A is the right button, as on a Switch");
    }

    private String motionLine(InputDevice d) {
        boolean gyro = d.getSensorManager() != null && d.getSensorManager().getDefaultSensor(android.hardware.Sensor.TYPE_GYROSCOPE) != null;
        return gyro ? "From the controller" : player == 0 ? "From this device" : "Not on this controller";
    }

    // ---- Rows ----

    private void find(InputDevice d) {
        Vibrator v = d.getVibratorManager().getVibratorIds().length > 0 ? d.getVibratorManager().getDefaultVibrator() : null;
        if (v != null) v.vibrate(VibrationEffect.createOneShot(300, VibrationEffect.DEFAULT_AMPLITUDE));
        if (hint != null) hint.setText(v != null ? "It rumbles now." : "This controller cannot rumble.");
    }

    private void change() {
        String[] names = new String[pads.size()];
        for (int i = 0; i < names.length; i++) names[i] = PadPrefs.kind(pads.get(i)) == PadKind.HANDHELD ? deviceName() : pads.get(i).getName();
        new android.app.AlertDialog.Builder(this).setTitle("Player 1").setItems(names, (x, w) -> {
            @SuppressWarnings("deprecation") int mode = Context.MODE_MULTI_PROCESS;
            getSharedPreferences("launcher", mode).edit().putString("pad_first", pads.get(w).getDescriptor()).commit();   // as the in-game panel's Player 1
            scan(); render();
        }).setNegativeButton("Cancel", null).show();
    }

    private void buttons(InputDevice d) {
        PadSetup s = PadPrefs.get(this, d);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(PUi.body(this, buttonsLine(s) + "."));
        if (s.layout != PadSetup.NINTENDO) {
            box.addView(PUi.small(this, "In games, A is"));
            box.addView(new PUi.Segmented(this, new String[] {"The button labelled A", "The right one, like a Switch"}, s.aByLabel ? 0 : 1, i -> {
                PadSetup t = PadPrefs.get(this, d); t.aByLabel = i == 0; aByLabel = t.aByLabel;
                if (t.setUp && t.map.length() > 0) t.map = PadSetup.remap(t.map, t.aByLabel);
                PadPrefs.put(this, d, t);
            }));
        }
        PUi.sheet(this, "Buttons", box).setPositiveButton("Set up", (x, w) -> startWizard())
                .setNeutralButton("Reset", (x, w) -> { PadPrefs.reset(this, d); PadPrefs.parts(this, d, ""); render(); })
                .setNegativeButton("Close", (x, w) -> render()).show();
    }

    private void sticks(InputDevice d) {
        PadSetup s = PadPrefs.get(this, d);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(PUi.small(this, "Let go of the stick: the yellow circle should just hold it. A bigger circle stops drift, a smaller one reacts sooner. "
                + "Range: a stick that never reaches its edge gets full tilt sooner."));
        box.addView(slider("Left stick dead zone", s.dzLeft < 0 ? 10 : Math.round(s.dzLeft * 100), 0, 40, v -> { PadSetup t = PadPrefs.get(this, d); t.dzLeft = v / 100f; PadPrefs.put(this, d, t); }));
        box.addView(slider("Right stick dead zone", s.dzRight < 0 ? 10 : Math.round(s.dzRight * 100), 0, 40, v -> { PadSetup t = PadPrefs.get(this, d); t.dzRight = v / 100f; PadPrefs.put(this, d, t); }));
        box.addView(slider("Left stick range", Math.round(s.rangeLeft * 100), 70, 130, v -> { PadSetup t = PadPrefs.get(this, d); t.rangeLeft = v / 100f; PadPrefs.put(this, d, t); }));
        box.addView(slider("Right stick range", Math.round(s.rangeRight * 100), 70, 130, v -> { PadSetup t = PadPrefs.get(this, d); t.rangeRight = v / 100f; PadPrefs.put(this, d, t); }));
        PUi.sheet(this, "Sticks", box).setPositiveButton("Done", (x, w) -> render()).setOnCancelListener(x -> render()).show();
    }

    private View slider(String label, int value, int min, int max, java.util.function.IntConsumer set) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, PUi.dp(this, 10), 0, 0);
        TextView t = PUi.body(this, label + ": " + value + " %");
        col.addView(t);
        SeekBar b = new SeekBar(this);
        b.setMax(max - min);
        b.setProgress(value - min);
        b.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) { t.setText(label + ": " + (p + min) + " %"); if (user) set.accept(p + min); }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        col.addView(b);
        return col;
    }

    private void rumble(InputDevice d) {
        PadSetup s = PadPrefs.get(this, d);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(new PUi.Segmented(this, PadSetup.RUMBLE_NAMES, s.rumble, i -> { PadSetup t = PadPrefs.get(this, d); t.rumble = i; PadPrefs.put(this, d, t); test(d, i); }));
        PUi.sheet(this, "Rumble", box).setPositiveButton("Done", (x, w) -> render()).setOnCancelListener(x -> render()).show();
    }

    private void test(InputDevice d, int level) {
        Vibrator v = d.getVibratorManager().getVibratorIds().length > 0 ? d.getVibratorManager().getDefaultVibrator() : null;
        if (v != null && level > 0) v.vibrate(VibrationEffect.createOneShot(250, Math.min(255, Math.round(170 * PadSetup.RUMBLE[level]))));
    }

    // ---- The set-up ----

    private void startWizard() { wizard = new SetupSteps(); aByLabel = PadPrefs.get(this, shown()).aByLabel; settleUntil = SystemClock.uptimeMillis() + SETTLE_MS; render(); }

    private void renderWizard(InputDevice d) {
        PadSetup s = PadPrefs.get(this, d);
        content.addView(PUi.header(this, PUi.back(this, v -> { wizard = null; render(); }), "Set up " + (PadPrefs.kind(d) == PadKind.HANDHELD ? deviceName() : d.getName()), null));
        wizardCount = PUi.small(this, "");
        content.addView(wizardCount);
        wizardBar = new View(this);
        PUi.add(content, wizardBar, 6, new LinearLayout.LayoutParams(0, PUi.dp(this, 5)));
        live = padView(s, d);
        live.layout(wizard.at() > SetupSteps.LAYOUT_STEP ? wizard.layout() : PadSetup.UNKNOWN);
        PUi.add(content, live, 8, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, PUi.dp(this, phone() ? 220 : 200)));
        wizardPrompt = PUi.text(this, "", 21, R.color.bn_text, 700);
        wizardPrompt.setGravity(Gravity.CENTER);
        wizardPrompt.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        PUi.add(content, wizardPrompt, 8);
        wizardNote = PUi.small(this, "");
        wizardNote.setGravity(Gravity.CENTER);
        PUi.add(content, wizardNote, 4);
        LinearLayout row = PUi.row(this);
        row.setGravity(Gravity.CENTER);
        // touch only: every controller press is an answer here
        Button back = PUi.button(this, "Back", PUi.Kind.TONAL, v -> { if (wizard.at() == 0) { wizard = null; render(); } else { wizard.back(); step(); } });
        Button skip = PUi.button(this, "Skip", PUi.Kind.TONAL, v -> { wizard.skip(); step(); });
        Button sym = PUi.button(this, "It has symbols, no letters", PUi.Kind.TONAL, v -> { wizard.symbols(); step(); });
        Button cancel = PUi.button(this, "Cancel", PUi.Kind.QUIET, v -> { wizard = null; render(); });
        for (Button b : new Button[] {back, skip, sym, cancel}) { b.setFocusable(false); row.addView(b, PUi.wrap()); }
        sym.setTag("symbols");
        PUi.add(content, row, 12);
        step();
    }

    /** Shows the current step (or the end) */
    private void step() {
        if (wizard == null || live == null) return;
        if (wizard.done()) { finishWizard(); return; }
        live.layout(wizard.at() > SetupSteps.LAYOUT_STEP ? wizard.layout() : PadSetup.UNKNOWN);
        String part = wizard.step().part;
        live.pulse(part.isEmpty() ? null : part);
        wizardPrompt.setText(wizard.prompt());
        wizardNote.setText(wizard.at() == SetupSteps.LAYOUT_STEP ? "So Peanuts knows where your controller has its A." : "Hold B for two seconds to cancel.");
        wizardCount.setText((wizard.at() + 1) + " of " + wizard.count());
        wizardBar.setBackground(PUi.round(PUi.col(this, R.color.bn_banana), PUi.dp(this, 3), 0, 0));
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) wizardBar.getLayoutParams();
        lp.width = Math.max(PUi.dp(this, 6), Math.round(content.getWidth() * (wizard.at() + 1f) / wizard.count()));
        wizardBar.setLayoutParams(lp);
        View sym = content.findViewWithTag("symbols");
        if (sym != null) sym.setVisibility(wizard.at() == SetupSteps.LAYOUT_STEP ? View.VISIBLE : View.GONE);
        settleUntil = SystemClock.uptimeMillis() + SETTLE_MS;
    }

    private void finishWizard() {
        InputDevice d = shown();
        if (d != null) {
            PadSetup s = PadPrefs.get(this, d);
            s.layout = wizard.layout() == PadSetup.UNKNOWN ? s.layout : wizard.layout();
            s.aByLabel = aByLabel;
            s.map = wizard.map(aByLabel);
            s.setUp = true;
            PadPrefs.put(this, d, s);
            PadPrefs.parts(this, d, wizard.parts());
        }
        int found = wizard.found(), all = wizard.count();
        wizard = null;
        render();
        if (hint != null) hint.setText("All set: " + found + " of " + all + " found. Try it: what you press lights up.");
    }

    // ---- Input: the shown controller lights its drawing; during the set-up every press is an answer ----

    private long bHeldSince;

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        InputDevice d = shown();
        boolean mine = d != null && e.getDeviceId() == d.getId();
        if (mine && live != null) live.key(e);
        if (wizard != null && mine) {
            if (e.getKeyCode() == KeyEvent.KEYCODE_BUTTON_B || e.getKeyCode() == KeyEvent.KEYCODE_BACK) {   // held two seconds: cancel
                if (e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) bHeldSince = SystemClock.uptimeMillis();
                if (e.getAction() == KeyEvent.ACTION_DOWN && bHeldSince > 0 && SystemClock.uptimeMillis() - bHeldSince > 2000) { wizard = null; bHeldSince = 0; render(); return true; }
            }
            if (e.getAction() == KeyEvent.ACTION_UP && e.getRepeatCount() == 0) answer(KeyEvent.keyCodeToString(e.getKeyCode()).replace("KEYCODE_", ""));
            return true;
        }
        if (e.getKeyCode() == KeyEvent.KEYCODE_BUTTON_B && e.getAction() == KeyEvent.ACTION_UP) { onBackPressed(); return true; }   // B is Back, as on Settings
        return super.dispatchKeyEvent(e);
    }

    private final float[] lastAxis = new float[64];

    @Override public boolean dispatchGenericMotionEvent(MotionEvent e) {
        InputDevice d = shown();
        if (d != null && e.getDeviceId() == d.getId() && (e.getSource() & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK) {
            if (live != null) live.motion(e);
            if (wizard != null) {
                String a = axisPushed(e);
                if (a != null) answer(a);
                return true;
            }
        }
        return super.dispatchGenericMotionEvent(e);
    }

    /** The axis pushed past half that was not before (a stick, a trigger as BUTTON_L2 / R2, the hat as DPAD_*), else null */
    private String axisPushed(MotionEvent e) {
        int[] ax = {MotionEvent.AXIS_X, MotionEvent.AXIS_Y, MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ, MotionEvent.AXIS_RX, MotionEvent.AXIS_RY,
                MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_BRAKE, MotionEvent.AXIS_GAS, MotionEvent.AXIS_HAT_X, MotionEvent.AXIS_HAT_Y};
        String out = null;
        for (int a : ax) {
            float v = e.getAxisValue(a), was = lastAxis[a];
            lastAxis[a] = v;
            if (Math.abs(v) <= 0.6f || Math.abs(was) > 0.6f || out != null) continue;
            if (a == MotionEvent.AXIS_LTRIGGER || a == MotionEvent.AXIS_BRAKE) out = "BUTTON_L2";
            else if (a == MotionEvent.AXIS_RTRIGGER || a == MotionEvent.AXIS_GAS) out = "BUTTON_R2";
            else if (a == MotionEvent.AXIS_HAT_X) out = v < 0 ? "DPAD_LEFT" : "DPAD_RIGHT";
            else if (a == MotionEvent.AXIS_HAT_Y) out = v < 0 ? "DPAD_UP" : "DPAD_DOWN";
            else out = MotionEvent.axisToString(a) + (v > 0 ? "+" : "-");
        }
        return out;
    }

    private void answer(String src) {
        if (wizard == null || SystemClock.uptimeMillis() < settleUntil) return;
        String why = wizard.take(src);
        if (why == null) step();
        else if (!why.isEmpty() && wizardNote != null) wizardNote.setText(why);
    }

    // ---- Small helpers ----

    private boolean phone() { return getResources().getConfiguration().smallestScreenWidthDp < 600; }

    private static String deviceName() {
        String maker = android.os.Build.MANUFACTURER == null ? "" : android.os.Build.MANUFACTURER.trim(), model = android.os.Build.MODEL == null ? "" : android.os.Build.MODEL.trim();
        if (model.isEmpty()) return "This device";
        return maker.isEmpty() || model.toLowerCase(java.util.Locale.ROOT).startsWith(maker.toLowerCase(java.util.Locale.ROOT)) ? model : maker + " " + model;
    }

    /** "BUTTON_A=south,BUTTON_B=east" to keycodes */
    static Map<Integer, String> partsOf(String s) {
        Map<Integer, String> m = new HashMap<>();
        if (s == null || s.isEmpty()) return null;
        for (String e : s.split(",")) {
            int eq = e.indexOf('=');
            if (eq < 0) continue;
            int k = KeyEvent.keyCodeFromString("KEYCODE_" + e.substring(0, eq));
            if (k != KeyEvent.KEYCODE_UNKNOWN) m.put(k, e.substring(eq + 1));
        }
        return m;
    }
}
