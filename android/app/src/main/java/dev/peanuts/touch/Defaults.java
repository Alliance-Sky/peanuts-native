package dev.peanuts.touch;

import java.util.ArrayList;
import java.util.List;

/**
 * The built-in layouts for a screen shape nobody placed controls on: P1 when the view is at least as wide as it is high, P2 when it is taller. Centres as
 * fractions of the view, every control at size 1; Home and Capture are there but hidden. TouchControls keeps each control inside the view and pushes apart
 * what still overlaps (a large size on a small screen), for these defaults only. Pure Java: checked on the JVM (ControlsDocJvmTest).
 */
public final class Defaults {
    private Defaults() {}

    // id, P1 (landscape) x y, P2 (portrait) x y, in ControlsDoc.IDS order
    private static final Object[][] PLACES = {
            {"zl", 0.033f, 0.169f, 0.207f, 0.838f},
            {"l", 0.033f, 0.287f, 0.069f, 0.786f},
            {"zr", 0.967f, 0.169f, 0.793f, 0.838f},
            {"r", 0.967f, 0.287f, 0.931f, 0.786f},
            {"minus", 0.033f, 0.818f, 0.401f, 0.782f},
            {"plus", 0.967f, 0.818f, 0.599f, 0.782f},
            {"stick_l", 0.095f, 0.556f, 0.216f, 0.634f},
            {"dpad", 0.245f, 0.800f, 0.216f, 0.431f},
            {"l3", 0.033f, 0.052f, 0.344f, 0.889f},
            {"a", 0.962f, 0.556f, 0.885f, 0.634f},
            {"b", 0.905f, 0.658f, 0.784f, 0.691f},
            {"x", 0.905f, 0.455f, 0.784f, 0.577f},
            {"y", 0.848f, 0.556f, 0.683f, 0.634f},
            {"stick_r", 0.755f, 0.800f, 0.784f, 0.431f},
            {"r3", 0.967f, 0.052f, 0.656f, 0.889f},
            {"home", 0.890f, 0.818f, 0.599f, 0.870f},
            {"capture", 0.110f, 0.818f, 0.401f, 0.870f},
    };

    /** P1 for a landscape view (w >= h), P2 for a portrait one */
    public static List<ControlsDoc.Control> controls(boolean landscape) {
        List<ControlsDoc.Control> out = new ArrayList<>();
        for (Object[] p : PLACES) out.add(make(p, landscape));
        return out;
    }

    /** One control as the default has it, null for an id it does not have (an added button) */
    public static ControlsDoc.Control control(String id, boolean landscape) {
        for (Object[] p : PLACES) if (p[0].equals(id)) return make(p, landscape);
        return null;
    }

    private static ControlsDoc.Control make(Object[] p, boolean landscape) {
        ControlsDoc.Control c = ControlsDoc.control((String) p[0], (Float) p[landscape ? 1 : 3], (Float) p[landscape ? 2 : 4]);
        c.shown = !ControlsDoc.HOME.equals(c.kind) && !ControlsDoc.CAPTURE.equals(c.kind);   // Home and Capture: off until the player turns them on
        return c;
    }
}
