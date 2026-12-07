"""Nextendo's friends, profil and history scopes, the data side (dev.peanuts.online.NextendoFriends, NextendoProfile, NextendoHistory, NextendoImages).

- NextendoSocialJvmTest: against the account test's fake Nextendo, a 300-friend list and one more (cut at 300), names as plain text, blocked and recent
  players, the live counts, histories, every write only with a confirm of that very change, Nextendo's 404, 400 and 409 on a request, appear offline, the
  flag, the name, a scope the sign-in lacks (no call), pictures only from nextendo.network over https within their limits. No log line holds a token.
- The sources: a confirm is made by nothing but a confirm's own button (no other source makes one), the game's process never reaches these scopes, and
  nothing renders Nextendo's text as HTML. The JVM part is skipped without a JDK."""
import re
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
APP = ROOT / 'android/app/src'
MAIN = APP / 'main/java'
ONLINE = MAIN / 'dev/peanuts/online'
JVM = APP / 'jvmtest/java/dev/peanuts/online'


def src(p):
    return Path(p).read_text(encoding='utf-8')


class Sources(unittest.TestCase):
    def test_confirms_only_from_a_confirm(self):
        makers = [f for f in MAIN.rglob('*.java') if 'new Confirmed(' in src(f)]
        for f in makers:   # the UI's confirm buttons only: a click listener of a dialog's positive button
            for line in src(f).splitlines():
                if 'new Confirmed(' in line:
                    self.assertRegex(line, r'setPositiveButton|onConfirm|confirmed\(', f'{f.name}: a Confirmed outside a confirm: {line.strip()}')

    def test_never_from_the_game(self):
        for name in ('NextendoProvider.java', 'OnlineBeat.java', 'NextendoSession.java'):
            s = src(ONLINE / name)
            for scope in ('NextendoFriends', 'NextendoProfile', 'NextendoHistory'):
                self.assertNotIn(scope, s, f"{name}: the game's beat never reaches {scope}")

    def test_text_not_html(self):
        for f in ONLINE.glob('*.java'):
            self.assertNotRegex(src(f), r'Html\.fromHtml|loadData|WebView', f.name + ": Nextendo's text is shown as plain text")


@unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'no JDK')
class Jvm(unittest.TestCase):
    def test_social_against_a_fake_nextendo(self):
        srcs = [ONLINE / f for f in ('NextendoJson.java', 'NextendoApi.java', 'NextendoAccount.java', 'NextendoSignIn.java', 'NextendoCatalog.java', 'NextendoFriends.java',
                                     'NextendoProfile.java', 'NextendoHistory.java', 'NextendoImages.java', 'Confirmed.java', 'OnlineStatus.java', 'Ed25519.java')]
        srcs += [JVM / 'NextendoAccountJvmTest.java', JVM / 'NextendoSocialJvmTest.java']
        with tempfile.TemporaryDirectory() as d:
            c = subprocess.run(['javac', '-Xlint:all', '-Werror', '-encoding', 'UTF-8', '-d', d] + [str(s) for s in srcs], capture_output=True, text=True)
            self.assertEqual(c.returncode, 0, c.stderr)
            r = subprocess.run(['java', '-cp', d, 'dev.peanuts.online.NextendoSocialJvmTest'], capture_output=True, text=True, timeout=120)
            self.assertEqual(r.returncode, 0, r.stderr + r.stdout)
            self.assertEqual(r.stdout.strip(), 'ok')


if __name__ == '__main__':
    unittest.main()
