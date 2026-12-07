package dev.peanuts.online;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import dev.nxnative.android.R;
import dev.peanuts.local.LocalPage;
import dev.peanuts.ui.Feel;
import dev.peanuts.ui.PUi;
import dev.peanuts.users.UserFace;
import dev.peanuts.users.UserPictures;
import dev.peanuts.users.UsersPage;
import dev.peanuts.users.UsersPort;

/**
 * The page after a Nextendo sign-in (SPEC 3.6, boards N6 Thor and N7 phone): a full page over Settings › Users, not a pop-up. Connected: who plays online
 * now and as which account, the flag games show beside the user's name (Change), the user's games that play online (each opens its page), and Done. On a
 * wide landscape screen two panes (the words left, the user's picture and Done right); a phone held upright one column, the picture on top and Done across
 * the bottom. A second screen (the AYN Thor's) shows the user big, with one slow ring and the globe, for touch. Not connected: the same page, calm, with
 * Try again and Back.
 */
final class SignInPage {
    private SignInPage() {}

    /** The account is connected */
    static void done(Activity a, UsersPort.User u, int index, UsersPage.Sink sink, Runnable changed) {
        String username = Nextendo.username(a, u.uid);
        LocalPage p = new LocalPage(a, NextendoText.ROW, u.name, true).onBack(changed).secondScreen();   // the user big on the second screen, not dimmed
        if (!p.wide) PUi.add(p.main, picture(a, u, index, 112, false), 4, PUi.wrap());
        PUi.add(p.main, LocalPage.label(a, NextendoText.DONE_EYEBROW), p.wide ? 4 : 16);
        TextView title = PUi.text(a, NextendoText.doneTitle(u.name), 24, R.color.bn_text, 800);
        title.setAccessibilityHeading(true);
        PUi.add(p.main, title, 6);
        PUi.add(p.main, PUi.body(a, NextendoText.doneLine(u.name, username)), 6);

        LinearLayout flag = PUi.card(a);
        TextView flagTitle = PUi.text(a, flagTitle(a, u.uid), 15, R.color.bn_text, 600);
        flag.addView(flagTitle);
        PUi.add(flag, PUi.small(a, NextendoText.flagLine(u.name)), 2);
        PUi.Action change = p.button(flag, "X", NextendoText.CHANGE, PUi.Kind.TONAL, Feel.button(v -> pickFlag(a, u.uid, () -> flagTitle.setText(flagTitle(a, u.uid)))));
        change.setContentDescription(NextendoText.CHANGE + ". " + flagTitle.getText());
        PUi.add(p.main, flag, 16);

        PUi.add(p.main, LocalPage.label(a, NextendoText.READY), 18);
        LinearLayout games = LocalPage.column(a);   // filled once the library is read (off the UI thread)
        android.widget.ProgressBar ring = PUi.progress(a);
        ring.setIndeterminate(true);
        games.addView(ring, PUi.wrap());
        PUi.add(p.main, games, 6);
        new Thread(() -> {
            List<String[]> ready = ready(a);
            a.runOnUiThread(() -> {
                if (a.isFinishing() || a.isDestroyed()) return;
                games.removeAllViews();
                if (ready.isEmpty()) { games.addView(PUi.small(a, NextendoText.READY_NONE)); return; }
                LinearLayout list = PUi.listCard(a);
                for (String[] g : ready) list.addView(gameRow(a, p::close, g[0], g[1]));
                games.addView(list, PUi.fill());
            });
        }, "pn-online-ready").start();

        if (p.wide) PUi.add(p.side, picture(a, u, index, 150, true), 4, PUi.wrap());
        PUi.Action done = p.button(p.keys, "A", NextendoText.DONE, PUi.Kind.PRIMARY, Feel.button(v -> { p.close(); changed.run(); }));
        if (sink != null) sink.show("online:" + u.uid, c -> second(c, a, u, index, username, flagTitle(a, u.uid)));
        p.show(done);
    }

    /** The sign-in did not finish: why, in the player's words (NextendoText.failLine; Nextendo's own words went to the log), Try again and Back */
    static void failed(Activity a, UsersPort.User u, int index, UsersPage.Sink sink, String why, Runnable again, Runnable changed) {
        LocalPage p = new LocalPage(a, NextendoText.ROW, u.name, false).onBack(changed);
        TextView title = PUi.text(a, NextendoText.failTitle(u.name), 22, R.color.bn_text, 800);
        title.setAccessibilityHeading(true);
        PUi.add(p.main, title, 8);
        PUi.add(p.main, PUi.body(a, NextendoText.failLine(why)), 8);
        PUi.Action retry = p.button(p.keys, "A", NextendoText.TRY_AGAIN, PUi.Kind.PRIMARY, Feel.button(v -> { p.close(); again.run(); }));
        p.backButton(p.keys);
        p.show(retry);
    }

    // ---- Parts ----

    /** The user's picture with the globe badge; ring: one slow yellow ring around it that breathes once (no ring and no motion where animations are off) */
    static View picture(Context c, UsersPort.User u, int index, int sizeDp, boolean ring) { return picture(c, u, index, sizeDp, ring, true); }

    /** The same; badge false: without the globe (the account page's second screen, where the line under the name says it) */
    static View picture(Context c, UsersPort.User u, int index, int sizeDp, boolean ring, boolean badge) {
        FrameLayout f = new FrameLayout(c);
        View pic = UserFace.box(c, u.name, UserPictures.of(c.getFilesDir(), u.uid, index), sizeDp, Math.max(14, sizeDp / 7), false);
        f.addView(pic, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        if (ring) {
            View r = new View(c);
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(PUi.dp(c, Math.max(14, sizeDp / 7) + 8));
            g.setStroke(PUi.dp(c, 3), PUi.col(c, R.color.bn_banana));
            r.setBackground(g);
            r.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            int size = PUi.dp(c, sizeDp + 16);   // 8 dp around the picture, a size of its own: a plain View would take the whole width
            f.addView(r, new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
            // shortcut: follows Android's own animator switch, not Settings' Motion (its state is the ui package's); upgrade when Motion offers a public check
            if (ValueAnimator.areAnimatorsEnabled()) {
                r.setAlpha(0f);
                r.animate().alpha(1f).scaleX(1.03f).scaleY(1.03f).setDuration(900).withEndAction(() -> r.animate().scaleX(1f).scaleY(1f).alpha(0.7f).setDuration(900).start()).start();
            } else r.setAlpha(0.7f);
        }
        f.setContentDescription(u.name);
        if (!badge) return f;
        TextView globe = PUi.text(c, "", 15, R.color.bn_on_banana, 400);
        globe.setGravity(Gravity.CENTER);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(PUi.col(c, R.color.bn_banana));
        globe.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        dev.peanuts.ui.Icons.tile(globe, "globe");
        globe.setBackground(dot);   // the tile's own background is a tinted square; the badge is a round one
        int b = PUi.dp(c, Math.max(30, sizeDp / 4));
        f.addView(globe, new FrameLayout.LayoutParams(b, b, Gravity.BOTTOM | Gravity.END));
        return f;
    }

    /** The second screen: the user big, the ring and the globe, the name and the account with the flag. Nothing to press: the top screen's page has Done */
    private static View second(Context c, Activity a, UsersPort.User u, int index, String username, String flag) {
        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        int p = PUi.dp(c, 18);
        root.setPadding(p, p, p, p);
        root.addView(picture(c, u, index, 170, true), PUi.wrap());
        TextView name = PUi.text(c, u.name, 26, R.color.bn_text, 800);
        name.setGravity(Gravity.CENTER);
        PUi.add(root, name, 12, PUi.wrap());
        TextView acc = PUi.text(c, NextendoText.onNextendo(username), 15, R.color.bn_text_2, 400);
        acc.setGravity(Gravity.CENTER);
        PUi.add(root, acc, 4, PUi.wrap());
        PUi.add(root, PUi.chip(c, flag), 8, PUi.wrap());
        return root;
    }

    /** A game of the library that plays online: its icon, its name and Tested (or Not tested yet); A or a tap opens its page */
    static View gameRow(Activity a, Runnable close, String titleId, String name) {
        String chip = Nextendo.tested(titleId) ? NextendoText.TESTED : NextendoText.NOT_TESTED;
        PUi.Setting s = new PUi.Setting(a, "", name, Feel.row(v -> { close.run(); dev.nxnative.android.GamePagePort.open(a, titleId, null); })).value(chip).chevron(a);
        Bitmap icon = BitmapFactory.decodeFile(new File(dev.peanuts.PeanutsPrefs.iconsDir(a), titleId + ".png").getPath());
        if (icon != null) PUi.tileIcon((TextView) ((LinearLayout) s.view).getChildAt(0), icon);
        else UserFace.rowIcon(a, s.view, "game");
        s.view.setContentDescription(name + ". " + chip);
        return s.view;
    }

    /** The library's games whose profile has online play, {title ID, name}. Reads the app's preferences: never on the UI thread */
    static List<String[]> ready(Context c) {
        List<String[]> out = new ArrayList<>();
        for (java.util.Map.Entry<String, String> g : dev.peanuts.local.RoomBrowser.library(c).entrySet()) if (Nextendo.offered(g.getKey())) out.add(new String[] {g.getKey(), g.getValue()});
        return out;
    }

    // ---- The flag ----

    static String flagTitle(Context c, String uid) {
        String cc = Nextendo.country(c, uid);
        return cc == null ? NextendoText.FLAG_NONE : NextendoText.flagTitle(countryName(cc));
    }

    static String countryName(String cc) { return new Locale.Builder().setRegion(cc).build().getDisplayCountry(); }

    /** The flag's list: the phone's own first, then every country by its name; a pick is kept for this user (Nextendo.country). Also the account page's Change flag (AccountPage) */
    static void pickFlag(Activity a, String uid, Runnable picked) {
        String phone = Nextendo.phoneCountry(a);
        List<String[]> all = new ArrayList<>();
        for (String cc : Locale.getISOCountries()) all.add(new String[] {cc, countryName(cc)});
        Collections.sort(all, (x, y) -> x[1].compareToIgnoreCase(y[1]));
        String[] items = new String[all.size() + 1];
        items[0] = NextendoText.phoneFlag(phone == null ? null : countryName(phone));
        for (int i = 0; i < all.size(); i++) items[i + 1] = all.get(i)[1];
        AlertDialog d = new AlertDialog.Builder(a).setTitle(NextendoText.FLAG_PICK).setItems(items, (x, w) -> {
            Feel.picked(x);
            Nextendo.country(a, uid, w == 0 ? null : all.get(w - 1)[0]);
            picked.run();
        }).setNegativeButton("Cancel", null).create();
        Feel.dialog(d);
        d.show();
        if (d.getWindow() != null) dev.nxnative.android.PadFocus.watch(d.getWindow());
    }
}
