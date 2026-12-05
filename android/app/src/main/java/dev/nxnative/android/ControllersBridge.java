package dev.nxnative.android;

import android.app.AlertDialog;
import android.content.Context;
import android.view.Window;

/** What the Controllers page (dev.peanuts.controllers) needs of this package, as CrtBridge: Prefs and PadFocus are package-private */
public final class ControllersBridge {
    private ControllersBridge() {}

    /** Settings' focus frame for a controller on every focused view of the window */
    public static void watch(Window w) { PadFocus.watch(w); }

    /** A dialog that works with a controller: B cancels, the focus frame shows */
    public static AlertDialog.Builder dialog(Context c) { return new PadFocus.Builder(c); }

    /** Rumble in every game (a game can still turn it off for itself) */
    public static boolean rumble(Context c) { return Prefs.rumble(c); }
    public static void rumble(Context c, boolean on) { Prefs.rumbleDefault(c, on); }

    /** The Button mapping a controller's own buttons go over (DM_PAD_MAP's form): the game's own, else (titleId null) Settings' */
    public static String padMap(Context c, String titleId) { return titleId == null ? Prefs.padMap(c) : Prefs.padMap(c, titleId); }

    /** The in-game panel's Player 1: the chosen controller's descriptor, "" for automatic */
    public static String padFirst(Context c) { return Prefs.padFirst(c); }
    public static void padFirst(Context c, String key) { Prefs.padFirst(c, key); }
}
