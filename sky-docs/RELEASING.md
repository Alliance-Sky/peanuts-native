# Releasing Peanuts Dev (`sky-perf`)

## Cutting a Release
1. Open **GitHub → Actions → `sky-perf-release` → Run workflow** on branch `sky-perf`.
2. Set **`version`** to a higher number than the previous release (for example `0.2.2.2`, `0.2.2.3`, etc. — the 4th digit supports up to `99` and automatically increments Android `versionCode`).
3. Leave **`tag`** blank to auto-tag `sky-perf-v<version>-<run_number>`.
4. Leave **`prerelease`** unchecked for normal releases (checked pre-releases only appear to users who enabled **Settings → App → Beta updates**).
5. Leave **`release_notes`** blank to use the automated plain-English notes generator.

## In-App Updates & Popups
- `Updater.java` points `dev.nxnative.android.peanutsdev` (`Peanuts Dev`) at `Alliance-Sky/peanuts-native` releases instead of `igawa6/peanuts-native`.
- `UpdateCheck.java` parses the optional `sky-perf-` tag prefix (`sky-perf-vX.Y.Z[.W]-N`), checks that the release version is strictly higher than the installed `versionName`, verifies the APK's SHA-256 digest and signing certificate, and renders the GitHub Release body directly inside the in-app **What's New** popup.
- Users install updates directly over their existing **Peanuts Dev** app without uninstalling (preserving saves and built packs).

## Upstream Build-Kit Compatibility
- `android/app/build.gradle` defines `BuildConfig.NX_KITS_VERSION`, which for `peanutsdev` stays pinned to `peanuts/VERSION` (the upstream base version, e.g. `0.2.2.1`) even when `-PnxVersion` is bumped (`0.2.2.2`, `0.2.2.3`, ...).
- `dev.peanuts.build.Kits` uses `BuildConfig.NX_KITS_VERSION` for manifest/index URLs (`kits-<version>.tsv`, `kits-index-<version>.tsv`) and baked assets, so `Peanuts Dev` continues receiving live signed upstream build-kit hotfixes and new data-only games from `igawa6/peanuts-native@kits-0.2`.
- When `sky-perf` is rebased onto a newer upstream release, `peanuts/VERSION` updates and `NX_KITS_VERSION` follows automatically.

## Automated Plain-English Release Notes
`sky-perf-release.yml` resolves release notes in this priority order:
1. **`release_notes` workflow input** (one-off override in the Actions UI).
2. **`sky-docs/RELEASE_NOTES.md`** — used automatically if it was edited since the previous `sky-perf-*` tag.
3. **`sky-docs/gen_release_notes.py`** — scans commits since the previous `sky-perf-*` tag, skips docs/CI-only commits, and turns changes into user-friendly **What's New** and **What's Fixed** bullets (plus the **How to Update** reminder).

Going forward, you don't have to touch `sky-docs/RELEASE_NOTES.md` unless you want custom wording — if you ever want a specific plain-English line in a commit, add `New: ...`, `Fix: ...`, or `Notes: ...` in the commit body and `gen_release_notes.py` picks it up automatically:

```text
vk: tighten frame pacing on Adreno 650 [skip ci]

Fix: Smoother frame times and fewer stutters in heavy scenes on Snapdragon 870 devices.
```

To preview the generated release notes locally before triggering CI:

```bash
python3 sky-docs/gen_release_notes.py --tag sky-perf-v0.2.2.2-1 --version 0.2.2.2
```
