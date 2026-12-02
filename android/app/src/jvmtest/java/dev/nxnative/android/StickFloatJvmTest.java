package dev.nxnative.android;

/** StickFloat (Sticks: Floating and Hidden, the pure rule); prints "ok" */
public final class StickFloatJvmTest {
    static void check(boolean c, String what) { if (!c) { System.err.println("FAIL: " + what); System.exit(1); } }

    // left stick, D-pad under it, A, right stick under A, L3 at the left stick's lower right as TouchControls.layout puts it (lx + diag, diag = (60 + 17 + 6) * 0.7071)
    // (pixels in an 800-wide view, as TouchControls lays them out)
    static final int[] KIND = {StickFloat.STICK, StickFloat.DPAD, 0, StickFloat.STICK, 0}, STICK = {0, 0, 0, 1, 0};
    static final float[] CX = {100, 100, 700, 700, 158.7f}, CY = {300, 450, 300, 450, 358.7f}, R = {60, 50, 25, 54, 17};
    static int pick(int[] taken, float x, float y, float mid) { return StickFloat.pick(5, KIND, STICK, CX, CY, R, taken, x, y, mid); }
    static int hit(float x, float y) { return StickFloat.hit(5, KIND, CX, CY, R, x, y); }

    public static void main(String[] a) {
        int[] free = {-1, -1}, leftHeld = {7, -1};
        // Floating (mid 0): ZONE radii around each stick
        check(pick(free, 100, 300, 0) == 0, "on the left stick's centre");
        check(pick(free, 220, 300, 0) == 0, "2 radii out: past the host's grab, inside the zone");
        check(pick(free, 100 + 60 * 2.6f, 300, 0) == -1, "past the zone");
        check(pick(free, 100, 450, 0) == -1, "on the D-pad: the host's, never floated");
        check(pick(free, 100, 386, 0) == -1, "in the stick's zone but the D-pad's grab (1.28 radii): the host gives it the D-pad");
        check(pick(free, 100, 375, 0) == 0, "in the stick's grab, past the D-pad's (1.5 radii): the stick");
        check(pick(free, 700, 300, 0) == -1, "on A");
        check(pick(free, 800, 450, 0) == 3, "near the right stick");
        check(pick(leftHeld, 100, 300, 0) == -1, "a stick held by another finger is not taken again");
        check(pick(leftHeld, 800, 450, 0) == 3, "the other stick still floats");
        check(pick(free, 400, 100, 0) == -1, "far from everything: the touchscreen's");
        check(pick(free, 158.7f, 358.7f, 0) == -1, "on L3, inside the stick's grab too: L3, the nearer control, is the host's button");
        check(pick(free, 158.7f, 358.7f, 400) == -1, "on L3 under Hidden: still L3");
        // Hidden (mid 400): each stick takes its half of the view
        check(pick(free, 390, 100, 400) == 0, "anywhere on the left half: the left stick");
        check(pick(free, 410, 100, 400) == 3, "anywhere on the right half: the right stick");
        check(pick(free, 100, 450, 400) == -1, "the D-pad still wins on its own half");
        check(pick(free, 700, 300, 400) == -1, "A still wins");
        check(pick(leftHeld, 300, 200, 400) == -1, "a second finger on a held stick's half is not taken");
        // hit: the host's own choice with the sticks where they are drawn (pick's first step; -1: the game's touchscreen)
        check(hit(100, 300) == 0, "the left stick's centre");
        check(hit(100 + 60 * 1.35f, 300) == 0, "inside the stick's grab (1.35 radii): still the stick");
        check(hit(220, 300) == -1, "2 radii out: the touchscreen's");
        check(hit(300, 200) == -1, "Hidden's open half: the touchscreen's");
        check(hit(700, 300) == 2, "A");
        check(hit(158.7f, 358.7f) == 4, "L3, nearer than the stick");
        // settle: slop 24 px, a tap at most 400 ms
        check(StickFloat.settle(0, 0, 50, false, 24, 400) == StickFloat.WAIT, "down and still: waits");
        check(StickFloat.settle(10, 10, 2000, false, 24, 400) == StickFloat.WAIT, "a resting thumb that wobbles: still waits, never times out to the touchscreen");
        check(StickFloat.settle(30, 0, 30, false, 24, 400) == StickFloat.FLOAT, "moved past slop: the stick");
        check(StickFloat.settle(0, -25, 3000, false, 24, 400) == StickFloat.FLOAT, "rested, then moved: the stick");
        check(StickFloat.settle(5, 5, 120, true, 24, 400) == StickFloat.TAP, "lifted quickly without moving: a tap for the game");
        check(StickFloat.settle(0, 0, 400, true, 24, 400) == StickFloat.TAP, "lifted at the tap limit: still a tap");
        check(StickFloat.settle(0, 0, 900, true, 24, 400) == StickFloat.NONE, "rested and lifted without moving: nothing");
        check(StickFloat.settle(40, 0, 100, true, 24, 400) == StickFloat.FLOAT, "lifted after moving past slop in one step: the stick");
        System.out.println("ok");
    }
}
