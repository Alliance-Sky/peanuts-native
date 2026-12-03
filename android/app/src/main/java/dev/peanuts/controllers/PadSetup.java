package dev.peanuts.controllers;

import java.util.Locale;

/**
 * One controller model's own setup (the Controllers page and its set-up): the layout its face buttons are labelled in, whether A is the button labelled A
 * or the one on the right as on a Switch, its button map (the host's DM_PAD_MAP form, "" for the default), each stick's dead zone and range, and how strong
 * it rumbles. Kept per model (vendor, product, name: two of the same controller share it). Plain Java, so ControllersJvmTest checks it on the JVM.
 */
public final class PadSetup {
    public static final int UNKNOWN = 0, XBOX = 1, NINTENDO = 2, PLAYSTATION = 3;
    /** Rumble strength: off, weak, normal, strong; the factor on the game's rumble */
    public static final float[] RUMBLE = {0f, 0.5f, 1f, 1.5f};
    public static final String[] RUMBLE_NAMES = {"Off", "Weak", "Normal", "Strong"};

    public int layout = UNKNOWN;
    public boolean aByLabel = true;          // Xbox and PlayStation layouts: A is the button labelled A (or the bottom one); false: the right one, as on a Switch
    public String map = "";                  // DM_PAD_MAP form, "" for the default
    public float dzLeft = -1, dzRight = -1;  // 0..0.9; -1: the default (10 %)
    public float rangeLeft = 1, rangeRight = 1;   // 0.5..1.5
    public int rumble = 2;
    public boolean setUp;                    // the set-up ran to its end

    /** The model's key: vendor and product ID and name */
    public static String key(int vendor, int product, String name) {
        return String.format(Locale.ROOT, "%04x:%04x:%s", vendor & 0xffff, product & 0xffff, name == null ? "" : name.trim());
    }

    /** The layout a kind of controller has before any set-up */
    public static int layoutOf(PadKind k) {
        switch (k) {
            case PS4: case PS5: return PLAYSTATION;
            case SWITCH_PRO: case JOYCON: case WIIU_PRO: return NINTENDO;
            default: return XBOX;
        }
    }

    // Android's key names of the face buttons by position: top, right, bottom, left
    public static final int TOP = 0, RIGHT = 1, BOTTOM = 2, LEFT = 3;

    /**
     * The face buttons' part of the map from the set-up: src[pos] is the Android key name the controller sends for the button at each position (TOP, RIGHT,
     * BOTTOM, LEFT). By position the Switch has X on top, A right, B at the bottom, Y left; with aByLabel on an Xbox or PlayStation layout the labels decide:
     * A at the bottom, B right, X left, Y top.
     */
    public static String faceMap(String[] src, int layout, boolean aByLabel) {
        boolean label = aByLabel && (layout == XBOX || layout == PLAYSTATION);
        String[] sw = label ? new String[] {"Y", "B", "A", "X"} : new String[] {"X", "A", "B", "Y"};
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            if (src[i] == null || src[i].isEmpty()) continue;
            if (b.length() > 0) b.append(',');
            b.append(src[i]).append('=').append(sw[i]);
        }
        return b.toString();
    }

    /** The layout from the set-up's "press A": the position the controller's A is at (TOP .. LEFT), UNKNOWN for none (symbols: PlayStation) */
    public static int layoutFromA(int pos) { return pos == BOTTOM ? XBOX : pos == RIGHT ? NINTENDO : UNKNOWN; }

    public String encode() {
        return String.format(Locale.ROOT, "v1;%d;%d;%.2f;%.2f;%.2f;%.2f;%d;%d;%s", layout, aByLabel ? 1 : 0, dzLeft, dzRight, rangeLeft, rangeRight, rumble, setUp ? 1 : 0, map);
    }

    /** A stored setup; the defaults when it cannot be read */
    public static PadSetup decode(String s) {
        PadSetup p = new PadSetup();
        if (s == null || !s.startsWith("v1;")) return p;
        String[] f = s.split(";", 10);
        if (f.length < 10) return p;
        try {
            p.layout = Integer.parseInt(f[1]);
            p.aByLabel = !f[2].equals("0");
            p.dzLeft = clampDz(Float.parseFloat(f[3]));
            p.dzRight = clampDz(Float.parseFloat(f[4]));
            p.rangeLeft = clampRange(Float.parseFloat(f[5]));
            p.rangeRight = clampRange(Float.parseFloat(f[6]));
            p.rumble = Math.max(0, Math.min(3, Integer.parseInt(f[7])));
            p.setUp = f[8].equals("1");
            p.map = f[9];
        } catch (NumberFormatException e) {
            return new PadSetup();
        }
        return p;
    }

    static float clampDz(float v) { return v < 0 ? -1 : Math.min(0.9f, v); }
    static float clampRange(float v) { return v < 0.5f ? 0.5f : Math.min(1.5f, v); }

    /** The face buttons of a set-up map, swapped between by-label and by-position (the rest stays) */
    public static String remap(String map, boolean byLabel) {
        StringBuilder b = new StringBuilder();
        for (String e : map.split(",")) {
            int eq = e.indexOf('=');
            if (eq < 0) continue;
            String src = e.substring(0, eq), sw = e.substring(eq + 1);
            // by label (Xbox): A bottom, B right, X left, Y top; by position: B bottom, A right, Y left, X top
            String[] lab = {"A", "B", "X", "Y"}, pos = {"B", "A", "Y", "X"};
            for (int i = 0; i < 4; i++) if (sw.equals(byLabel ? pos[i] : lab[i])) { sw = byLabel ? lab[i] : pos[i]; break; }
            b.append(b.length() > 0 ? "," : "").append(src).append('=').append(sw);
        }
        return b.toString();
    }

    /** A dead zone as the page shows it: "10 %" for the default */
    public static String percent(float dz) { return Math.round((dz < 0 ? 0.1f : dz) * 100) + " %"; }
}
