package dev.peanuts.online;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

/** NextendoText on the JVM (peanuts/tests/test_users_online.py): every string against the UI text rules, and the sign-in's failure lines */
public final class NextendoTextJvmTest {
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }

    /** UI-RULES.md: no separator glyph or dash between values, no exclamation mark, no emoji or AI glyph, player words only */
    static void rules(String s) {
        for (String bad : new String[] {"·", "•", " - ", "–", "—", "!", "Oops", "Let's", "DM_", "PN_", "token", "PID", "OAuth", "PKCE", "loopback"})
            check(!s.contains(bad), "'" + bad + "' in: " + s);
        s.codePoints().forEach(cp -> check(cp < 0x2190 || cp == 0x203a, "a symbol " + Integer.toHexString(cp) + " in: " + s));
        check(s.equals(s.trim()) && !s.contains("  "), "spacing: [" + s + "]");
    }

    public static void main(String[] args) throws Exception {
        List<String> all = new ArrayList<>();
        for (Field f : NextendoText.class.getFields()) {
            if (!Modifier.isStatic(f.getModifiers())) continue;
            Object v = f.get(null);
            if (v instanceof String) all.add((String) v);
            if (v instanceof String[]) for (String x : (String[]) v) all.add(x);
        }
        String kai = "Kai", user = "kai_k";
        all.add(NextendoText.connected(user)); all.add(NextendoText.connected("")); all.add(NextendoText.expired(user));
        for (OnlineStatus.Reason r : OnlineStatus.Reason.values()) if (r.refusal()) all.add(NextendoText.refused(r));
        all.add(NextendoText.rowSpoken(NextendoText.connected(user), NextendoText.DISCONNECT));
        all.add(NextendoText.accountOf(kai)); all.add(NextendoText.flagHelp(kai)); all.add(NextendoText.onNextendoLine(user)); all.add(NextendoText.onNextendoLine(""));
        all.add(NextendoText.disconnectTitle(user, kai)); all.add(NextendoText.disconnectTitle(null, kai));
        all.add(NextendoText.disconnectText(kai, false)); all.add(NextendoText.disconnectText(kai, true));
        all.add(NextendoText.askTitle(kai)); all.add(NextendoText.askText(kai));
        all.add(NextendoText.doneTitle(kai)); all.add(NextendoText.doneLine(kai, user)); all.add(NextendoText.doneLine(kai, null));
        all.add(NextendoText.flagTitle("Germany")); all.add(NextendoText.flagLine(kai)); all.add(NextendoText.onNextendo(user)); all.add(NextendoText.onNextendo(""));
        all.add(NextendoText.phoneFlag("Germany")); all.add(NextendoText.phoneFlag(null)); all.add(NextendoText.failTitle(kai));
        String[] whys = {"timeout", "denied", "mismatch", "no_tokens", "no_game_token:HTTP_403", "no_game_token:DISCORD_NOT_LINKED", "no_game_token:APP_SUSPENDED",
            "no_game_token:ONLINE_ELSEWHERE", "no_game_token:NOT_GRANTED", "wait", "busy", "no_application", "network", "cancelled", null};
        for (String w : whys) all.add(NextendoText.failLine(w));
        check(all.size() > 40, "strings found: " + all.size());
        for (String s : all) { check(s != null && !s.isEmpty(), "an empty string"); rules(s); }

        for (OnlineStatus.Reason r : OnlineStatus.Reason.values()) check((NextendoText.refused(r) != null) == r.refusal(), r + ": a line for each of Nextendo's refusals, none else");
        check(NextendoText.failLine("no_game_token:EMAIL_NOT_VERIFIED").contains("e-mail") && NextendoText.failLine("no_game_token:ONLINE_ELSEWHERE").contains("another device"), "each refusal its own words");
        check(NextendoText.failLine("no_game_token:NOT_GRANTED").contains("online pass"), "no reason of Nextendo's: the pass");
        check(NextendoText.failLine("wait").contains("wait"), "Nextendo's rate limit");
        check(NextendoText.failLine("denied").contains("Nothing changed"), "a refused sign-in changed nothing");
        check(NextendoText.failLine("no_game_token:DISCORD_NOT_LINKED").contains("Discord"), "Discord's refusal says what to do");
        check(NextendoText.failLine("network").contains("internet"), "anything else points at the connection");
        check(NextendoText.failLine("no_application").equals(NextendoText.NO_APPLICATION), "a build without an application");
        check(NextendoText.connected(user).equals("Nextendo, kai_k") && NextendoText.connected(null).equals("Nextendo, connected"), "connected");
        check(NextendoText.expired(user).startsWith("Nextendo, kai_k. "), "expired keeps the name");
        check("DE".equals(OnlineStatus.country("de", "fr", "US")), "the SIM's country first");
        check("FR".equals(OnlineStatus.country("", "fr", "US")) && "FR".equals(OnlineStatus.country(null, "FR", "US")), "then the mobile network's");
        check("US".equals(OnlineStatus.country(null, "", "US")), "then the region setting's");
        check(OnlineStatus.country(null, "", "419") == null && OnlineStatus.country() == null, "none: no flag");
        System.out.println("ok");
    }
}
