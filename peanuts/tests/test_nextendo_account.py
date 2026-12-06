"""Online play on Nextendo Network, the account side (dev.peanuts.online.Nextendo, PLAY-TOGETHER.md contract 2), written from Nextendo's public guide.

- OnlineStatusJvmTest: the decision in the order a player fixes things (application, the game's profile row, the account, the catalog, the installed
  version against the catalog's exact versions, Nextendo's refusals, the game token's hours), Nextendo's refusal words, the flag's order; the keys' names are OnlineEnv's.
- Ed25519JvmTest: the catalog's signature check against the JDK's own Ed25519 and RFC 8032.
- The sources: one account per user, encrypted under a Keystore key; every call to nextendo.network over https with the client ID; the sign-in on a
  loopback port with PKCE and state; the catalog taken only after its signature checks; no version and no title in the code (the profile's online_play row
  and the signed catalog say them); the launcher-only keys refused from every file and setting; the account never in the run log; the client ID a build
  property. The JVM parts are skipped without a JDK."""
import re
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
APP = ROOT / 'android/app/src'
ONLINE = APP / 'main/java/dev/peanuts/online'
JVM = APP / 'jvmtest/java/dev/peanuts/online'


def src(p):
    return Path(p).read_text(encoding='utf-8')


class Sources(unittest.TestCase):
    def test_account_per_user_encrypted(self):
        s = src(ONLINE / 'NextendoStore.java')
        self.assertIn('Cipher.getInstance("AES/GCM/NoPadding")', s)
        self.assertIn('KeyStore.getInstance("AndroidKeyStore")', s)
        self.assertIn('return Nextendo.user(uid) ? new File(new File(c.getApplicationContext().getFilesDir(), DIR), uid + ".acct") : null;', s)
        n = src(ONLINE / 'Nextendo.java')
        self.assertIn('public static boolean user(String uid) { return uid != null && uid.matches("[0-9a-f]{32}"); }', n)
        for sig in ['public static OnlineStatus status(Context c, String uid, String titleId)', 'public static List<String> envLines(Context c, String uid, String titleId)',
                    'public static void signIn(Activity a, String uid, Consumer<String> done)', 'public static void signOut(Context c, String uid)',
                    'public static void prepare(Context c, String uid, String titleId, Consumer<OnlineStatus> done)', 'public static final String CONSENT']:
            self.assertIn(sig, n)

    def test_calls(self):
        n = src(ONLINE / 'Nextendo.java')
        self.assertIn('static final String BASE = "https://nextendo.network"', n)
        self.assertEqual(n.count('new URL('), 1, 'one place makes every call')
        self.assertIn('h.setRequestProperty("X-Nextendo-Client-Id", CLIENT_ID);', n)
        self.assertIn('SCOPES = "game.matchmaking identity"', n)
        self.assertIn('appendQueryParameter("code_challenge_method", "S256")', n)
        self.assertIn('new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))', n)
        self.assertIn('if (!state.equals(answer.getQueryParameter("state"))', n)
        self.assertIn('NextendoStore.waitUntil(c, System.currentTimeMillis() + s * 1000);', n)
        for line in n.splitlines():   # nothing secret in a log line: no token or code variable outside the line's text
            if 'Log.' in line:
                code = re.sub(r'"(?:[^"\\]|\\.)*"', '""', line)
                self.assertNotRegex(code, r'Log\.\w\(TAG,[^;]*\b(refresh|rt|nx2|access|verifier|answer\.getQueryParameter\(""\))\b[^;]*\);', line.strip())

    def test_catalog(self):
        c = src(ONLINE / 'NextendoCatalog.java')
        self.assertIn('xI+atR6VesrCH89ZDZD4t3WQLcYOFEhk5F0HLMzgWk4=', c)
        take = c[c.index('    static boolean take('):]
        self.assertLess(take.index('Ed25519.verify(PUBLIC_KEY, payload, sig)'), take.index('new JSONObject(new String(payload'), 'checked before it is read')
        self.assertIn('"game_catalog".equals(doc.optString("document_type"))', take)
        self.assertIn('expires <= now', take)

    def test_no_game_in_the_code(self):
        for f in ONLINE.glob('*.java'):
            self.assertNotRegex(src(f), r'0100[0-9A-Fa-f]{12}', f.name + ' names a title: the profile and the catalog say them')
            self.assertNotRegex(src(f), r'"\d+\.\d+\.\d+"', f.name + ' names a version')
        g = src(ROOT / 'android/app/build.gradle')
        self.assertIn("def onlinePlayOf = { String game -> tsvRows(game, 'online_play')", g)
        self.assertIn('fpsLockOf(g), drsFloorOf(g), onlinePlayOf(g)]', g)
        self.assertIn('p.onlinePlay = c.length > 56 ? c[56] : "";', src(APP / 'main/java/dev/nxnative/android/Profile.java'))
        self.assertIn('| `online_play` |', src(ROOT / 'dm/games/README.md'))

    def test_keys_and_log(self):
        self.assertIn('if (PROTECTED.contains(k) || dev.peanuts.online.OnlineEnv.launcherOnly(k))', src(APP / 'main/java/dev/nxnative/android/GameActivity.java'))
        n = src(ONLINE / 'Nextendo.java')
        for key in ('ONLINE', 'PID', 'TOKEN', 'COUNTRY'):
            self.assertIn('out.add(OnlineEnv.' + key + ' + "=', n, "the lines use OnlineEnv's names")
        x = src(APP / 'main/cpp/nxlaunch.c')
        self.assertIn('if (!strncmp(k, "PN_NEXTENDO_", 12)) v = "(hidden)";', x, 'nothing of the account reaches the run log (log_env): its ID, token and country')
        g = src(ROOT / 'android/app/build.gradle')
        self.assertIn("providers.gradleProperty('nxNextendoClientId')", g)
        self.assertIn("buildConfigField 'String', 'NEXTENDO_CLIENT_ID'", g)


@unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'no JDK')
class Jvm(unittest.TestCase):
    def run_test(self, cls, srcs):
        with tempfile.TemporaryDirectory() as d:
            c = subprocess.run(['javac', '-Xlint:all', '-Werror', '-encoding', 'UTF-8', '-d', d] + [str(s) for s in srcs], capture_output=True, text=True)
            self.assertEqual(c.returncode, 0, c.stderr)
            r = subprocess.run(['java', '-cp', d, cls], capture_output=True, text=True, timeout=300)
            self.assertEqual(r.returncode, 0, r.stderr + r.stdout)
            self.assertEqual(r.stdout.strip(), 'ok')

    def test_status(self):
        self.run_test('dev.peanuts.online.OnlineStatusJvmTest', [ONLINE / 'OnlineStatus.java', JVM / 'OnlineStatusJvmTest.java'])

    def test_ed25519(self):
        self.run_test('dev.peanuts.online.Ed25519JvmTest', [ONLINE / 'Ed25519.java', JVM / 'Ed25519JvmTest.java'])


if __name__ == '__main__':
    unittest.main()
