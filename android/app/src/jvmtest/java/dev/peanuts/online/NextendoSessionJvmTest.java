package dev.peanuts.online;

import dev.peanuts.online.NextendoAccountJvmTest.Accounts;
import dev.peanuts.online.NextendoAccountJvmTest.Fake;
import dev.peanuts.online.NextendoAccountJvmTest.In;
import dev.peanuts.online.NextendoAccountJvmTest.Mem;
import dev.peanuts.online.NextendoAccountJvmTest.Out;

import java.io.IOException;
import java.util.Map;

/**
 * NextendoSession against the account test's fake Nextendo: the device session's beat goes with the game token (never the account's access token), not for
 * a signed-out user or a title that is no title ID, a 401 drops the kept game token, a 429 holds the next beats. Presence only with its scope, with the
 * access token: playing the title while the game runs, offline at its end; a presence that stays 401 drops only presence. Every token holds SECRET: no log
 * line may.
 * Run by peanuts/tests/test_nextendo_session.py; prints "ok".
 */
public final class NextendoSessionJvmTest {
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
    static final String A = NextendoAccountJvmTest.A, TITLE = "0100152000022000";

    static void presence() throws IOException {
        Accounts acc = new Accounts();
        acc.scope = "game.matchmaking identity presence";
        Fake f = NextendoAccountJvmTest.fake(acc);
        try {
            f.routes.put("/api/nex-session", in -> new Out(200, "{\"ok\":true,\"session_id\":\"s1\"}"));
            f.routes.put("/api/presence", in -> acc.access.containsKey(in.bearer) ? new Out(200, "{\"ok\":true}") : new Out(401, "{}"));
            Mem m = new Mem();
            NextendoAccount a = NextendoAccountJvmTest.signedIn(f, m, A);
            check(a.gameToken(A).ok() && a.granted(A, NextendoSession.PRESENCE), "signed in with presence");
            check(NextendoSession.beat(a, A, "0100152000022000").outcome == NextendoAccount.Outcome.OK, "a beat");
            In p = f.calls.get(f.calls.size() - 1);
            check("/api/presence".equals(p.path) && acc.access.containsKey(p.bearer), "presence with the access token");
            java.util.Map<String, Object> body = NextendoJson.object(p.body);
            check(NextendoJson.num(body, "status", -1) == 2 && TITLE.equals(NextendoJson.str(body, "app_id", 16)) && "emulator".equals(NextendoJson.str(body, "platform", 16)), "playing the title: " + p.body);
            a.update(A, false, r -> r.put(NextendoSession.SHOW_PLAYING, false));
            int before = f.count("/api/presence");
            check(NextendoSession.beat(a, A, TITLE).outcome == NextendoAccount.Outcome.OK && f.count("/api/presence") == before, "the player's switch off: the device session, no presence");
            a.update(A, false, r -> r.remove(NextendoSession.SHOW_PLAYING));
            NextendoSession.beat(a, A, TITLE);
            check(f.count("/api/presence") == before + 1, "on again: presence again");
            check(NextendoSession.end(a, A) == NextendoAccount.Outcome.OK, "the end");
            In off = f.calls.get(f.calls.size() - 1);
            check("/api/presence".equals(off.path) && NextendoJson.num(NextendoJson.object(off.body), "status", -1) == 0 && NextendoJson.str(NextendoJson.object(off.body), "app_id", 16) == null, "offline at once");
            f.routes.put("/api/presence", in -> new Out(401, "{}"));
            check(NextendoSession.beat(a, A, TITLE).outcome == NextendoAccount.Outcome.OK, "the device session goes on");
            check(!a.granted(A, NextendoSession.PRESENCE) && a.granted(A, NextendoAccount.MATCHMAKING), "a presence that stays 401: only presence is dropped");
            int calls = f.count("/api/presence");
            NextendoSession.beat(a, A, TITLE);
            NextendoSession.end(a, A);
            check(f.count("/api/presence") == calls, "then no presence call at all");
        } finally { f.stop(); }
    }

    /** A long session: the game token is renewed on the way when less than 3 hours are left, handed back once, tried again at most every 10 minutes */
    static void renewal() throws IOException {
        Accounts acc = new Accounts();
        Fake f = NextendoAccountJvmTest.fake(acc);
        try {
            f.routes.put("/api/nex-session", in -> acc.nx2.containsKey(in.bearer) ? new Out(200, "{\"ok\":true,\"session_id\":\"s1\"}") : new Out(401, "{}"));
            Mem m = new Mem();
            NextendoAccount a = NextendoAccountJvmTest.signedIn(f, m, A);
            check(a.gameToken(A).ok(), "a game token");
            NextendoSession.TRIED.clear();
            NextendoSession.Beat fresh = NextendoSession.beat(a, A, TITLE);
            check(fresh.outcome == NextendoAccount.Outcome.OK && fresh.renewed == null && f.count("/api/nex-token") == 1, "plenty left: no renewal");
            runLow(m);
            String old = NextendoJson.str(NextendoAccount.game(m.read(A)), NextendoAccount.NX2, 100);
            NextendoSession.Beat b = NextendoSession.beat(a, A, TITLE);
            check(b.outcome == NextendoAccount.Outcome.OK && b.renewed != null && b.renewed.startsWith("nx2.") && !b.renewed.equals(old), "renewed on the way");
            check(NextendoJson.num(NextendoAccount.game(m.read(A)), NextendoAccount.UNTIL, 0) == NextendoAccountJvmTest.NOW.get() + 86_400_000L, "kept for 24 hours");
            In hb = f.calls.get(f.calls.size() - 1);
            check("/api/nex-session".equals(hb.path) ? b.renewed.equals(hb.bearer) : true, "the beat goes with the new token");
            check(NextendoSession.beat(a, A, TITLE).renewed == null, "handed back once");
            String had = NextendoJson.str(NextendoAccount.game(m.read(A)), NextendoAccount.NX2, 100);
            check(a.gameToken(A).ok(), "the launcher renews before another start (Nextendo.prepare)");
            NextendoSession.Beat l = NextendoSession.beat(a, A, TITLE, had);
            check(l.renewed != null && !l.renewed.equals(had) && l.renewed.equals(NextendoJson.str(NextendoAccount.game(m.read(A)), NextendoAccount.NX2, 100)),
                    "the launcher's renewal reaches the running game too");
            check(NextendoSession.beat(a, A, TITLE, l.renewed).renewed == null, "once");
            runLow(m);
            f.routes.put("/api/nex-token", in -> new Out(503, "{}"));
            int calls = f.count("/api/nex-token");
            NextendoAccountJvmTest.NOW.addAndGet(NextendoSession.RETRY_MS + 1);
            check(NextendoSession.beat(a, A, TITLE).renewed == null && f.count("/api/nex-token") == calls + 1, "a renewal that fails");
            check(NextendoSession.beat(a, A, TITLE).outcome == NextendoAccount.Outcome.OK && f.count("/api/nex-token") == calls + 1, "not again within 10 minutes; the beat goes on with the old token");
            NextendoAccountJvmTest.NOW.addAndGet(NextendoSession.RETRY_MS + 1);
            NextendoSession.beat(a, A, TITLE);
            check(f.count("/api/nex-token") == calls + 2, "after 10 minutes, tried again");
        } finally { f.stop(); }
    }

    /** The kept game token with 2 hours left */
    static void runLow(Mem m) {
        Map<String, Object> rec = m.read(A);
        Map<String, Object> g = NextendoJson.obj(rec, NextendoAccount.GAME);
        g.put(NextendoAccount.UNTIL, NextendoAccountJvmTest.NOW.get() + 2 * 3600_000L);
        m.write(A, rec);
    }

    public static void main(String[] args) throws IOException {
        Accounts acc = new Accounts();
        Fake f = NextendoAccountJvmTest.fake(acc);
        try {
            f.routes.put("/api/nex-session", in -> acc.nx2.containsKey(in.bearer) ? new Out(200, "{\"ok\":true,\"session_id\":\"s1\"}") : new Out(401, "{}"));
            Mem m = new Mem();
            NextendoAccount a = new NextendoAccount(NextendoAccountJvmTest.api(f.base()), m);
            check(NextendoSession.beat(a, A, TITLE).outcome == NextendoAccount.Outcome.SIGNED_OUT && f.calls.isEmpty(), "signed out: no beat");
            a = NextendoAccountJvmTest.signedIn(f, m, A);
            check(a.gameToken(A).ok(), "a game token");
            int before = f.calls.size();
            check(NextendoSession.beat(a, A, "../../api/me").outcome == NextendoAccount.Outcome.REFUSED && f.calls.size() == before, "only a title ID");
            check(NextendoSession.beat(a, A, TITLE).outcome == NextendoAccount.Outcome.OK, "a beat");
            In beat = f.calls.get(f.calls.size() - 1);
            check("/api/nex-session".equals(beat.path) && "POST".equals(beat.method) && beat.bearer.startsWith("nx2."), "POST /api/nex-session with the game token");
            check(!acc.access.containsKey(beat.bearer), "never the account's access token");
            check(NextendoSession.end(a, A) == NextendoAccount.Outcome.OK && f.count("/api/nex-session") == 1, "the end needs no call");
            check(f.count("/api/presence") == 0, "no presence without its scope");

            f.routes.put("/api/nex-session", in -> new Out(429, "{}").header("Retry-After", "30"));
            check(NextendoSession.beat(a, A, TITLE).outcome == NextendoAccount.Outcome.WAITING, "429: waiting");
            int calls = f.calls.size();
            check(NextendoSession.beat(a, A, TITLE).outcome == NextendoAccount.Outcome.WAITING && f.calls.size() == calls, "no beat meanwhile");
            NextendoAccountJvmTest.NOW.addAndGet(31_000);

            f.routes.put("/api/nex-session", in -> new Out(401, "{}"));
            check(NextendoSession.beat(a, A, TITLE).outcome == NextendoAccount.Outcome.REFUSED, "401 with the game token");
            check(NextendoAccount.game(m.read(A)) == null && NextendoAccount.refreshToken(m.read(A)) != null, "the game token is dropped, the sign-in stays");
            int tokens = f.count("/api/nex-token");
            check(NextendoSession.beat(a, A, TITLE, null).renewed != null && f.count("/api/nex-token") == tokens + 1, "no game token: a new one is asked for the running game");
            calls = f.calls.size();
            check(NextendoSession.beat(a, A, TITLE).outcome == NextendoAccount.Outcome.SIGNED_OUT && f.calls.size() == calls, "refused again: not asked again within 10 minutes");
        } finally { f.stop(); }
        presence();
        renewal();
        synchronized (NextendoAccountJvmTest.LOG) { for (String l : NextendoAccountJvmTest.LOG) check(!l.contains("SECRET"), "a token in the log: " + l); }
        System.out.println("ok");
    }
}
