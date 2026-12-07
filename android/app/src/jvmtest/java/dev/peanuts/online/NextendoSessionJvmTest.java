package dev.peanuts.online;

import dev.peanuts.online.NextendoAccountJvmTest.Accounts;
import dev.peanuts.online.NextendoAccountJvmTest.Fake;
import dev.peanuts.online.NextendoAccountJvmTest.In;
import dev.peanuts.online.NextendoAccountJvmTest.Mem;
import dev.peanuts.online.NextendoAccountJvmTest.Out;

import java.io.IOException;

/**
 * NextendoSession against the account test's fake Nextendo: the device session's beat goes with the game token (never the account's access token), not for
 * a signed-out user or a title that is no title ID, a 401 drops the kept game token, a 429 holds the next beats. Every token holds SECRET: no log line may.
 * Run by peanuts/tests/test_nextendo_session.py; prints "ok".
 */
public final class NextendoSessionJvmTest {
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
    static final String A = NextendoAccountJvmTest.A, TITLE = "0100152000022000";

    public static void main(String[] args) throws IOException {
        Accounts acc = new Accounts();
        Fake f = NextendoAccountJvmTest.fake(acc);
        try {
            f.routes.put("/api/nex-session", in -> acc.nx2.containsKey(in.bearer) ? new Out(200, "{\"ok\":true,\"session_id\":\"s1\"}") : new Out(401, "{}"));
            Mem m = new Mem();
            NextendoAccount a = new NextendoAccount(NextendoAccountJvmTest.api(f.base()), m);
            check(NextendoSession.beat(a, A, TITLE) == NextendoAccount.Outcome.SIGNED_OUT && f.calls.isEmpty(), "signed out: no beat");
            a = NextendoAccountJvmTest.signedIn(f, m, A);
            check(a.gameToken(A).ok(), "a game token");
            int before = f.calls.size();
            check(NextendoSession.beat(a, A, "../../api/me") == NextendoAccount.Outcome.REFUSED && f.calls.size() == before, "only a title ID");
            check(NextendoSession.beat(a, A, TITLE) == NextendoAccount.Outcome.OK, "a beat");
            In beat = f.calls.get(f.calls.size() - 1);
            check("/api/nex-session".equals(beat.path) && "POST".equals(beat.method) && beat.bearer.startsWith("nx2."), "POST /api/nex-session with the game token");
            check(!acc.access.containsKey(beat.bearer), "never the account's access token");
            check(NextendoSession.end(a, A) == NextendoAccount.Outcome.OK && f.count("/api/nex-session") == 1, "the end needs no call");

            f.routes.put("/api/nex-session", in -> new Out(429, "{}").header("Retry-After", "30"));
            check(NextendoSession.beat(a, A, TITLE) == NextendoAccount.Outcome.WAITING, "429: waiting");
            int calls = f.calls.size();
            check(NextendoSession.beat(a, A, TITLE) == NextendoAccount.Outcome.WAITING && f.calls.size() == calls, "no beat meanwhile");
            NextendoAccountJvmTest.NOW.addAndGet(31_000);

            f.routes.put("/api/nex-session", in -> new Out(401, "{}"));
            check(NextendoSession.beat(a, A, TITLE) == NextendoAccount.Outcome.REFUSED, "401 with the game token");
            check(NextendoAccount.game(m.read(A)) == null && NextendoAccount.refreshToken(m.read(A)) != null, "the game token is dropped, the sign-in stays");
            calls = f.calls.size();
            check(NextendoSession.beat(a, A, TITLE) == NextendoAccount.Outcome.SIGNED_OUT && f.calls.size() == calls, "no game token: no beat until the next start");
        } finally { f.stop(); }
        synchronized (NextendoAccountJvmTest.LOG) { for (String l : NextendoAccountJvmTest.LOG) check(!l.contains("SECRET"), "a token in the log: " + l); }
        System.out.println("ok");
    }
}
