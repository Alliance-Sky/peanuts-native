"""Headless unit tests for peanuts/scripts/peanuts_gui.py (no display or Tk needed)."""
import importlib.util
import tempfile
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location('peanuts_gui', REPO / 'peanuts/scripts/peanuts_gui.py')
MOD = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MOD)


class PeanutsGuiTest(unittest.TestCase):
    def test_needs_keys(self):
        with tempfile.TemporaryDirectory() as td:
            p = Path(td)
            self.assertTrue(MOD.needs_keys([str(p / 'game.nsp')]))
            self.assertTrue(MOD.needs_keys([str(p / 'update.nsz')]))
            self.assertFalse(MOD.needs_keys([str(p / 'game.nup')]))
            dump = p / 'dump'
            (dump / 'base' / 'exefs').mkdir(parents=True)
            self.assertFalse(MOD.needs_keys([str(dump)]))
            raw_dir = p / 'raw'
            raw_dir.mkdir()
            self.assertTrue(MOD.needs_keys([str(raw_dir)]))

    def test_build_command_basic_and_push(self):
        cmd = MOD.build_command(
            ['base.nsp', 'upd.nsp'],
            python_exe='python3',
            keys='/k/prod.keys',
            update='524288',
            nup_out='/out',
            jobs=5,
            no_shaders=True,
            force_nup=True,
            any_version=True,
            push=True,
            dest='/sdcard/Peanut Roms/Game',
            serial='ABC123',
            dry_run=True,
        )
        self.assertEqual(cmd[:5], ['python3', '-u', str(MOD.BUILDER), 'base.nsp', 'upd.nsp'])
        self.assertIn('--keys', cmd)
        self.assertIn('/k/prod.keys', cmd)
        self.assertIn('--update', cmd)
        self.assertIn('524288', cmd)
        self.assertIn('--nup', cmd)
        self.assertIn('--force-nup', cmd)
        self.assertIn('--any-version', cmd)
        self.assertIn('--push', cmd)
        self.assertIn('--dest', cmd)
        self.assertIn('--serial', cmd)
        self.assertIn('--dry-run', cmd)
        sep = cmd.index('--')
        self.assertEqual(cmd[sep + 1:], ['-J', '5', '--no-shaders'])

    def test_build_command_requires_inputs(self):
        with self.assertRaises(ValueError):
            MOD.build_command([])

    def test_parse_progress_line(self):
        self.assertEqual(
            MOD.parse_progress_line('progress: 7/8'),
            {'kind': 'determinate', 'done': 7, 'total': 8, 'label': 'Splitting shaders'},
        )
        self.assertEqual(
            MOD.parse_progress_line('progress 38 87 translate'),
            {'kind': 'determinate', 'done': 38, 'total': 87, 'label': 'Building shaders (translate)'},
        )
        self.assertEqual(
            MOD.parse_progress_line('  main: rewriting'),
            {'kind': 'stage', 'label': 'Rewriting code: main (rewriting)'},
        )
        self.assertEqual(
            MOD.parse_progress_line('pack:   /tmp/pack'),
            {'kind': 'pack_out', 'path': '/tmp/pack'},
        )
        self.assertEqual(
            MOD.parse_progress_line('game:   /tmp/Game.nup  (dry run: nothing was written)'),
            {'kind': 'game_out', 'path': '/tmp/Game.nup'},
        )
        self.assertIsNone(MOD.parse_progress_line('unrelated line'))

    def test_check_peanuts_tools_shape(self):
        rows = MOD.check_peanuts_tools()
        names = [r[0] for r in rows]
        self.assertIn('nximport_cli', names)
        self.assertIn('Shader translator', names)
        self.assertIn('adb (for --push)', names)



    def test_windows_tool_env_prepends_existing_dirs(self):
        with tempfile.TemporaryDirectory() as td:
            d = Path(td) / 'ucrt64' / 'bin'
            d.mkdir(parents=True)
            env = MOD.windows_tool_env({'PATH': '/usr/bin', 'DOTNET_ROOT': '/conda/dotnet'}, is_windows=True, extra_dirs=[str(d)])
            self.assertEqual(env['DOTNET_ROOT'], '/conda/dotnet')
            self.assertTrue(env['PATH'].startswith(str(d)))
            env_posix = MOD.windows_tool_env({'PATH': '/usr/bin'}, is_windows=False, extra_dirs=[str(d)])
            self.assertEqual(env_posix['PATH'], '/usr/bin')
            self.assertTrue(MOD.SETUP_WIN.is_file())



    def test_export_for_phone_skips_android_shaders(self):
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            nup = root / 'Persona 4 Golden [010062B01525C000][v131072].nup'
            png = root / 'Persona 4 Golden [010062B01525C000][v131072].png'
            nup.write_bytes(b'nup')
            png.write_bytes(b'png')
            work = root / '010062B01525C000-work'
            pack = work / 'android-pack'
            shaders = work / 'android-shaders'
            pack.mkdir(parents=True)
            shaders.mkdir(parents=True)
            (pack / 'pack.tsv').write_text('ok', encoding='utf-8')
            (shaders / 'cache.bin').write_bytes(b'cache')
            dest = root / 'sdcard'
            out = MOD.export_for_phone(nup, pack, dest)
            self.assertEqual(out, dest / 'Persona 4 Golden')
            self.assertTrue((out / nup.name).is_file())
            self.assertTrue((out / png.name).is_file())
            self.assertTrue((out / '010062B01525C000-work' / 'android-pack' / 'pack.tsv').is_file())
            self.assertFalse((out / '010062B01525C000-work' / 'android-shaders').exists())



    def test_collect_import_files_and_check_command(self):
        with tempfile.TemporaryDirectory() as td:
            root = Path(td)
            f1 = root / 'base.nsp'
            f2 = root / 'update.nsz'
            f3 = root / 'dlc.xci'
            f4 = root / 'readme.txt'
            for f in (f1, f2, f3, f4):
                f.write_bytes(b'x')
            found = MOD.collect_import_files([str(root)])
            self.assertEqual(found, [str(f1), str(f3), str(f2)])
            cmd = MOD.build_check_command('/bin/nximport_cli', '/k/prod.keys', found)
            self.assertEqual(cmd[:4], ['/bin/nximport_cli', '--keys', '/k/prod.keys', 'check'])
            self.assertEqual(cmd[4:], found)


if __name__ == '__main__':
    unittest.main()
