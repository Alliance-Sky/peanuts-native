#!/usr/bin/env python3
# A desktop window for peanuts/scripts/peanuts_build.py: pick Switch game files
# (.nsp, .xci, .nsz, .xcz, a game folder, or a .nup) and prod.keys, check the
# required tools, then import, pack, and optionally push to the phone over adb.
# Runs peanuts_build.py as a subprocess so the window and CLI make identical packs.
# Start with peanuts/scripts/peanuts-gui.bat (Windows), peanuts-gui.command (macOS),
# or peanuts-gui.sh (Linux).
import json
import os
import queue
import re
import shutil
import signal
import subprocess
import sys
import threading
import time
from pathlib import Path
from typing import Any

REPO = Path(__file__).resolve().parents[2]
BUILDER = REPO / 'peanuts/scripts/peanuts_build.py'
SETUP_WIN = REPO / 'peanuts/scripts/peanuts-setup-win.ps1'
WINDOWS = os.name == 'nt'
CONFIG_PATH = Path.home() / '.peanuts_gui.json'

sys.path.insert(0, str(REPO / 'scripts'))
try:
    import bananative_env
except ImportError:
    bananative_env = None

IMPORT_EXTS = {'.nsp', '.xci', '.nsz', '.xcz'}

RE_SPLIT = re.compile(r'^progress:\s*(\d+)/(\d+)')
RE_BUILD = re.compile(r'^progress\s+(\d+)\s+(\d+)\s*(.*)')
RE_MOD = re.compile(r'^\s+(\S+):\s+(rewriting|done|unchanged|kept)')
RE_PACK_OUT = re.compile(r'^pack:\s+(.+?)\s*$')
RE_GAME_OUT = re.compile(r'^game:\s+(.+?)(?:\s+\(dry run:.*\))?\s*$')



def windows_tool_env(base_env=None, *, is_windows=None, extra_dirs=None):
    """Return an env dict with standard Windows MSYS2/.NET/adb directories prepended to PATH."""
    env = dict(os.environ if base_env is None else base_env)
    win = WINDOWS if is_windows is None else is_windows
    if not win:
        return env
    local_app = env.get('LOCALAPPDATA', '')
    candidates = list(extra_dirs) if extra_dirs is not None else [
        r'C:\msys64\ucrt64\bin',
        r'C:\Program Files\dotnet',
        os.path.join(local_app, 'Microsoft', 'WinGet', 'Links') if local_app else '',
        os.path.join(local_app, 'Android', 'Sdk', 'platform-tools') if local_app else '',
        r'C:\platform-tools',
    ]
    cur_path = env.get('PATH', '')
    cur_parts = [x.lower() for x in cur_path.split(os.pathsep) if x]
    prepend = []
    for d in candidates:
        if d and Path(d).is_dir() and d.lower() not in cur_parts:
            prepend.append(d)
    if prepend:
        env['PATH'] = os.pathsep.join(prepend + ([cur_path] if cur_path else []))
    dotnet_cands = [Path(r'C:\Program Files\dotnet\dotnet.exe')]
    if local_app:
        dotnet_cands.append(Path(local_app) / 'Microsoft' / 'dotnet' / 'dotnet.exe')
    if not env.get('PEANUTS_DOTNET_SDK'):
        sdk_env = {k: v for k, v in env.items() if k.upper() != 'DOTNET_ROOT'}
        for dotnet_exe in dotnet_cands:
            if not dotnet_exe.is_file():
                continue
            try:
                r = subprocess.run(
                    [str(dotnet_exe), '--list-sdks'],
                    capture_output=True, text=True, timeout=10, env=sdk_env,
                    creationflags=getattr(subprocess, 'CREATE_NO_WINDOW', 0),
                )
                if any(l.strip().startswith('10.0.114') for l in r.stdout.splitlines()):
                    env['PEANUTS_DOTNET_SDK'] = str(dotnet_exe)
                    break
            except (OSError, subprocess.SubprocessError):
                pass
    return env


RE_TAG = re.compile(r'\s*\[[^\]]+\]')


def clean_game_folder_name(game_path):
    stem = Path(game_path).stem
    cleaned = RE_TAG.sub('', stem).strip()
    return cleaned or stem


def export_for_phone(game_path, pack_path, dest_root):
    """Copy only the .nup, optional .png icon, and <titleID>-work/android-pack into dest_root/<Game Name>/."""
    gp = Path(game_path)
    pp = Path(pack_path)
    if not pp.is_dir():
        raise FileNotFoundError(f'Pack folder not found: {pp}')
    if gp.is_file():
        folder_name = clean_game_folder_name(gp)
    elif gp.is_dir():
        folder_name = gp.name
    else:
        folder_name = pp.parent.name.replace('-work', '')
    target = Path(dest_root) / folder_name
    target.mkdir(parents=True, exist_ok=True)
    if gp.is_file():
        shutil.copy2(gp, target / gp.name)
        icon = gp.with_suffix('.png')
        if icon.is_file():
            shutil.copy2(icon, target / icon.name)
    elif gp.is_dir() and (gp / 'base' / 'exefs').is_dir():
        for sub in (Path('base/exefs'), Path('dlc')):
            sdir = gp / sub
            if sdir.is_dir():
                shutil.copytree(sdir, target / sub, dirs_exist_ok=True)
        ups = sorted((p for p in (gp / 'updates').iterdir() if p.is_dir() and p.name.isdigit()), key=lambda p: int(p.name)) if (gp / 'updates').is_dir() else []
        if ups:
            shutil.copytree(ups[-1], target / 'updates' / ups[-1].name, dirs_exist_ok=True)
    pack_rel = Path(pp.parent.name) / pp.name if pp.parent.name.endswith('-work') else Path(pp.name)
    pack_dest = target / pack_rel
    if pack_dest.exists():
        shutil.rmtree(pack_dest)
    pack_dest.parent.mkdir(parents=True, exist_ok=True)
    shutil.copytree(pp, pack_dest)
    return target


def find_built_importer():
    exe_name = 'nximport_cli.exe' if WINDOWS else 'nximport_cli'
    env_imp = os.environ.get('NX_IMPORTER', '').strip()
    if env_imp and Path(env_imp).is_file():
        return Path(env_imp)
    built = REPO / 'peanuts/.build/nximport' / exe_name
    return built if built.is_file() else None


def collect_import_files(inputs):
    """Return sorted list of .nsp/.xci/.nsz/.xcz files from selected files or folders."""
    found = []
    seen = set()
    for raw in inputs:
        p = Path(raw)
        if p.is_file() and p.suffix.lower() in IMPORT_EXTS:
            rp = str(p)
            if rp not in seen:
                seen.add(rp)
                found.append(rp)
        elif p.is_dir() and not (p / 'base' / 'exefs').is_dir():
            for child in sorted(p.iterdir()):
                if child.is_file() and not child.name.startswith('.') and child.suffix.lower() in IMPORT_EXTS:
                    rp = str(child)
                    if rp not in seen:
                        seen.add(rp)
                        found.append(rp)
    return found


def build_check_command(importer, keys, files):
    """Build the nximport_cli --keys <keys> check <files...> argv list."""
    if not files:
        raise ValueError('No importable files to check.')
    return [str(importer), '--keys', str(keys), 'check', *[str(f) for f in files]]

def needs_keys(inputs):
    """True when any selected input is a raw game file or non-dump folder that needs nximport_cli + prod.keys."""
    for raw in inputs:
        p = Path(raw)
        if p.suffix.lower() in IMPORT_EXTS:
            return True
        if p.is_dir() and not (p / 'base' / 'exefs').is_dir():
            return True
    return False


def default_keys_path():
    raw = os.environ.get('NX_KEYS') or str(Path.home() / '.switch' / 'prod.keys')
    p = Path(raw).expanduser()
    return str(p) if p.is_file() else ''


def load_saved_prefs():
    try:
        data = json.loads(CONFIG_PATH.read_text(encoding='utf-8'))
        return data if isinstance(data, dict) else {}
    except (OSError, ValueError):
        return {}


def save_prefs(data):
    try:
        CONFIG_PATH.write_text(json.dumps(data, indent=2), encoding='utf-8')
    except OSError:
        pass


def build_command(
    inputs,
    *,
    python_exe=None,
    keys='',
    update='',
    nup_out='',
    jobs=None,
    no_shaders=False,
    force_nup=False,
    any_version=False,
    push=False,
    dest='',
    serial='',
    dry_run=False,
):
    """Build the peanuts_build.py argv list from GUI selections."""
    if not inputs:
        raise ValueError('Select at least one game file, .nup, or folder.')
    cmd = [python_exe or sys.executable, '-u', str(BUILDER), *[str(x) for x in inputs]]
    if keys.strip():
        cmd += ['--keys', keys.strip()]
    if update.strip():
        cmd += ['--update', update.strip()]
    if nup_out.strip():
        cmd += ['--nup', nup_out.strip()]
    if force_nup:
        cmd.append('--force-nup')
    if any_version:
        cmd.append('--any-version')
    if push:
        cmd.append('--push')
        if dest.strip():
            cmd += ['--dest', dest.strip()]
        if serial.strip():
            cmd += ['--serial', serial.strip()]
    if dry_run:
        cmd.append('--dry-run')

    extra = []
    if jobs and int(jobs) > 0:
        extra += ['-J', str(int(jobs))]
    if no_shaders:
        extra.append('--no-shaders')
    if extra:
        cmd += ['--', *extra]
    return cmd


def parse_progress_line(line):
    """Parse a builder/packer stdout line into a structured UI hint dict or None."""
    m = RE_SPLIT.match(line)
    if m:
        return {'kind': 'determinate', 'done': int(m[1]), 'total': int(m[2]), 'label': 'Splitting shaders'}
    m = RE_BUILD.match(line)
    if m:
        stage = m[3].strip()
        label = 'Building shaders' + (f' ({stage})' if stage else '')
        return {'kind': 'determinate', 'done': int(m[1]), 'total': int(m[2]), 'label': label}
    m = RE_MOD.match(line)
    if m:
        return {'kind': 'stage', 'label': f'Rewriting code: {m[1]} ({m[2]})'}
    if line.startswith('shaders: splitting'):
        return {'kind': 'stage', 'label': 'Splitting shaders from game files'}
    if line.startswith('shaders: building'):
        return {'kind': 'stage', 'label': 'Building Vulkan shader library'}
    if 'nximport_cli' in line and line.startswith('+ '):
        return {'kind': 'stage', 'label': 'Importing game into .nup'}
    if 'push-pack.py' in line and line.startswith('+ '):
        return {'kind': 'stage', 'label': 'Pushing game and pack to phone (adb)'}
    m = RE_PACK_OUT.match(line)
    if m:
        return {'kind': 'pack_out', 'path': m[1]}
    m = RE_GAME_OUT.match(line)
    if m:
        return {'kind': 'game_out', 'path': m[1]}
    return None


def check_peanuts_tools():
    """Return list of (name, ok, detail, required_for) tuples for the Tools panel."""
    tool_env = windows_tool_env()
    search_path = tool_env.get('PATH')
    rows = []
    if bananative_env is not None:
        try:
            for what, ok, detail in bananative_env.check():
                rows.append((what, bool(ok), detail or '', 'pack'))
        except Exception as e:
            rows.append(('Packer env', False, str(e), 'pack'))
    else:
        rows.append(('Python', True, sys.version.split()[0], 'pack'))

    # Importer binary or build toolchain
    exe_name = 'nximport_cli.exe' if WINDOWS else 'nximport_cli'
    built_imp = REPO / 'peanuts/.build/nximport' / exe_name
    env_imp = os.environ.get('NX_IMPORTER', '')
    if env_imp and Path(env_imp).is_file():
        rows.append(('nximport_cli', True, env_imp, 'import'))
    elif built_imp.is_file():
        rows.append(('nximport_cli', True, str(built_imp), 'import'))
    else:
        has_cmake = bool(shutil.which('cmake', path=search_path))
        has_cc = bool(shutil.which('gcc', path=search_path) or shutil.which('clang', path=search_path) or shutil.which('cc', path=search_path))
        has_make = True if not WINDOWS else bool(shutil.which('mingw32-make', path=search_path))
        if has_cmake and has_cc and has_make:
            rows.append(('nximport_cli', True, 'will build from source on first import (cmake + compiler found)', 'import'))
        else:
            hint = 'install MSYS2 UCRT64 (cmake, mingw-w64-ucrt-x86_64-gcc, zlib) or pick a .nup' if WINDOWS else 'install cmake, gcc, and zlib-dev (or pick a .nup)'
            rows.append(('nximport_cli', False, hint, 'import'))

    # Desktop translator cache or .NET 10 SDK
    pc_trans = REPO / 'peanuts/.build/pc-translator'
    if pc_trans.is_dir() and any(pc_trans.glob('*.dll')):
        rows.append(('Shader translator', True, 'cached in peanuts/.build/pc-translator', 'pack'))
    else:
        dotnet = tool_env.get('PEANUTS_DOTNET_SDK') or shutil.which('dotnet', path=search_path)
        sdk_ok = False
        sdk_detail = 'install .NET SDK 10.0.114 for first-time shader build'
        if dotnet:
            try:
                sdk_env = {k: v for k, v in tool_env.items() if k.upper() != 'DOTNET_ROOT'}
                kw: dict[str, Any] = {'creationflags': subprocess.CREATE_NO_WINDOW} if WINDOWS else {}
                r = subprocess.run([dotnet, '--list-sdks'], capture_output=True, text=True, timeout=10, env=sdk_env, **kw)
                sdks = [l.strip() for l in r.stdout.splitlines() if l.strip()]
                if any(l.startswith('10.0.114') for l in sdks):
                    sdk_ok = True
                    sdk_detail = next(l for l in sdks if l.startswith('10.0.114'))
                elif sdks:
                    sdk_detail = f'found {", ".join(sdks[:2])}; .NET SDK 10.0.114 required'
            except (OSError, subprocess.SubprocessError):
                pass
        rows.append(('Shader translator', sdk_ok, sdk_detail, 'pack'))

    adb = shutil.which('adb', path=search_path)
    rows.append(('adb (for --push)', bool(adb), adb or 'optional: only needed for Push to phone', 'push'))
    return rows


def run_gui(initial_inputs=()):
    try:
        import tkinter as tk
        from tkinter import filedialog, messagebox, ttk
    except ImportError:
        sys.exit(f'[RED] {sys.executable} has no Tk: run via peanuts-gui.bat / bananative.bat or install python-tk')

    if bananative_env is not None:
        bananative_env.apply()

    class PeanutsBuilderApp:
        def __init__(self, root, initial=()):
            self.root = root
            self.proc = None
            self.q = queue.Queue()
            self.inputs = [str(Path(p).expanduser().resolve()) for p in initial]
            self.t0 = 0.0
            self.pack_out = None
            self.game_out = None
            self.tool_rows = []
            self.pending_build_cmd = None

            prefs = load_saved_prefs()
            root.title('Peanuts Native: Desktop Builder')
            root.minsize(820, 660)

            f = ttk.Frame(root, padding=10)
            f.pack(fill='both', expand=True)
            f.columnconfigure(1, weight=1)

            # Inputs
            ttk.Label(f, text='Game input(s)').grid(row=0, column=0, sticky='w')
            self.inputs_var = tk.StringVar(value='; '.join(self.inputs))
            ttk.Entry(f, textvariable=self.inputs_var, state='readonly').grid(row=0, column=1, sticky='ew', padx=6)
            ib = ttk.Frame(f)
            ib.grid(row=0, column=2, sticky='e')
            ttk.Button(ib, text='Game files...', command=self.pick_files).pack(side='left')
            ttk.Button(ib, text='Folder...', command=self.pick_folder).pack(side='left', padx=(4, 0))
            ttk.Button(ib, text='Clear', command=self.clear_inputs).pack(side='left', padx=(4, 0))

            # Keys
            ttk.Label(f, text='prod.keys').grid(row=1, column=0, sticky='w', pady=(6, 0))
            saved_keys = prefs.get('keys', '')
            if saved_keys and not Path(saved_keys).is_file():
                saved_keys = ''
            self.keys_var = tk.StringVar(value=saved_keys or default_keys_path())
            ttk.Entry(f, textvariable=self.keys_var).grid(row=1, column=1, sticky='ew', padx=6, pady=(6, 0))
            ttk.Button(f, text='Browse...', command=self.pick_keys).grid(row=1, column=2, sticky='e', pady=(6, 0))

            self.hint = ttk.Label(
                f,
                text='Pick .nsp / .xci / .nsz / .xcz files (base + update + DLC), a game folder, or a .nup file.',
                foreground='gray',
            )
            self.hint.grid(row=2, column=0, columnspan=3, sticky='w', pady=(4, 8))

            # Options
            opt = ttk.LabelFrame(f, text='Options', padding=8)
            opt.grid(row=3, column=0, columnspan=3, sticky='ew')
            opt.columnconfigure(1, weight=1)

            ttk.Label(opt, text='Workers (-J)').grid(row=0, column=0, sticky='w')
            self.jobs_var = tk.IntVar(value=min(8, os.cpu_count() or 4))
            ttk.Spinbox(opt, from_=1, to=max(1, os.cpu_count() or 16), textvariable=self.jobs_var, width=5).grid(row=0, column=1, sticky='w', padx=6)

            ttk.Label(opt, text='Update version').grid(row=0, column=2, sticky='e')
            self.update_var = tk.StringVar()
            ttk.Entry(opt, textvariable=self.update_var, width=14).grid(row=0, column=3, sticky='w', padx=6)

            self.no_shaders_var = tk.BooleanVar(value=False)
            ttk.Checkbutton(opt, text='Code only (no shaders)', variable=self.no_shaders_var).grid(row=0, column=4, sticky='w')

            ttk.Label(opt, text='Output .nup folder').grid(row=1, column=0, sticky='w', pady=(6, 0))
            self.nup_out_var = tk.StringVar()
            ttk.Entry(opt, textvariable=self.nup_out_var).grid(row=1, column=1, columnspan=3, sticky='ew', padx=6, pady=(6, 0))
            ttk.Button(opt, text='Choose...', command=self.pick_nup_out).grid(row=1, column=4, sticky='w', pady=(6, 0))

            flags = ttk.Frame(opt)
            flags.grid(row=2, column=0, columnspan=5, sticky='w', pady=(6, 0))
            self.verify_var = tk.BooleanVar(value=True)
            self.force_nup_var = tk.BooleanVar(value=False)
            self.any_version_var = tk.BooleanVar(value=False)
            self.dry_run_var = tk.BooleanVar(value=False)
            self.push_var = tk.BooleanVar(value=False)
            ttk.Checkbutton(flags, text='Verify files first (nximport_cli check)', variable=self.verify_var).pack(side='left')
            ttk.Checkbutton(flags, text='Rebuild .nup', variable=self.force_nup_var).pack(side='left', padx=(10, 0))
            ttk.Checkbutton(flags, text='Allow unlisted version', variable=self.any_version_var).pack(side='left', padx=(10, 0))
            ttk.Checkbutton(flags, text='Dry run', variable=self.dry_run_var).pack(side='left', padx=(10, 0))
            ttk.Checkbutton(flags, text='Push to phone (adb)', variable=self.push_var, command=self.toggle_push).pack(side='left', padx=(10, 0))

            push_row = ttk.Frame(opt)
            push_row.grid(row=3, column=0, columnspan=5, sticky='ew', pady=(6, 0))
            push_row.columnconfigure(1, weight=1)
            ttk.Label(push_row, text='Phone folder').grid(row=0, column=0, sticky='w')
            self.dest_var = tk.StringVar(value=prefs.get('dest', ''))
            self.dest_entry = ttk.Entry(push_row, textvariable=self.dest_var, state='disabled')
            self.dest_entry.grid(row=0, column=1, sticky='ew', padx=6)
            ttk.Label(push_row, text='ADB serial').grid(row=0, column=2, sticky='e')
            self.serial_var = tk.StringVar()
            self.serial_entry = ttk.Entry(push_row, textvariable=self.serial_var, width=18, state='disabled')
            self.serial_entry.grid(row=0, column=3, sticky='w', padx=(6, 0))

            # Tools panel
            tf = ttk.LabelFrame(f, text='Tools', padding=8)
            tf.grid(row=4, column=0, columnspan=3, sticky='ew', pady=8)
            tf.columnconfigure(0, weight=1)
            self.tools_lbl = ttk.Label(tf, text='Checking tools...', justify='left')
            self.tools_lbl.grid(row=0, column=0, sticky='w')
            tb = ttk.Frame(tf)
            tb.grid(row=0, column=1, sticky='ne', padx=(8, 0))
            if WINDOWS:
                self.setup_btn = ttk.Button(tb, text='Install Windows tools...', command=self.install_win_tools)
                self.setup_btn.pack(side='left')
            ttk.Button(tb, text='Re-check', command=self.recheck_tools).pack(side='left', padx=(4, 0))

            # Action row
            act = ttk.Frame(f)
            act.grid(row=5, column=0, columnspan=3, sticky='ew')
            act.columnconfigure(1, weight=1)
            self.go_btn = ttk.Button(act, text='Build', command=self.start, state='disabled')
            self.go_btn.grid(row=0, column=0)
            self.bar = ttk.Progressbar(act, mode='determinate', maximum=1000)
            self.bar.grid(row=0, column=1, sticky='ew', padx=8)
            self.stop_btn = ttk.Button(act, text='Stop', command=self.stop, state='disabled')
            self.stop_btn.grid(row=0, column=2)
            self.open_btn = ttk.Button(act, text='Open output', command=self.open_output, state='disabled')
            self.open_btn.grid(row=0, column=3, padx=(4, 0))
            self.export_btn = ttk.Button(act, text='Export for phone...', command=self.export_phone, state='disabled')
            self.export_btn.grid(row=0, column=4, padx=(4, 0))

            self.stage_lbl = ttk.Label(f, text='')
            self.stage_lbl.grid(row=6, column=0, columnspan=3, sticky='w', pady=(4, 4))

            # Log
            lf = ttk.Frame(f)
            lf.grid(row=7, column=0, columnspan=3, sticky='nsew')
            f.rowconfigure(7, weight=1)
            self.log = tk.Text(lf, height=15, wrap='word', font=('Consolas', 10) if WINDOWS else ('Menlo', 11), state='disabled')
            sb = ttk.Scrollbar(lf, command=self.log.yview)
            self.log['yscrollcommand'] = sb.set
            self.log.pack(side='left', fill='both', expand=True)
            sb.pack(side='right', fill='y')
            self.log.tag_configure('red', foreground='#d03030')
            self.log.tag_configure('me', foreground='gray')

            self.update_controls()
            threading.Thread(target=lambda: self.q.put(('tools', check_peanuts_tools())), daemon=True).start()
            root.protocol('WM_DELETE_WINDOW', self.close)
            root.after(100, self.pump)

        def pick_files(self):
            paths = filedialog.askopenfilenames(
                title='Select game file(s)',
                filetypes=[
                    ('Switch packages', '*.nsp *.xci *.nsz *.xcz *.nup'),
                    ('All files', '*'),
                ],
            )
            if paths:
                self.inputs = list(paths)
                self.inputs_var.set('; '.join(self.inputs))
                self._reset_outputs()
                self.update_controls()

        def pick_folder(self):
            p = filedialog.askdirectory(title='Select game folder or dump folder', mustexist=True)
            if p:
                self.inputs = [p]
                self.inputs_var.set(p)
                self._reset_outputs()
                self.update_controls()

        def clear_inputs(self):
            self.inputs = []
            self.inputs_var.set('')
            self._reset_outputs()
            self.update_controls()

        def _reset_outputs(self):
            self.pack_out = None
            self.game_out = None
            self.export_btn.configure(state='disabled')

        def pick_keys(self):
            p = filedialog.askopenfilename(title='Select prod.keys', filetypes=[('Keys', '*.keys'), ('All files', '*')])
            if p:
                self.keys_var.set(p)
                prefs = load_saved_prefs()
                prefs['keys'] = p
                save_prefs(prefs)
                self.update_controls()

        def pick_nup_out(self):
            p = filedialog.askdirectory(title='Output folder for .nup and pack')
            if p:
                self.nup_out_var.set(p)

        def toggle_push(self):
            st = 'normal' if self.push_var.get() else 'disabled'
            self.dest_entry.configure(state=st)
            self.serial_entry.configure(state=st)

        def update_controls(self):
            need_k = needs_keys(self.inputs) if self.inputs else False
            if self.inputs:
                if need_k and not Path(self.keys_var.get().strip()).is_file():
                    self.hint.configure(text='Select your prod.keys file to import .nsp / .xci / .nsz / .xcz files.', foreground='#d03030')
                else:
                    self.hint.configure(text=f'{len(self.inputs)} input(s) selected. Ready to build.', foreground='gray')
            else:
                self.hint.configure(text='Pick .nsp / .xci / .nsz / .xcz files (base + update + DLC), a game folder, or a .nup file.', foreground='gray')
            can_go = bool(self.inputs) and self.proc is None
            self.go_btn.configure(state='normal' if can_go else 'disabled')

        def recheck_tools(self):
            self.tools_lbl.configure(text='Checking tools...')
            threading.Thread(target=lambda: self.q.put(('tools', check_peanuts_tools())), daemon=True).start()

        def install_win_tools(self):
            if self.proc is not None:
                return
            if not messagebox.askyesno(
                'Install Windows tools',
                'This uses winget to install .NET SDK 10, MSYS2 UCRT64 (gcc, cmake, zlib), and Android Platform Tools (adb). Continue?',
            ):
                return
            cmd = ['powershell', '-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', str(SETUP_WIN)]
            self.clear_log()
            self.say('$ ' + ' '.join(cmd), 'me')
            group: dict[str, Any] = {'creationflags': subprocess.CREATE_NEW_PROCESS_GROUP | subprocess.CREATE_NO_WINDOW}
            self.proc = subprocess.Popen(
                cmd,
                stdin=subprocess.DEVNULL,
                stdout=subprocess.PIPE,
                stderr=subprocess.STDOUT,
                text=True,
                encoding='utf-8',
                errors='replace',
                bufsize=1,
                cwd=str(REPO),
                **group,
            )
            self.t0 = time.monotonic()
            self.stage_lbl.configure(text='Installing Windows tools (this may take a few minutes)...')
            self.bar.configure(mode='indeterminate')
            self.bar.start(15)
            if WINDOWS:
                self.setup_btn.configure(state='disabled')
            self.go_btn.configure(state='disabled')
            self.stop_btn.configure(state='normal')
            threading.Thread(target=self.read_proc, args=(self.proc, 'setup'), daemon=True).start()

        def start(self):
            if needs_keys(self.inputs) and not Path(self.keys_var.get().strip()).is_file():
                messagebox.showerror('prod.keys missing', 'Importing .nsp / .xci / .nsz / .xcz files requires your prod.keys file.')
                return
            missing = []
            for what, ok, _, req in self.tool_rows:
                if ok:
                    continue
                if req == 'pack' or (req == 'import' and needs_keys(self.inputs)) or (req == 'push' and self.push_var.get()):
                    missing.append(what)
            if missing and not messagebox.askyesno('Tools missing', f'Missing: {", ".join(missing)}. Start anyway?'):
                return

            prefs = load_saved_prefs()
            if self.keys_var.get().strip():
                prefs['keys'] = self.keys_var.get().strip()
            if self.dest_var.get().strip():
                prefs['dest'] = self.dest_var.get().strip()
            save_prefs(prefs)

            cmd = build_command(
                self.inputs,
                keys=self.keys_var.get(),
                update=self.update_var.get(),
                nup_out=self.nup_out_var.get(),
                jobs=self.jobs_var.get(),
                no_shaders=self.no_shaders_var.get(),
                force_nup=self.force_nup_var.get(),
                any_version=self.any_version_var.get(),
                push=self.push_var.get(),
                dest=self.dest_var.get(),
                serial=self.serial_var.get(),
                dry_run=self.dry_run_var.get(),
            )
            self.clear_log()
            self.pack_out = None
            self.game_out = None
            self.pending_build_cmd = None
            self.t0 = time.monotonic()

            check_files = collect_import_files(self.inputs) if (self.verify_var.get() and not self.dry_run_var.get()) else []
            importer = find_built_importer() if check_files else None
            if check_files and importer is not None:
                self.pending_build_cmd = cmd
                chk_cmd = build_check_command(importer, self.keys_var.get().strip(), check_files)
                self._launch_proc(chk_cmd, 'Checking base/update/DLC files for corruption (nximport_cli check)...', mode='check')
            else:
                if check_files and importer is None:
                    self.say('note: nximport_cli is not built yet; peanuts_build.py will compile it and verify during import.', 'me')
                self._launch_proc(cmd, 'Starting build...', mode='build')

        def _launch_proc(self, cmd, stage_text, mode='build'):
            self.say('$ ' + ' '.join(cmd), 'me')
            group: dict[str, Any] = (
                {'creationflags': subprocess.CREATE_NEW_PROCESS_GROUP | subprocess.CREATE_NO_WINDOW}
                if WINDOWS
                else {'start_new_session': True}
            )
            self.proc = subprocess.Popen(
                cmd,
                stdin=subprocess.DEVNULL,
                stdout=subprocess.PIPE,
                stderr=subprocess.STDOUT,
                text=True,
                encoding='utf-8',
                errors='replace',
                bufsize=1,
                cwd=str(REPO),
                env=dict(windows_tool_env(), PYTHONUNBUFFERED='1', PYTHONUTF8='1'),
                **group,
            )
            self.stage_lbl.configure(text=stage_text)
            self.bar.configure(mode='indeterminate')
            self.bar.start(15)
            self.go_btn.configure(state='disabled')
            self.stop_btn.configure(state='normal')
            self.open_btn.configure(state='disabled')
            self.export_btn.configure(state='disabled')
            threading.Thread(target=self.read_proc, args=(self.proc, mode), daemon=True).start()

        def read_proc(self, p, mode='build'):
            for line in p.stdout:
                s = line.rstrip('\r\n')
                if mode == 'setup' and s.strip() in {'', '-', '\\', '|', '/'}:
                    continue
                self.q.put(('line', s))
            self.q.put(('exit', p.wait(), mode))

        def stop(self):
            if self.proc and self.proc.poll() is None:
                if WINDOWS:
                    try:
                        self.proc.send_signal(signal.CTRL_BREAK_EVENT)
                        self.proc.wait(timeout=3)
                    except (OSError, subprocess.TimeoutExpired):
                        if self.proc.poll() is None:
                            subprocess.run(['taskkill', '/PID', str(self.proc.pid), '/T', '/F'], capture_output=True, creationflags=subprocess.CREATE_NO_WINDOW)
                else:
                    try:
                        os.killpg(self.proc.pid, signal.SIGTERM)
                    except ProcessLookupError:
                        pass
                self.pending_build_cmd = None
                self.say('Stopping...', 'me')

        def close(self):
            if self.proc and self.proc.poll() is None:
                if not messagebox.askyesno('Building', 'A build is running. Stop it and quit?'):
                    return
                self.stop()
            self.root.destroy()

        def open_output(self):
            target = self.pack_out or self.game_out or (self.nup_out_var.get().strip() if self.nup_out_var.get().strip() else None)
            if not target and self.inputs:
                target = str(Path(self.inputs[0]).parent)
            if not target:
                return
            p = Path(target)
            d = p if p.is_dir() else p.parent
            if not d.is_dir():
                return
            if WINDOWS:
                os.startfile(str(d))
            elif sys.platform == 'darwin':
                subprocess.run(['open', str(d)])
            else:
                subprocess.run(['xdg-open', str(d)])

        def export_phone(self):
            if self.proc is not None or not self.pack_out:
                return
            dest = filedialog.askdirectory(title='Choose destination folder or microSD card')
            if not dest:
                return
            self.export_btn.configure(state='disabled')
            self.go_btn.configure(state='disabled')
            self.stage_lbl.configure(text='Exporting clean phone folder (skipping android-shaders)...')
            self.bar.configure(mode='indeterminate')
            self.bar.start(15)
            def work():
                try:
                    out = export_for_phone(self.game_out or '', self.pack_out, dest)
                    self.q.put(('export_done', out, None))
                except Exception as e:
                    self.q.put(('export_done', None, e))
            threading.Thread(target=work, daemon=True).start()

        def say(self, s, tag=None):
            self.log.configure(state='normal')
            self.log.insert('end', s + '\n', tag or ())
            self.log.see('end')
            self.log.configure(state='disabled')

        def clear_log(self):
            self.log.configure(state='normal')
            self.log.delete('1.0', 'end')
            self.log.configure(state='disabled')

        def pump(self):
            try:
                while True:
                    self.handle(self.q.get_nowait())
            except queue.Empty:
                pass
            self.root.after(100, self.pump)

        def handle(self, ev):
            if ev[0] == 'line':
                s = ev[1]
                self.say(s, 'red' if '[RED]' in s or s.startswith('peanuts_build:') else None)
                hint = parse_progress_line(s)
                if hint:
                    if hint['kind'] == 'determinate':
                        if str(self.bar['mode']) != 'determinate':
                            self.bar.stop()
                            self.bar.configure(mode='determinate')
                        self.bar['value'] = 1000 * hint['done'] / max(1, hint['total'])
                        el = time.monotonic() - self.t0
                        self.stage_lbl.configure(text=f"{hint['label']}: {hint['done']:,} / {hint['total']:,} ({el / 60:.1f} min)")
                    elif hint['kind'] == 'stage':
                        self.stage_lbl.configure(text=hint['label'])
                    elif hint['kind'] == 'pack_out':
                        self.pack_out = hint['path']
                    elif hint['kind'] == 'game_out':
                        self.game_out = hint['path']
            elif ev[0] == 'exit':
                rc, mode, el = ev[1], ev[2], time.monotonic() - self.t0
                self.proc = None
                if mode == 'check':
                    next_cmd = self.pending_build_cmd
                    self.pending_build_cmd = None
                    if rc == 0 and next_cmd is not None:
                        self.say('File verification passed. Starting build...', 'me')
                        self._launch_proc(next_cmd, 'Starting build...', mode='build')
                        return
                    self.bar.stop()
                    self.bar.configure(mode='determinate')
                    self.bar['value'] = 0
                    self.stage_lbl.configure(text=f'File verification failed (exit code {rc}) - build cancelled. See log above.')
                    self.say(f'[RED] nximport_cli check failed (exit code {rc}); build cancelled.', 'red')
                    self.stop_btn.configure(state='disabled')
                    self.update_controls()
                    return

                self.bar.stop()
                self.bar.configure(mode='determinate')
                if rc == 0:
                    self.bar['value'] = 1000
                    if mode == 'setup':
                        self.stage_lbl.configure(text=f'Tools setup finished in {el / 60:.1f} min.')
                    elif self.push_var.get():
                        self.stage_lbl.configure(text=f'Done and pushed to phone in {el / 60:.1f} min.')
                    else:
                        self.stage_lbl.configure(text=f'Done in {el / 60:.1f} min. Copy .nup, .png, and <titleID>-work/android-pack (skip android-shaders), or click Export for phone.')
                        if self.pack_out:
                            self.say('', 'me')
                            self.say('Copy these to your phone (do NOT copy android-shaders):', 'me')
                            if self.game_out:
                                self.say(f'  1. {self.game_out}', 'me')
                                icon = Path(self.game_out).with_suffix('.png')
                                if icon.is_file():
                                    self.say(f'  2. {icon}', 'me')
                            self.say(f'  3. {self.pack_out}', 'me')
                else:
                    self.bar['value'] = 0
                    self.stage_lbl.configure(text=f'Stopped (exit code {rc}) after {el / 60:.1f} min. See the log above.')
                self.stop_btn.configure(state='disabled')
                self.open_btn.configure(state='normal')
                self.update_controls()
                if mode == 'setup':
                    if WINDOWS:
                        self.setup_btn.configure(state='normal')
                    self.recheck_tools()
                elif rc == 0 and self.pack_out and not self.dry_run_var.get():
                    self.export_btn.configure(state='normal')
            elif ev[0] == 'export_done':
                out, err = ev[1], ev[2]
                self.bar.stop()
                self.bar.configure(mode='determinate')
                if err:
                    self.bar['value'] = 0
                    self.stage_lbl.configure(text=f'Export failed: {err}')
                    self.say(f'[RED] Export failed: {err}', 'red')
                else:
                    self.bar['value'] = 1000
                    self.stage_lbl.configure(text=f'Exported clean phone folder to {out}')
                    self.say(f'Exported clean phone folder: {out}', 'me')
                self.export_btn.configure(state='normal')
                self.update_controls()
            elif ev[0] == 'tools':
                self.tool_rows = ev[1]
                lines = [
                    f"[{'OK' if ok else 'MISSING'}] {what}" + (f' - {detail}' if detail else '')
                    for what, ok, detail, _ in self.tool_rows
                ]
                self.tools_lbl.configure(text='\n'.join(lines))

    root = tk.Tk()
    PeanutsBuilderApp(root, initial_inputs)
    root.mainloop()


def main():
    run_gui(sys.argv[1:])


if __name__ == '__main__':
    main()
