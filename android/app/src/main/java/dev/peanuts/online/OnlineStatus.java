package dev.peanuts.online;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Whether one start of a game can go online on Nextendo Network as a user, and why not (peanuts/docs/PLAY-TOGETHER.md, contract 2). Nextendo.status gathers
 * the facts (the build's application, the user's stored account, the game's profile, Nextendo's signed game catalog, the installed version); the decision is
 * {@link #decide}, plain Java, so the JVM test checks every case. The order is the order a player fixes things in.
 */
public final class OnlineStatus {
    /** Why a start does not go online; AVAILABLE when it does */
    public enum Reason {
        AVAILABLE,
        NO_APPLICATION,       // this build carries no Nextendo application (its client ID): nobody can sign in
        NOT_VERIFIED,         // Peanuts does not play this game online (no online_play row in its profile), or Nextendo's catalog has it switched off
        SIGNED_OUT,           // the user has no Nextendo account here
        CATALOG_UNKNOWN,      // Nextendo's game list has not been read yet (the launcher reads it with an internet connection)
        BUILD_UNKNOWN,        // the installed version of the game is not known yet (not built)
        NEEDS_UPDATE,         // Nextendo plays another version than the installed one: requiredVersion
        APP_SUSPENDED,        // Nextendo turned this application, or this account's access to it, away
        DISCORD_NOT_LINKED,   // Nextendo needs a linked Discord account and a verified e-mail address
        NO_GAME_TOKEN,        // signed in, but no game token with 4 hours left (the launcher renews it with an internet connection)
    }

    /** A game in Nextendo's signed catalog: whether it plays online there, and the exact versions it accepts */
    public static final class Game {
        public final boolean enabled;
        public final List<String> accepted;
        public final String recommended;
        public Game(boolean enabled, List<String> accepted, String recommended) {
            this.enabled = enabled;
            this.accepted = accepted == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(accepted));
            this.recommended = recommended;
        }
    }

    /** A start gets a game token only with at least this much of it left; less, and it starts offline (the server would end the session) */
    public static final long MIN_TOKEN_MS = 4 * 3600_000L;

    public final Reason reason;
    public final boolean offered;          // the game plays online in Peanuts (its profile's online_play row): the page's area and the quick menu's card show
    public final boolean tested;           // its online_play row says tested
    public final String requiredVersion;   // the version Nextendo plays (the catalog's recommended, else its first accepted); null when not known

    private OnlineStatus(Reason r, boolean offered, boolean tested, String version) { reason = r; this.offered = offered; this.tested = tested; requiredVersion = version; }

    public boolean available() { return reason == Reason.AVAILABLE; }

    /**
     * The decision. app: the build has a client ID; signedIn: the user's account is stored; onlinePlay: the game's profile row ("" without one, "tested ..." or
     * anything else for not tested yet); catalogRead: the signed catalog was read and is not out of date; game: its entry for the title (null: not in it);
     * installed: the installed version (null: not known); tokenMsLeft: the stored game token's time left; refused: Nextendo's last refusal of the account
     */
    public static OnlineStatus decide(boolean app, boolean signedIn, String onlinePlay, boolean catalogRead, Game game, String installed, long tokenMsLeft, Reason refused) {
        boolean offered = onlinePlay != null && !onlinePlay.trim().isEmpty() && !onlinePlay.trim().equals("0");
        boolean tested = offered && onlinePlay.trim().toLowerCase(Locale.ROOT).startsWith("tested");
        String version = game == null ? null : game.recommended != null && !game.recommended.isEmpty() ? game.recommended : game.accepted.isEmpty() ? null : game.accepted.get(0);
        Reason r;
        if (!app) r = Reason.NO_APPLICATION;
        else if (!offered) r = Reason.NOT_VERIFIED;
        else if (!signedIn) r = Reason.SIGNED_OUT;
        else if (!catalogRead) r = Reason.CATALOG_UNKNOWN;
        else if (game == null || !game.enabled) r = Reason.NOT_VERIFIED;
        else if (installed == null || installed.trim().isEmpty()) r = Reason.BUILD_UNKNOWN;
        else if (!accepts(game, installed)) r = Reason.NEEDS_UPDATE;
        else if (refused == Reason.APP_SUSPENDED || refused == Reason.DISCORD_NOT_LINKED) r = refused;
        else if (tokenMsLeft < MIN_TOKEN_MS) r = Reason.NO_GAME_TOKEN;
        else r = Reason.AVAILABLE;
        return new OnlineStatus(r, offered, tested, version);
    }

    /** Whether the catalog's entry accepts this version: exact, where trailing ".0" parts do not count (4.0.1 is 4.0.1.0) */
    public static boolean accepts(Game game, String installed) {
        for (String v : game.accepted) if (same(v, installed)) return true;
        return false;
    }
    static boolean same(String a, String b) { return a != null && b != null && trim(a).equals(trim(b)); }
    private static String trim(String v) { String t = v.trim(); while (t.endsWith(".0") && t.indexOf('.') != t.lastIndexOf('.')) t = t.substring(0, t.length() - 2); return t; }

    /**
     * What a refusal from Nextendo means for the account: /api/online-status's reason, or a token route's error code ("app_suspended", "app_blocked"). null for
     * anything that is no account state (a version, being online elsewhere, an unknown word)
     */
    public static Reason refusal(String word) {
        String w = word == null ? "" : word.trim().toLowerCase(Locale.ROOT);
        switch (w) {
            case "discord_unlinked": case "unverified": return Reason.DISCORD_NOT_LINKED;
            case "suspended": case "disabled": case "app_suspended": case "app_blocked": return Reason.APP_SUSPENDED;
            default: return null;
        }
    }

    /** The first of these that is a country code, in capitals (Nextendo.phoneCountry: the SIM's, the mobile network's, the region's); null when none is */
    public static String country(String... codes) {
        for (String cc : codes) if (cc != null && cc.trim().matches("[A-Za-z]{2}")) return cc.trim().toUpperCase(Locale.ROOT);
        return null;
    }

    @Override public String toString() { return reason + (requiredVersion != null ? " (plays " + requiredVersion + ")" : ""); }
}
