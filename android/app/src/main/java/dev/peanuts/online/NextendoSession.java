package dev.peanuts.online;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * While a game plays online on Nextendo, its device session: POST /api/nex-session with the game token, so the account's page on nextendo.network shows
 * Peanuts connected (Nextendo counts a device that is playing as online for five minutes after its last word). With the presence scope also the player's
 * presence: POST /api/presence with the account's access token, so friends see the game ("Peanuts (Unofficial)"); without a new word within 90 seconds the
 * player is offline again, and the game's end says offline at once. Every {@link #EVERY_MS} while the game runs in front, nothing while it is paused or the
 * screen is off, at once again when it runs after a longer pause (OnlineBeat drives it from the game; it runs in the launcher's process, NextendoProvider).
 * A 401 with the game token drops it, so the next start takes a new one. Plain Java (NextendoSessionJvmTest).
 */
final class NextendoSession {
    private NextendoSession() {}

    /** Once a minute: well inside Nextendo's five minutes, and inside presence's 90 seconds */
    static final long EVERY_MS = 60_000;
    static final String PRESENCE = "presence";
    /** Presence's status: offline, playing */
    static final long OFFLINE = 0, PLAYING = 2;

    /** One beat for a user playing a title online */
    static NextendoAccount.Outcome beat(NextendoAccount a, String uid, String titleId) {
        if (titleId == null || !titleId.matches("[0-9A-Fa-f]{16}")) return NextendoAccount.Outcome.REFUSED;
        Map<String, Object> g = NextendoAccount.game(a.read(uid));
        if (g == null) return NextendoAccount.Outcome.SIGNED_OUT;
        NextendoAccount.Answer h = a.once("POST", "/api/nex-session", NextendoJson.str(g, NextendoAccount.NX2, 8192), null, null);
        if (h.code() == 401) a.dropGame(uid);
        else if (!h.ok()) a.api.log.line(true, "device session: " + h);
        if (a.granted(uid, PRESENCE)) {
            NextendoAccount.Answer p = a.authed(uid, PRESENCE, "POST", "/api/presence", null, presence(PLAYING, titleId));
            if (!p.ok()) a.api.log.line(true, "presence: " + p);
        }
        return h.outcome;
    }

    /** The game's end: presence offline at once when the sign-in allows it (the device session needs no word: it ages out on Nextendo's side) */
    static NextendoAccount.Outcome end(NextendoAccount a, String uid) {
        if (!a.granted(uid, PRESENCE)) return NextendoAccount.Outcome.OK;
        return a.authed(uid, PRESENCE, "POST", "/api/presence", null, presence(OFFLINE, null)).outcome;
    }

    /** Presence's body: the status, the game's title ID (upper case) while playing, the platform */
    static String presence(long status, String titleId) {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("status", status);
        if (titleId != null) b.put("app_id", titleId.toUpperCase(Locale.ROOT));
        b.put("platform", "emulator");
        return NextendoJson.write(b);
    }
}
