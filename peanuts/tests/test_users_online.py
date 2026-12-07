"""Settings › Users and online play on Nextendo Network (SPEC 3.6): each user connects their own account.

- NextendoTextJvmTest: every string against the UI text rules, the sign-in's failure lines for each of Nextendo.signIn's answers.
- The failure lines know exactly Nextendo.signIn's answers (the backend's constants), so a new answer cannot fall through unnoticed.
- Settings › Users: the chosen user's box ends with the Online account row, Add a user asks once (only in a build that can sign in), removing a user
  signs their account out, Nextendo's notice comes once on a device before the first sign-in, a sign-in the player leaves (back in Peanuts while it still
  waits for the browser) ends with nothing shown, and no screen has a password field.
- PlayMode starts online as the user the game starts as. The JVM part is skipped without a JDK."""
import re
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
APP = ROOT / 'android/app/src'
ONLINE = APP / 'main/java/dev/peanuts/online'
USERS = APP / 'main/java/dev/peanuts/users/UsersPage.java'
MAIN = APP / 'main/java/dev/nxnative/android/MainActivity.java'
PLAY = APP / 'main/java/dev/peanuts/play/PlayMode.java'


def src(p):
    return p.read_text(encoding='utf-8')


class Wiring(unittest.TestCase):
    def test_fail_lines_know_every_answer(self):
        n = src(ONLINE / 'Nextendo.java')
        answers = dict(re.findall(r'\b([A-Z_]+) = "([a-z_]+)"', n[n.index('public static final String CANCELLED'):n.index('// ---- What the frontend asks')]))
        self.assertEqual(set(answers), {'CANCELLED', 'NO_APPLICATION', 'BUSY', 'TIMEOUT', 'DENIED', 'MISMATCH', 'NO_TOKENS', 'NO_GAME_TOKEN', 'NETWORK', 'WAIT'})
        t = src(ONLINE / 'NextendoText.java')
        fail = t[t.index('    public static String failLine(String why) {'):]
        for name, word in answers.items():
            if name in ('CANCELLED', 'NETWORK'):
                continue   # cancelled shows nothing (OnlineAccount); network is the last line
            self.assertIn('"' + word + '"', fail, name)
        self.assertIn('if (Nextendo.CANCELLED.equals(why)) { changed.run(); return; }', src(ONLINE / 'OnlineAccount.java'))

    def test_a_sign_in_survives_peanuts_coming_back(self):
        self.assertNotIn('OnlineAccount.resumed', src(APP / 'main/java/dev/nxnative/android/MainActivity.java'), 'coming back to Peanuts ends no sign-in')
        a = src(ONLINE / 'OnlineAccount.java')
        self.assertIn('Feel.button(v -> Nextendo.cancelSignIn())', a, "the row's Cancel while the browser has the sign-in: the player's own way out")
        self.assertEqual(sum(src(f).count('cancelSignIn()') for f in (APP / 'main/java').rglob('*.java')), 2, 'Nextendo.cancelSignIn: its definition and the Cancel button, nothing else')

    def test_users_page(self):
        u = src(USERS)
        box = u[u.index('    private View box(UsersPort.User u) {'):]
        box = box[:box.index('\n    }\n')]
        self.assertTrue(box.rstrip().endswith('PUi.add(b, dev.peanuts.online.OnlineAccount.row(a, u, index, sink, this::refresh), 12);\n        return b;'.rstrip()))
        add = u[u.index('    private void addUser() {'):]
        self.assertLess(add.index('refresh();'), add.index('OnlineAccount.askAfterAdd('))
        rm = u[u.index('    private void remove(UsersPort.User u) {'):]
        self.assertLess(rm.index('UsersPort.remove(a, u.uid);'), rm.index('OnlineAccount.removed(a, u.uid);'))
        acc = src(ONLINE / 'OnlineAccount.java')
        self.assertIn('if (!Nextendo.configured()) return;', acc[acc.index('public static void askAfterAdd('):])
        self.assertIn('NOTICE_SEEN', acc[acc.index('static void connect('):])
        for f in ONLINE.glob('*.java'):
            self.assertNotIn('TYPE_TEXT_VARIATION_PASSWORD', src(f), f.name)

    def test_page_after_the_sign_in(self):
        s = src(ONLINE / 'SignInPage.java')
        ready = s[s.index('    static List<String[]> ready(Context c) {'):]
        self.assertIn('RoomBrowser.library(c)', ready[:500])
        self.assertIn('Nextendo.offered(', ready[:500])
        done = s[s.index('    static void done('):]
        self.assertLess(done.index('new Thread(() -> {'), done.index('ready(a)'), 'the library is read off the UI thread')

    def test_starts_as_its_user(self):
        p = src(PLAY)
        self.assertIn('uid = WhoPlaysActivity.startUser(a, a.getIntent(), UsersPort.defaultUid(a));', p)
        self.assertIn('Nextendo.envLines(a, uid, title)', p)
        self.assertIn('if (Nextendo.signedIn(c, u.uid)) uids.add(u.uid);', p)


@unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'no JDK')
class Jvm(unittest.TestCase):
    def test_text(self):
        with tempfile.TemporaryDirectory() as d:
            srcs = [ONLINE / 'OnlineStatus.java', ONLINE / 'NextendoText.java', APP / 'jvmtest/java/dev/peanuts/online/NextendoTextJvmTest.java']
            c = subprocess.run(['javac', '-Xlint:all', '-Werror', '-encoding', 'UTF-8', '-d', d] + [str(s) for s in srcs], capture_output=True, text=True)
            self.assertEqual(c.returncode, 0, c.stderr)
            r = subprocess.run(['java', '-cp', d, 'dev.peanuts.online.NextendoTextJvmTest'], capture_output=True, text=True)
            self.assertEqual(r.returncode, 0, r.stderr + r.stdout)
            self.assertEqual(r.stdout.strip(), 'ok')


if __name__ == '__main__':
    unittest.main()
