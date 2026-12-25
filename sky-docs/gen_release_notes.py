#!/usr/bin/env python3
"""Generate plain-English GitHub release notes for Peanuts Dev (sky-perf)."""

import argparse
import re
import subprocess
import sys
from pathlib import Path


DOC_CI_PREFIXES = ("sky-docs/", "peanuts-docs/", ".github/")
DOC_CI_FILES = {"PEANUTS.md", "README.md", "android/README.md"}

# (path substring, new_bullet, fix_bullet)
SUBSYSTEM_RULES = [
    (
        "Update",
        "**In-app updates:** Improved automatic update notifications, changelogs, and in-app downloads.",
        "**In-app updater:** Fixed issues with checking for or installing updates inside the app.",
    ),
    (
        "vka_draw.c",
        "**Draw-path performance:** Reduced CPU replay overhead across descriptor binding, UBO/SSBO lookups, and draw-state tracking.",
        "**Draw-path stability:** Fixed draw-state, descriptor binding, or resolution-scale ordering issues in the Vulkan replay.",
    ),
    (
        "vka_resscale",
        "**Resolution scaling:** Improved resolution-scaled texture fetch tracking so mixed-scale scenes stay crisp.",
        "**Resolution scaling:** Fixed resolution-scale texture fetch and storage-image edge cases.",
    ),
    (
        "vka_gbar",
        "**GPU barrier optimization:** Reduced redundant full-GPU pipeline stalls by folding and scoping compute/transfer barriers.",
        "**GPU synchronization:** Fixed GPU pipeline barrier ordering and synchronization edge cases.",
    ),
    (
        "vka_tf",
        "**Transform feedback:** Batched consecutive transform feedback captures and control writes to avoid extra render-pass splits.",
        "**Transform feedback:** Fixed transform feedback capture hazard tracking and synchronization issues.",
    ),
    (
        "vka_exec.c",
        "**Frame pacing & rendering:** Improved graphics command batching and replay performance.",
        "**Frame pacing & stutter fix:** Fixed rendering batch/barrier issues that could cause FPS drops or GPU spikes.",
    ),
    (
        "vka_mem.c",
        "**Memory & texture tracking:** Reduced background CPU overhead while games stream and update memory.",
        "**Memory tracking stability:** Fixed edge cases in background texture and memory tracking.",
    ),
    (
        "vka_tex.c",
        "**Texture streaming:** Faster texture handling with lower CPU overhead.",
        "**Texture handling:** Fixed texture upload and caching stability issues.",
    ),
    (
        "vka_pso.c",
        "**Shader & pipeline loading:** Improved shader compilation and pipeline caching to reduce stutter.",
        "**Shader & pipeline stability:** Fixed pipeline compilation stalls and caching issues.",
    ),
    (
        "vka_shader.c",
        "**Shader performance:** Faster shader loading and lower memory usage.",
        "**Shader stability:** Fixed shader loading and cache edge cases.",
    ),
    (
        "vka_spvpatch",
        "**Shader patching:** Added runtime SPIR-V shader patching improvements.",
        "**Shader patching:** Fixed SPIR-V runtime patching edge cases.",
    ),
    (
        "vka_tbuf",
        "**Texel buffers:** Improved texel-buffer tracking and storage-buffer copy performance.",
        "**Texel buffers:** Fixed texel-buffer synchronization and storage-copy edge cases.",
    ),
    (
        "vka_bind",
        "**Descriptor binding:** Reduced per-draw shader binding and bindless-pool lookup overhead.",
        "**Descriptor binding:** Fixed shader binding and bindless-pool edge cases.",
    ),
    (
        "nvn_dirty.c",
        "**Dirty-page tracking:** Reduced CPU overhead in guest memory dirty-page tracking.",
        "**Dirty-page tracking:** Fixed race conditions and edge cases in guest memory dirty-page tracking.",
    ),
    (
        "hle_nvn.c",
        "**NVN frontend:** Reduced CPU overhead in shader program and texture tracking.",
        "**NVN frontend:** Fixed shader program lookup and texture-tracking stability issues.",
    ),
    (
        "nxlaunch.c",
        "**CPU thread scheduling:** Improved big.LITTLE core classification and thread affinity.",
        "**CPU thread scheduling:** Fixed big.LITTLE core classification and thread-pinning edge cases.",
    ),
    (
        "dm_pack.c",
        "**On-device packer:** Improved CPU core selection during on-device builds.",
        "**On-device packer:** Fixed CPU core classification issues during on-device builds.",
    ),
    (
        "peanuts_gpufloor.c",
        "**GPU clock pacing:** Tuned Adreno/Turnip GPU clock pacing for steadier frame times with less heat.",
        "**GPU clock stability:** Fixed GPU clock-floor pacing issues on Snapdragon/Turnip devices.",
    ),
    (
        "vka_dev.c",
        "**GPU & thermal management:** Improved automatic GPU clock scaling and thermal headroom handling.",
        "**GPU & sync stability:** Fixed device fence, memory, and GPU clock-floor edge cases.",
    ),
    (
        "vka_perf.c",
        "**Adaptive performance:** Improved Android performance-hint scaling for smoother frame pacing.",
        "**Adaptive performance:** Fixed performance-hint scaling edge cases.",
    ),
    (
        "vka_present.c",
        "**Display & presentation:** Improved swapchain handling and frame presentation.",
        "**Display & swapchain stability:** Fixed screen-resume and swapchain recovery issues.",
    ),
    (
        "vka_framegen.c",
        "**Frame generation:** Improved frame-generation smoothness and memory handling.",
        "**Frame generation:** Fixed frame-generation stability issues.",
    ),
    (
        "hle_fpslock",
        "**Frame-rate pacing:** Improved elapsed-tick smoothing and frame-limiter pacing for steadier motion during slowdowns.",
        "**Frame-rate pacing:** Fixed frame-limiter and cutscene interval pacing issues.",
    ),
    (
        "hle_audio",
        "**Audio performance:** Reduced audio buffer copy overhead.",
        "**Audio stability:** Fixed audio playback and teardown issues.",
    ),
    (
        "hle_audren",
        "**Audio performance:** Improved audio renderer responsiveness.",
        "**Audio stability:** Fixed audio renderer stalls and teardown issues.",
    ),
    (
        "dm/games/",
        "**Game compatibility:** Updated game-specific profiles and optimizations.",
        "**Game compatibility:** Fixed game-specific bugs and compatibility issues.",
    ),
    (
        "android/",
        "**Android app:** General launcher, settings, and UI improvements.",
        "**Android app:** Fixed launcher and UI issues.",
    ),
]

FIX_RE = re.compile(
    r"\b(fix|fixes|fixed|drop|revert|guard|crash|hang|leak|harden|oom|race|deadlock|spike|stutter)\b",
    re.I,
)

HOW_TO_UPDATE = (
    "### How to Update\n"
    "- Install directly over your existing **Peanuts Dev** app. "
    "Do **not** uninstall first, or Android will erase your saves and built games.\n"
)


def git(*args: str) -> str:
    return subprocess.check_output(["git", *args], text=True, stderr=subprocess.DEVNULL).strip()


def prev_sky_tag(current_tag: str) -> str:
    tags = git("tag", "--list", "sky-perf-*", "--sort=-creatordate").splitlines()
    for t in tags:
        if t and t != current_tag:
            return t
    return ""


def is_doc_or_ci(path: str) -> bool:
    return path in DOC_CI_FILES or any(path.startswith(p) for p in DOC_CI_PREFIXES)


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--tag", default="")
    ap.add_argument("--version", default="")
    ap.add_argument("--out", default="")
    ap.add_argument("--force-auto", action="store_true", help="Ignore RELEASE_NOTES.md and preview auto output")
    args = ap.parse_args()

    prev = prev_sky_tag(args.tag)
    notes_file = Path("sky-docs/RELEASE_NOTES.md")

    # Use hand-written sky-docs/RELEASE_NOTES.md if edited since previous release tag
    if not args.force_auto and notes_file.is_file() and notes_file.stat().st_size > 0:
        if not prev:
            out_text = notes_file.read_text().strip() + "\n"
            write_out(out_text, args.out)
            return 0
        changed = git("diff", "--name-only", f"{prev}..HEAD", "--", str(notes_file))
        if changed:
            out_text = notes_file.read_text().strip() + "\n"
            write_out(out_text, args.out)
            return 0

    rev_range = f"{prev}..HEAD" if prev else "HEAD~20..HEAD"
    try:
        revs = git("rev-list", "--no-merges", rev_range).splitlines()
    except subprocess.CalledProcessError:
        revs = git("rev-list", "--no-merges", "-n", "20", "HEAD").splitlines()

    whats_new: list[str] = []
    whats_fixed: list[str] = []

    def add_unique(lst: list[str], item: str) -> None:
        if item not in lst:
            lst.append(item)

    for rev in revs:
        files = git("diff-tree", "--no-commit-id", "--name-only", "-r", rev).splitlines()
        code_files = [f for f in files if f and not is_doc_or_ci(f)]
        if not code_files:
            continue

        subj = git("show", "-s", "--format=%s", rev)
        body = git("show", "-s", "--format=%b", rev)
        is_fix = bool(FIX_RE.search(subj))

        # 1. Explicit plain-English commit trailers (Notes: / New: / Fix:)
        explicit = False
        for line in body.splitlines():
            m = re.match(r"^\s*(Notes|New|Fix)\s*:\s*(.+)$", line, re.I)
            if m:
                kind = m.group(1).lower()
                text = m.group(2).strip()
                if kind == "fix" or (kind == "notes" and is_fix):
                    add_unique(whats_fixed, text)
                else:
                    add_unique(whats_new, text)
                explicit = True
        if explicit:
            continue

        # 2. Automatic plain-English subsystem mapping
        matched = False
        for key, new_b, fix_b in SUBSYSTEM_RULES:
            hit = (
                any(f.startswith(key) for f in code_files)
                if key.endswith("/")
                else any(key in f for f in code_files)
            )
            if hit:
                add_unique(whats_fixed if is_fix else whats_new, fix_b if is_fix else new_b)
                matched = True
        if not matched:
            fallback = (
                "General stability and bug fixes."
                if is_fix
                else "General performance and runtime improvements."
            )
            add_unique(whats_fixed if is_fix else whats_new, fallback)

    parts: list[str] = []
    if whats_new:
        parts.append("### What's New\n" + "\n".join(f"- {b}" for b in whats_new) + "\n")
    if whats_fixed:
        parts.append("### What's Fixed\n" + "\n".join(f"- {b}" for b in whats_fixed) + "\n")
    if not parts:
        parts.append("### What's New\n- Performance and stability improvements for Peanuts Dev.\n")
    parts.append(HOW_TO_UPDATE)

    write_out("\n".join(parts), args.out)
    return 0


def write_out(text: str, out_path: str) -> None:
    if out_path:
        Path(out_path).write_text(text)
    else:
        sys.stdout.write(text)


if __name__ == "__main__":
    raise SystemExit(main())
