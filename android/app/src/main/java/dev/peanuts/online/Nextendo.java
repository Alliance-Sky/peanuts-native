package dev.peanuts.online;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Online play on Nextendo Network, the account side (peanuts/docs/PLAY-TOGETHER.md, contract 2): what the frontend asks ({@link #status}, {@link #signIn},
 * {@link #signOut}, {@link #CONSENT}) and what a start takes ({@link #prepare} in the launcher, {@link #envLines} for PlayMode). No UI here. Written from
 * Nextendo's public integration guide (wiki.nextendo.network/integration and /developers):
 * <ul>
 * <li>One account per Peanuts user, kept encrypted by NextendoStore. Sign-in is OAuth 2.0 with PKCE in a browser tab on nextendo.network (the password is
 *     only ever typed there), back to a loopback port this app opens for it; Nextendo accepts any port of the registered http://127.0.0.1/callback. Scopes:
 *     game.matchmaking (the game token) and identity (the account's name). Every call sends the build's client ID.</li>
 * <li>Tokens: the access token lasts an hour and is never kept; the refresh token lasts 30 days and is replaced at each use; the game token (nx2) lasts 24
 *     hours and is opaque. A start gets it only with 4 hours left. Every refresh runs in the launcher's process, one at a time; the game's process only
 *     reads. After each game token the account's state is asked (/api/online-status: e-mail, Discord, suspended), so the frontend can say why before a game
 *     fails. A 429 is honoured: nothing is asked before its Retry-After. Sign-out revokes at Nextendo.</li>
 * <li>Versions come from Nextendo's signed game catalog (NextendoCatalog); whether Peanuts plays a game online at all from its profile (online_play row).</li>
 * </ul>
 */
public final class Nextendo {
    private Nextendo() {}

    static final String TAG = "peanuts-online";
    static final String BASE = "https://nextendo.network", SCOPES = "game.matchmaking identity", CALLBACK = "/callback";
    private static final String CLIENT_ID = dev.nxnative.android.BuildConfig.NEXTENDO_CLIENT_ID;
    private static final int HTTP_MS = 20_000, BROWSER_MS = 5 * 60_000;
    private static final long RENEW_BELOW_MS = 12 * 3600_000L;
    private static final Handler UI = new Handler(Looper.getMainLooper());
    private static final AtomicBoolean busy = new AtomicBoolean();
    private static final Object ACCOUNTS = new Object();   // every write of a record, and every refresh, under this

    /** What the frontend shows before the first sign-in on a device (its words: NextendoText.NOTICE) */
    public static final String CONSENT = String.join(" ", NextendoText.NOTICE);

    // ---- signIn's answers (done gets null when signed in) ----
    public static final String CANCELLED = "cancelled", NO_APPLICATION = "no_application", BUSY = "busy", TIMEOUT = "timeout", DENIED = "denied",
            MISMATCH = "mismatch", NO_TOKENS = "no_tokens", NO_GAME_TOKEN = "no_game_token", NETWORK = "network";

    // ---- What the frontend asks ----

    /** The build carries a Nextendo application (-PnxNextendoClientId) */
    public static boolean configured() { return !CLIENT_ID.isEmpty(); }

    /** Whether uid is a Peanuts user's ID (Settings › Users: 32 hex digits): the only names an account is kept under */
    public static boolean user(String uid) { return uid != null && uid.matches("[0-9a-f]{32}"); }

    /** The user has a Nextendo account here (a refresh token is kept) */
    public static boolean signedIn(Context c, String uid) { return !NextendoStore.read(c, uid).optString("refresh").isEmpty(); }

    /** The user's sign-in ran out (Nextendo refused the refresh token: unused 30 days, or the access removed there); the account's name is still known */
    public static boolean expired(Context c, String uid) { JSONObject r = NextendoStore.read(c, uid); return r.optString("refresh").isEmpty() && !r.optString("name").isEmpty(); }

    /** The account's Nextendo name, kept from the game tokens: its stable label (games show the Settings › Users name). "" not known yet, null signed out */
    public static String username(Context c, String uid) {
        JSONObject r = NextendoStore.read(c, uid);
        if (r.optString("refresh").isEmpty() && r.optString("name").isEmpty()) return null;
        return r.optString("name");
    }

    /** Nextendo's last word on the account (Discord not linked or e-mail not verified, suspended), null when none */
    public static OnlineStatus.Reason refused(Context c, String uid) {
        String w = NextendoStore.read(c, uid).optString("refused");
        try { return w.isEmpty() ? null : OnlineStatus.Reason.valueOf(w); } catch (IllegalArgumentException e) { return null; }
    }

    /** The flag games show beside the user's name (PN_NEXTENDO_COUNTRY): the one the user chose, else the phone's; null when neither is known */
    public static String country(Context c, String uid) {
        String cc = NextendoStore.read(c, uid).optString("country");
        return cc.matches("[A-Z]{2}") ? cc : phoneCountry(c);
    }
    /** Chooses the user's flag; null goes back to the phone's. Kept with the account (a user without one keeps nothing) */
    public static void country(Context c, String uid, String cc) {
        if (!user(uid)) return;
        synchronized (ACCOUNTS) {
            JSONObject r = NextendoStore.read(c, uid);
            if (r.length() == 0) return;
            try { if (cc != null && cc.matches("[A-Z]{2}")) r.put("country", cc); else r.remove("country"); NextendoStore.write(c, uid, r); }
            catch (Exception e) { Log.w(TAG, "flag not kept: " + e.getClass().getSimpleName()); }
        }
    }
    /** The phone's country: its SIM's, else the mobile network's, else the region setting's (roaming keeps the home flag) */
    public static String phoneCountry(Context c) {
        String sim = null, net = null;
        try {
            android.telephony.TelephonyManager t = c.getSystemService(android.telephony.TelephonyManager.class);
            if (t != null) { sim = t.getSimCountryIso(); net = t.getNetworkCountryIso(); }
        } catch (RuntimeException e) { Log.w(TAG, "the phone's country: " + e.getClass().getSimpleName()); }
        return OnlineStatus.country(sim, net, java.util.Locale.getDefault().getCountry());
    }

    /** Remembers the installed version of a game (a read of its pack and profile, off the UI thread): status compares it with the catalog */
    public static void installed(Context c, String titleId, String version) { NextendoStore.installed(c, titleId, version); }

    /** Whether a start of the title goes online as the user, and why not. Reads only what is kept (no network): fine on the UI thread */
    public static OnlineStatus status(Context c, String uid, String titleId) {
        JSONObject r = NextendoStore.read(c, uid);
        NextendoCatalog.Catalog cat = NextendoCatalog.read(c);
        JSONObject game = r.optJSONObject("game");
        long left = game == null ? 0 : Math.max(0, game.optLong("until") - System.currentTimeMillis());
        OnlineStatus.Reason refused = null;
        try { if (!r.optString("refused").isEmpty()) refused = OnlineStatus.Reason.valueOf(r.optString("refused")); } catch (IllegalArgumentException ignored) { /* an older word */ }
        return OnlineStatus.decide(configured(), !r.optString("refresh").isEmpty(), onlinePlay(titleId), cat != null, NextendoCatalog.game(cat, titleId),
                NextendoStore.installed(c, titleId), left, refused);
    }

    /** Whether Peanuts plays the game online at all: its profile has an online_play row (the game page's area, the quick menu's card) */
    public static boolean offered(String titleId) { String v = onlinePlay(titleId).trim(); return !v.isEmpty() && !v.equals("0"); }
    /** Whether its online_play row says tested (the Tested chip; else Not tested yet) */
    public static boolean tested(String titleId) { return onlinePlay(titleId).trim().toLowerCase(java.util.Locale.ROOT).startsWith("tested"); }

    /** The game's profile row online_play (Profile.onlinePlay, upstream's class: read as dev.peanuts.local.LdnGames reads local_play); "" without one */
    static String onlinePlay(String titleId) {
        if (titleId == null) return "";
        try {
            java.lang.reflect.Method m = Class.forName("dev.nxnative.android.Profile").getDeclaredMethod("of", String.class);
            m.setAccessible(true);
            Object p = m.invoke(null, titleId.toUpperCase(java.util.Locale.ROOT));
            if (p == null) return "";
            java.lang.reflect.Field f = p.getClass().getDeclaredField("onlinePlay");
            f.setAccessible(true);
            Object v = f.get(p);
            return v == null ? "" : v.toString();
        } catch (Throwable t) { return ""; }
    }

    // ---- A start ----

    /**
     * The launcher, before a start and whenever it comes to the front: the catalog when it is due, and the user's game token when less than 12 hours of it
     * are left (with the account's state after it). done gets the title's status on the UI thread. Outside the launcher's process nothing is asked
     */
    public static void prepare(Context c, String uid, String titleId, Consumer<OnlineStatus> done) {
        Context app = c.getApplicationContext();
        NextendoCatalog.Catalog cat = NextendoCatalog.read(app);
        JSONObject r = NextendoStore.read(app, uid), game = r.optJSONObject("game");
        boolean catalogDue = configured() && (cat == null || cat.due(System.currentTimeMillis()));
        boolean tokenDue = !r.optString("refresh").isEmpty() && (game == null || game.optLong("until") - System.currentTimeMillis() < RENEW_BELOW_MS);
        if (!launcherProcess(app) || (!catalogDue && !tokenDue) || waiting(app) || !busy.compareAndSet(false, true)) {
            OnlineStatus s = status(app, uid, titleId);
            UI.post(() -> done.accept(s));
            return;
        }
        new Thread(() -> {
            try {
                if (catalogDue) fetchCatalog(app);
                if (tokenDue) synchronized (ACCOUNTS) { String access = refresh(app, uid); if (access != null) gameToken(app, uid, access); }
            } catch (Exception e) {
                Log.w(TAG, "renewing: " + e.getClass().getSimpleName());
            } finally {
                busy.set(false);
            }
            OnlineStatus s = status(app, uid, titleId);
            UI.post(() -> done.accept(s));
        }, "nextendo-renew").start();
    }

    /**
     * A start's lines (contract 1: PlayMode writes them, dm/peanuts/net reads them): PN_ONLINE=1 and the user's account, only when {@link #status} is
     * available. Otherwise none: the start is offline. Reads only what is kept (the game's process calls it)
     */
    public static List<String> envLines(Context c, String uid, String titleId) {
        List<String> out = new ArrayList<>();
        OnlineStatus s = status(c, uid, titleId);
        if (!s.available()) return out;
        JSONObject game = NextendoStore.read(c, uid).optJSONObject("game");
        if (game == null || game.optString("nx2").isEmpty() || game.optLong("pid") == 0) return out;
        out.add(OnlineEnv.ONLINE + "=1");
        out.add(OnlineEnv.PID + "=" + game.optLong("pid"));
        out.add(OnlineEnv.TOKEN + "=" + game.optString("nx2"));
        String cc = country(c, uid);
        if (cc != null) out.add(OnlineEnv.COUNTRY + "=" + cc);
        return out;
    }

    // ---- Sign in and out ----

    private static volatile ServerSocket listening;   // the sign-in's loopback while it waits for the browser
    private static volatile boolean cancelled;

    /**
     * The sign-in for a user: Nextendo's page in a browser tab, the answer on a loopback port, then the tokens. done gets null (signed in) or one of the
     * answers above (NO_GAME_TOKEN with ":" and the reason when Nextendo gave a reason), on the UI thread
     */
    public static void signIn(Activity a, String uid, Consumer<String> done) {
        if (!configured()) { done.accept(NO_APPLICATION); return; }
        if (!user(uid) || !launcherProcess(a)) { done.accept(MISMATCH); return; }
        if (!busy.compareAndSet(false, true)) { done.accept(BUSY); return; }
        cancelled = false;
        Context app = a.getApplicationContext();
        new Thread(() -> {
            String why;
            try { why = runSignIn(a, app, uid); }
            catch (IOException e) { why = NETWORK; Log.w(TAG, "sign-in: " + e.getClass().getSimpleName()); }
            catch (Exception e) { why = NETWORK; Log.w(TAG, "sign-in: " + e.getClass().getSimpleName()); }
            finally { busy.set(false); listening = null; }
            String answer = why;
            UI.post(() -> done.accept(answer));
        }, "nextendo-signin").start();
    }

    /** Whether a sign-in still waits for the browser's answer */
    public static boolean waitingForBrowser() { return listening != null; }

    /** Ends a sign-in that still waits for the browser (the player came back without signing in): its done gets CANCELLED. Nothing once the answer came */
    public static void cancelSignIn() {
        ServerSocket s = listening;
        if (s == null) return;
        cancelled = true;
        try { s.close(); } catch (IOException e) { Log.w(TAG, "cancel: " + e.getClass().getSimpleName()); }
    }

    /** Forgets the user's account here and revokes its sign-in at Nextendo (in the background; Nextendo always answers 200) */
    public static void signOut(Context c, String uid) {
        if (!user(uid)) return;
        Context app = c.getApplicationContext();
        String refresh;
        synchronized (ACCOUNTS) {
            refresh = NextendoStore.read(app, uid).optString("refresh");
            try { NextendoStore.write(app, uid, new JSONObject()); } catch (IOException e) { Log.w(TAG, "sign-out: " + e.getMessage()); }
        }
        if (!refresh.isEmpty()) new Thread(() -> {
            try { call(app, "POST", "/api/oauth/revoke", null, "token=" + enc(refresh) + "&token_type_hint=refresh_token&client_id=" + enc(CLIENT_ID)); }
            catch (Exception e) { Log.w(TAG, "revoke: " + e.getClass().getSimpleName()); }
        }, "nextendo-revoke").start();
    }

    private static String runSignIn(Activity a, Context app, String uid) throws Exception {
        SecureRandom rnd = new SecureRandom();
        String verifier = b64(bytes(rnd, 48)), state = b64(bytes(rnd, 18));
        String challenge = b64(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        try (ServerSocket server = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))) {
            server.setSoTimeout(BROWSER_MS);
            String redirect = "http://127.0.0.1:" + server.getLocalPort() + CALLBACK;
            Uri page = Uri.parse(BASE + "/api/oauth/authorize").buildUpon()
                    .appendQueryParameter("response_type", "code").appendQueryParameter("client_id", CLIENT_ID)
                    .appendQueryParameter("redirect_uri", redirect).appendQueryParameter("scope", SCOPES).appendQueryParameter("state", state)
                    .appendQueryParameter("code_challenge", challenge).appendQueryParameter("code_challenge_method", "S256").build();
            UI.post(() -> { try { a.startActivity(browser(page)); } catch (RuntimeException e) { Log.w(TAG, "no browser: " + e.getClass().getSimpleName()); cancelSignIn(); } });
            Uri answer = null;
            while (answer == null) {
                listening = server;
                Socket s;
                try { s = server.accept(); }
                catch (SocketTimeoutException e) { return TIMEOUT; }
                catch (SocketException e) { if (cancelled) return CANCELLED; throw e; }
                finally { listening = null; }
                try { answer = answer(s, state, app.getPackageName()); } finally { s.close(); }
            }
            if (answer.getQueryParameter("error") != null) { Log.i(TAG, "sign-in refused on Nextendo's page: " + answer.getQueryParameter("error")); return DENIED; }
            if (!state.equals(answer.getQueryParameter("state")) || answer.getQueryParameter("code") == null) return MISMATCH;
            synchronized (ACCOUNTS) {
                Reply t = call(app, "POST", "/api/oauth/token", null, "grant_type=authorization_code&code=" + enc(answer.getQueryParameter("code"))
                        + "&client_id=" + enc(CLIENT_ID) + "&redirect_uri=" + enc(redirect) + "&code_verifier=" + enc(verifier));
                if (t.code != 200 || t.json == null || t.json.optString("refresh_token").isEmpty() || t.json.optString("access_token").isEmpty()) {
                    Log.w(TAG, "the code exchange was refused (HTTP " + t.code + " " + t.word() + ")");
                    return NO_TOKENS;
                }
                JSONObject rec = NextendoStore.read(app, uid);
                rec.put("refresh", t.json.getString("refresh_token"));
                rec.remove("refused");
                NextendoStore.write(app, uid, rec);
                String why = gameToken(app, uid, t.json.getString("access_token"));
                NextendoCatalog.Catalog cat = NextendoCatalog.read(app);
                if (cat == null || cat.due(System.currentTimeMillis())) fetchCatalog(app);   // the first sign-in on a device: the versions for the games' pages
                return why == null ? null : NO_GAME_TOKEN + ":" + why;
            }
        }
    }

    /** Reads the browser's request: the answer's URI for /callback (after Peanuts' own page), null for anything else (/favicon.ico) */
    private static Uri answer(Socket s, String state, String pkg) throws IOException {
        s.setSoTimeout(10_000);
        InputStream in = s.getInputStream();
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        for (int b; (b = in.read()) >= 0 && b != '\n' && line.size() < 8192; ) line.write(b);
        String[] req = line.toString("US-ASCII").trim().split(" ");
        Uri u = req.length > 1 && req[1].startsWith("/") ? Uri.parse("http://127.0.0.1" + req[1]) : null;
        boolean back = u != null && CALLBACK.equals(u.getPath());
        boolean ok = back && u.getQueryParameter("code") != null && state.equals(u.getQueryParameter("state"));
        byte[] body = (back ? Nextendo.page(ok, pkg) : "").getBytes(StandardCharsets.UTF_8);
        OutputStream out = s.getOutputStream();
        out.write(((back ? "HTTP/1.1 200 OK" : "HTTP/1.1 404 Not Found") + "\r\nContent-Type: text/html; charset=utf-8\r\nCache-Control: no-store\r\nContent-Length: "
                + body.length + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
        return back ? u : null;
    }

    /** The browser's page at the end: what happened, in Peanuts' look, and Back to Peanuts (a link to the app's own launcher entry, for the player's tap) */
    static String page(boolean ok, String pkg) {
        String back = "intent:#Intent;action=android.intent.action.MAIN;category=android.intent.category.LAUNCHER;package=" + pkg + ";end";
        return "<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                + "<title>Peanuts</title><style>html,body{height:100%;margin:0}body{display:flex;align-items:center;justify-content:center;"
                + "background:#14110d;color:#f4eedf;font:16px/1.5 system-ui,sans-serif}div{max-width:26em;padding:2em;text-align:center}"
                + "h1{font-size:1.5em;margin:0 0 .4em}p{color:#c9bfa6;margin:0 0 1.6em}a{display:inline-block;padding:.8em 1.8em;border-radius:2em;"
                + "background:#ffd43b;color:#3b2611;font-weight:700;text-decoration:none}</style></head><body><div>"
                + (ok ? "<h1>Signed in to Nextendo</h1><p>Peanuts finishes the sign-in now. You can go back.</p>"
                      : "<h1>The sign-in didn't finish</h1><p>Nothing changed. Go back to Peanuts to try again.</p>")
                + "<a href=\"" + back + "\">Back to Peanuts</a></div></body></html>";
    }

    /** Nextendo's page in a Custom Tab where the browser has one (the protocol's own extras: no library), else the browser as it is */
    static Intent browser(Uri page) {
        Intent i = new Intent(Intent.ACTION_VIEW, page);
        Bundle b = new Bundle();
        b.putBinder("android.support.customtabs.extra.SESSION", null);
        i.putExtras(b);
        i.putExtra("androidx.browser.customtabs.extra.SHARE_STATE", 2);   // no share button on a sign-in page
        return i;
    }

    // ---- Tokens (callers hold ACCOUNTS) ----

    /** A fresh access token from the user's refresh token (which Nextendo replaces); null when there is none or Nextendo refused it (then: expired) */
    private static String refresh(Context app, String uid) throws Exception {
        JSONObject rec = NextendoStore.read(app, uid);
        String rt = rec.optString("refresh");
        if (rt.isEmpty()) return null;
        Reply t = call(app, "POST", "/api/oauth/token", null, "grant_type=refresh_token&refresh_token=" + enc(rt) + "&client_id=" + enc(CLIENT_ID));
        if (t.code == 400 && "invalid_grant".equals(t.word())) {
            Log.i(TAG, "a sign-in ran out (the refresh token was refused): signed out, the account's name kept");
            rec.remove("refresh"); rec.remove("game");
            NextendoStore.write(app, uid, rec);
            return null;
        }
        if (t.code == 403 && "app_suspended".equals(t.json == null ? null : t.json.optString("code"))) { refuse(app, uid, OnlineStatus.Reason.APP_SUSPENDED); return null; }
        if (t.code != 200 || t.json == null || t.json.optString("access_token").isEmpty()) { Log.w(TAG, "refresh: HTTP " + t.code + " " + t.word()); return null; }
        if (!t.json.optString("refresh_token").isEmpty()) { rec.put("refresh", t.json.getString("refresh_token")); NextendoStore.write(app, uid, rec); }
        return t.json.getString("access_token");
    }

    /** The user's game token from an access token, then the account's state; null when kept, else why not (a Reason's name, or the HTTP status) */
    private static String gameToken(Context app, String uid, String access) throws Exception {
        Reply g = call(app, "GET", "/api/nex-token", access, null);
        if (g.code != 200 || g.json == null || g.json.optString("nex_token").isEmpty() || g.json.optLong("pid") == 0) {
            OnlineStatus.Reason r = g.json == null ? null : OnlineStatus.refusal(g.json.optString("code", g.json.optString("error")));
            if (r != null) refuse(app, uid, r);
            Log.w(TAG, "no game token (HTTP " + g.code + " " + g.word() + ")" + (g.code == 403 ? ": game.matchmaking not granted, or not enabled on the application" : ""));
            return r != null ? r.name() : "HTTP_" + g.code;
        }
        JSONObject rec = NextendoStore.read(app, uid);
        long ttl = Math.max(60, g.json.optLong("expires_in", 86400));
        rec.put("game", new JSONObject().put("nx2", g.json.getString("nex_token")).put("pid", g.json.getLong("pid")).put("until", System.currentTimeMillis() + ttl * 1000));
        if (!g.json.optString("username").isEmpty()) rec.put("name", g.json.getString("username"));
        rec.remove("refused");
        NextendoStore.write(app, uid, rec);
        Log.i(TAG, "game token kept for " + ttl / 3600 + " h");
        Reply o = call(app, "GET", "/api/online-status", g.json.getString("nex_token"), null);   // the account's own state, with the game token alone
        if (o.code == 200 && o.json != null && !o.json.optBoolean("allow", true)) {
            OnlineStatus.Reason r = OnlineStatus.refusal(o.json.optString("reason"));
            Log.i(TAG, "Nextendo holds the account back: " + o.json.optString("reason"));
            if (r != null) { refuse(app, uid, r); return r.name(); }
        }
        return null;
    }

    private static void refuse(Context app, String uid, OnlineStatus.Reason r) throws Exception {
        JSONObject rec = NextendoStore.read(app, uid);
        if (rec.length() == 0) return;
        rec.put("refused", r.name());
        NextendoStore.write(app, uid, rec);
    }

    private static void fetchCatalog(Context app) {
        try {
            Reply r = call(app, "GET", NextendoCatalog.PATH, null, null);
            if (r.code == 200 && r.json != null) NextendoCatalog.take(app, r.json, System.currentTimeMillis());
            else Log.w(TAG, "game catalog: HTTP " + r.code);
        } catch (Exception e) {
            Log.w(TAG, "game catalog: " + e.getClass().getSimpleName());
        }
    }

    /** The launcher's own process (#1195: refreshes run there alone) */
    static boolean launcherProcess(Context c) { return c.getPackageName().equals(Application.getProcessName()); }

    // ---- HTTP to nextendo.network (its public certificate, checked by the system as for any site) ----

    static final class Reply {
        final int code;
        final JSONObject json;
        Reply(int code, JSONObject json) { this.code = code; this.json = json; }
        /** The error word of a refusal (OAuth's "error"), "" none */
        String word() { return json == null ? "" : json.optString("error"); }
    }

    private static boolean waiting(Context c) { return NextendoStore.waitUntil(c) > System.currentTimeMillis(); }

    /** One call: form is a POST body (x-www-form-urlencoded) or null; bearer the token for Authorization or null. A 429 keeps its Retry-After */
    private static Reply call(Context c, String method, String path, String bearer, String form) throws IOException {
        if (waiting(c)) throw new IOException("Nextendo asked to wait");
        HttpURLConnection h = (HttpURLConnection) new URL(BASE + path).openConnection();
        try {
            h.setConnectTimeout(HTTP_MS);
            h.setReadTimeout(HTTP_MS);
            h.setInstanceFollowRedirects(false);
            h.setRequestMethod(method);
            h.setRequestProperty("X-Nextendo-Client-Id", CLIENT_ID);
            h.setRequestProperty("Accept", "application/json");
            if (bearer != null) h.setRequestProperty("Authorization", "Bearer " + bearer);
            if (form != null) {
                h.setDoOutput(true);
                h.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                try (OutputStream o = h.getOutputStream()) { o.write(form.getBytes(StandardCharsets.UTF_8)); }
            }
            int code = h.getResponseCode();
            if (code == 429) {
                long s = 60;
                try { s = Math.max(1, Long.parseLong(h.getHeaderField("Retry-After").trim())); } catch (RuntimeException ignored) { /* none, or a date: a minute */ }
                NextendoStore.waitUntil(c, System.currentTimeMillis() + s * 1000);
                Log.w(TAG, path + ": Nextendo's rate limit, waiting " + s + " s");
            }
            InputStream in = code < 400 ? h.getInputStream() : h.getErrorStream();
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            if (in != null) try (InputStream i = in) { byte[] buf = new byte[8192]; for (int n; (n = i.read(buf)) > 0 && b.size() < (1 << 20); ) b.write(buf, 0, n); }
            JSONObject json = null;
            try { json = new JSONObject(b.toString("UTF-8")); } catch (Exception e) { /* not JSON: the code says enough */ }
            return new Reply(code, json);
        } finally {
            h.disconnect();
        }
    }

    private static String enc(String s) throws IOException { return URLEncoder.encode(s, "UTF-8"); }
    private static byte[] bytes(SecureRandom r, int n) { byte[] b = new byte[n]; r.nextBytes(b); return b; }
    private static String b64(byte[] b) { return Base64.encodeToString(b, Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP); }
}
