package dev.peanuts.controllers;

import android.content.Context;
import android.content.SharedPreferences;
import android.view.InputDevice;

/**
 * Where each controller model's PadSetup is kept: the shared preferences "controllers", read again in the game's process when the file changed
 * (MODE_MULTI_PROCESS, as the launcher's own prefs), so a change on the Controllers page reaches a running game when it comes back to the screen.
 */
public final class PadPrefs {
    private PadPrefs() {}

    private static SharedPreferences of(Context c) {
        @SuppressWarnings("deprecation") int mode = Context.MODE_MULTI_PROCESS;
        return c.getSharedPreferences("controllers", mode);
    }

    /**
     * The model's key. A pad that AYN's mapping service re-sends on the Thor (the first external one: AYN's IDs, its own name) keeps a setup apart from the same
     * pad coming direct: its keys come through AYN's key layout instead of its own, so a set-up made on one path need not fit the other
     */
    public static String key(InputDevice d) { return PadSetup.key(d.getVendorId(), d.getProductId(), d.getName()); }

    public static PadKind kind(InputDevice d) { return PadKind.of(d.getVendorId(), d.getProductId(), d.getName(), d.isExternal()); }

    /** The model's setup, or the defaults for its kind */
    public static PadSetup get(Context c, InputDevice d) {
        String s = of(c).getString("setup:" + key(d), null);
        return s == null ? fresh(d) : PadSetup.decode(s);
    }

    /** The defaults for its kind: its layout (the Thor's own controls Nintendo's), nothing else changed */
    public static PadSetup fresh(InputDevice d) {
        PadSetup p = new PadSetup();
        p.layout = PadSetup.layoutOf(kind(d), PadView.kind(kind(d)).equals("thor"));
        return p;
    }

    public static void put(Context c, InputDevice d, PadSetup p) { of(c).edit().putString("setup:" + key(d), p.encode()).commit(); }

    public static void reset(Context c, InputDevice d) { of(c).edit().remove("setup:" + key(d)).commit(); }

    /** The parts the set-up found (keycode name to part), "" for the drawing's own (PadSetup.parts) */
    public static String parts(Context c, InputDevice d) { return of(c).getString("parts:" + key(d), ""); }
    public static void parts(Context c, InputDevice d, String s) { of(c).edit().putString("parts:" + key(d), s).commit(); }

    /** Whether a device is a controller: gamepad buttons, or a joystick with a stick */
    public static boolean gamepad(InputDevice d) {
        if (d == null || d.isVirtual()) return false;
        int s = d.getSources();
        return (s & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD || (s & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK;
    }
}
