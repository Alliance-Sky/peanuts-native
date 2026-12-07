package dev.peanuts.online;

import java.util.Map;

/**
 * While a game plays online on Nextendo, its device session: POST /api/nex-session with the game token, so the account's page on nextendo.network shows
 * Peanuts connected (Nextendo counts a device that is playing as online for five minutes after its last word). Every {@link #EVERY_MS} while the game runs
 * in front, nothing while it is paused or the screen is off, at once again when it runs after a longer pause (OnlineBeat drives it from the game; it runs in
 * the launcher's process, NextendoProvider). A 401 drops the kept game token, so the next start takes a new one. Plain Java (NextendoSessionJvmTest).
 */
final class NextendoSession {
    private NextendoSession() {}

    /** Once a minute: well inside Nextendo's five minutes */
    static final long EVERY_MS = 60_000;

    /** One beat for a user playing a title online */
    static NextendoAccount.Outcome beat(NextendoAccount a, String uid, String titleId) {
        if (titleId == null || !titleId.matches("[0-9A-Fa-f]{16}")) return NextendoAccount.Outcome.REFUSED;
        Map<String, Object> g = NextendoAccount.game(a.read(uid));
        if (g == null) return NextendoAccount.Outcome.SIGNED_OUT;
        NextendoAccount.Answer h = a.once("POST", "/api/nex-session", NextendoJson.str(g, NextendoAccount.NX2, 8192), null, null);
        if (h.code() == 401) a.dropGame(uid);
        else if (!h.ok()) a.api.log.line(true, "device session: " + h);
        return h.outcome;
    }

    /** The game's end: the device session needs no word (it ages out on Nextendo's side) */
    static NextendoAccount.Outcome end(NextendoAccount a, String uid) { return NextendoAccount.Outcome.OK; }
}
