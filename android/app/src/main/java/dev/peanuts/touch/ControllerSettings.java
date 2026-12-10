package dev.peanuts.touch;

import java.util.List;

/**
 * The On-screen controller page's settings that change how the controls are drawn (touch_controls prefs, for every game): their defaults for a player who
 * never set them, how many controls a layout shows, and Spacing and offset, which move every centre before the controls are kept inside the view. Pure
 * Java: checked on the JVM (ControllerSettingsJvmTest).
 */
public final class ControllerSettings {
    private ControllerSettings() {}

    /** Opacity (pref "opacity", 0.1 to 1) and the overall size ("scale", 0.6 to 1.5); a value a player stored stays */
    public static final float OPACITY = 0.7f, SIZE = 1f;
    /** Fit to screen ("fit"), Snap to grid ("grid"), Vibrate on press ("haptics") and the show / hide button ("button") */
    public static final boolean FIT = true, GRID = true, HAPTICS = true, BUTTON = true;
    /** Touch beside the buttons ("beside"): a touch on no control goes to the game's touchscreen (off: nowhere) */
    public static final boolean BESIDE = true;
    /** Hide after no touch ("hide_after", seconds, AutoHide.AFTER; 0: Off) */
    public static final int HIDE_AFTER = 0;
    /** Grid size ("grid_size", dp): a dragged centre lands on a multiple of it */
    public static final int GRID_DP = 16;
    public static final int[] GRID_SIZES = {8, 12, 16, 24, 32};
    /** Swipe sensitivity ("swipe", 0.25 to 3): how far a swipe of the right stick in Swipe mode tilts it (StickFloat.swipe) */
    public static final float SWIPE = 1f;
    /** Spacing and offset: each of the four (pref spacing_x, spacing_y, offset_x, offset_y + "@landscape" or "@portrait") is -20 to 20 % of the view */
    public static final int SHIFT_MAX = 20;
    public static final String[] SHIFTS = {"spacing_x", "spacing_y", "offset_x", "offset_y"};

    /** The pref of one of SHIFTS for a view of this orientation */
    public static String shiftKey(String shift, boolean landscape) { return shift + (landscape ? "@landscape" : "@portrait"); }

    /** How many of the controls are shown */
    public static int shown(List<ControlsDoc.Control> cs) {
        int k = 0;
        for (ControlsDoc.Control c : cs) if (c.shown) k++;
        return k;
    }

    /** Buttons shown's value: "15 of 17", and that Home and Capture are off while both are */
    public static String shownLabel(List<ControlsDoc.Control> cs) {
        boolean home = false, capture = false;
        for (ControlsDoc.Control c : cs) {
            if (ControlsDoc.HOME.equals(c.kind)) home = c.shown;
            if (ControlsDoc.CAPTURE.equals(c.kind)) capture = c.shown;
        }
        return shown(cs) + " of " + cs.size() + (home || capture ? "" : ". Home and Capture are off");
    }

    /**
     * The controls with Spacing and offset applied, fractions of the view: a centre left of the middle moves left by spacingX and one right of it right
     * (negative: towards the middle), above and below the same with spacingY; then every centre moves by offsetX and offsetY (positive: right and down).
     * A centre on the middle line keeps its place there. The list itself is not changed; the view keeps the moved controls inside it afterwards
     */
    public static List<ControlsDoc.Control> shifted(List<ControlsDoc.Control> cs, float spacingX, float spacingY, float offsetX, float offsetY) {
        List<ControlsDoc.Control> out = ControlsDoc.copy(cs);
        for (ControlsDoc.Control c : out) {
            c.x += Math.signum(c.x - 0.5f) * spacingX + offsetX;
            c.y += Math.signum(c.y - 0.5f) * spacingY + offsetY;
        }
        return out;
    }
}
