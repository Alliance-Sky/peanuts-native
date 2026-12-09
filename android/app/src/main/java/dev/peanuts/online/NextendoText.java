package dev.peanuts.online;

/**
 * Every word Peanuts shows about online play on Nextendo Network, in one place (as LocalText is Peanuts Local's). The UI text rules hold for all of it
 * (NextendoTextJvmTest): no dash or separator glyph between values, no exclamation mark, no emoji, player words only. Plain Java.
 */
public final class NextendoText {
    private NextendoText() {}

    // ---- Nextendo's notice, once on a device before the first sign-in (Nextendo.CONSENT, Play together's contract 2) ----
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
}
