package dev.peanuts.online;

/**
 * Every word Peanuts shows about online play on Nextendo Network, in one place (as LocalText is Peanuts Local's): Settings › Users' Online account row, the
 * question after Add a user, Nextendo's notice, the sign-in's page and its failure. The UI text rules hold for all of it (NextendoTextJvmTest): no dash or
 * separator glyph between values, no exclamation mark, no emoji, player words only. Plain Java.
 */
public final class NextendoText {
    private NextendoText() {}

    // ---- Settings › Users: the chosen user's Online account row ----
    public static final String ROW = "Online account";
    public static final String NOT_CONNECTED = "Nextendo, not connected. For games' own online modes.";
    public static final String NO_APPLICATION = "This version of Peanuts can't sign in to Nextendo.";
    public static final String CONNECT = "Connect", DISCONNECT = "Disconnect", SIGN_IN_AGAIN = "Sign in again";

    /** The row's line for a connected account: its Nextendo name (blank while not known yet) */
    public static String connected(String username) { return username == null || username.isEmpty() ? "Nextendo, connected" : "Nextendo, " + username; }

    /** The row's line when the sign-in ran out (Nextendo.expired) */
    public static String expired(String username) { return connected(username) + ". The sign-in ran out."; }

    /** The row's second line for a refusal Nextendo gave the account (Nextendo.refused); null for none */
    public static String refused(OnlineStatus.Reason r) {
        if (r == OnlineStatus.Reason.DISCORD_NOT_LINKED) return "Nextendo needs a linked Discord account and a checked e-mail address. Add them on nextendo.network.";
        if (r == OnlineStatus.Reason.APP_SUSPENDED) return "Nextendo turned this version of Peanuts away for now.";
        return null;
    }

    /** TalkBack: the row in one sentence */
    public static String rowSpoken(String line, String action) { return ROW + ". " + line + (action == null ? "" : ". " + action); }

    // ---- After Add a user, once ----
    public static String askTitle(String name) { return "Play online as " + name + "?"; }
    public static String askText(String name) {
        return "Connect " + name + "'s Nextendo account to play games' own online modes, like worldwide races. The sign-in opens in the browser.";
    }
    public static final String ASK_SMALL = "Local play with friends needs no account. You can connect later under Users.";
    public static final String LATER = "Later";

    // ---- Nextendo's notice, once on this device before the first sign-in (Nextendo.CONSENT in the text rules) ----
    public static final String NOTICE_TITLE = "Online play with Nextendo";
    public static final String NOTICE_SUBTITLE = "Shown once on this device";
    public static final String[] NOTICE = {
        "Online play connects a game to Nextendo Network (nextendo.network), an independent community service. It is not part of Peanuts Native or Nintendo.",
        "Nextendo gets your Nextendo account, the game and its version, and your internet address.",
        "In a match, the other players' consoles and phones connect to yours directly and see your name and internet address.",
        "Nextendo's own rules and privacy policy apply there. Only games tested for online play go online, and only without mods and cheats.",
        "You sign in on nextendo.network. Peanuts never asks for your password.",
    };
    public static final String NOT_NOW = "Not now", CONTINUE = "Continue";

    // ---- The page after the sign-in ----
    public static final String DONE_EYEBROW = "ONLINE ACCOUNT CONNECTED";
    public static String doneTitle(String name) { return name + " plays online now"; }
    public static String doneLine(String name, String username) {
        return "Signed in to Nextendo as " + (username == null || username.isEmpty() ? "your account" : username) + ". When " + name
                + " plays, the games' own online modes go worldwide.";
    }
    public static String flagTitle(String country) { return "Your flag in games: " + country; }
    public static final String FLAG_NONE = "Your flag in games: none yet";
    public static String flagLine(String name) { return "Shown next to " + name + "'s name in online matches."; }
    public static final String CHANGE = "Change", DONE = "Done";
    public static final String READY = "READY FOR ONLINE PLAY";
    public static final String READY_NONE = "None of your games plays online yet. A game that does shows up here once it's in your library.";
    public static final String TESTED = "Tested", NOT_TESTED = "Not tested yet";
    public static String onNextendo(String username) { return (username == null || username.isEmpty() ? "Connected" : username) + " on Nextendo"; }

    // ---- The flag picker ----
    public static final String FLAG_PICK = "Your flag in games";
    public static String phoneFlag(String country) { return country == null ? "The phone's own" : "The phone's own (" + country + ")"; }

    // ---- When the sign-in did not finish ----
    public static String failTitle(String name) { return name + " isn't connected yet"; }
    public static final String TRY_AGAIN = "Try again", BACK = "Back";

    /**
     * The failure's line from Nextendo.signIn's answer (its own words go to the log; these are the player's): the browser's sign-in turned down or not
     * matching, no answer in time, signed in without a game pass (with Nextendo's reason when it gave one), another sign-in open, no application in this
     * build, or no connection. Nothing changed in each case but the game pass one
     */
    public static String failLine(String why) {
        String w = why == null ? "" : why;
        if (w.equals("timeout")) return "The browser didn't answer within 5 minutes. Nothing changed.";
        if (w.startsWith("no_game_token")) {
            if (w.endsWith(OnlineStatus.Reason.DISCORD_NOT_LINKED.name())) return refused(OnlineStatus.Reason.DISCORD_NOT_LINKED);
            if (w.endsWith(OnlineStatus.Reason.APP_SUSPENDED.name())) return refused(OnlineStatus.Reason.APP_SUSPENDED);
            return "Signed in, but Nextendo gave no online pass yet. Try again in a moment.";
        }
        if (w.equals("busy")) return "Another sign-in is still open. Finish it in the browser first.";
        if (w.equals("denied") || w.equals("mismatch") || w.equals("no_tokens")) return "The sign-in didn't finish in the browser. Nothing changed.";
        if (w.equals("no_application")) return NO_APPLICATION;
        return "The sign-in didn't finish. Nothing changed. Check the internet connection and try again.";
    }
}
