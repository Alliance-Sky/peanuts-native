# Upstream Sync Ledger

- **Branch:** `sky-perf`
- **Base (`origin/main` / `igawa6` `0.2.2.1`):** `f96bf82a465bbf9f93af7d937a2ceaf6753ae175` (2026-12-17)
- **Last synced:** 2026-12-20

## Carried Patches on Top of Base
| Commit / Source | Summary | Touched Paths | Status |
|---|---|---|---|
| `2765cea5` (`fix/vka-tbuf-pending-fast-path`) | Fast-path whole-memory `vka_tex_gw_tbuf_pending(0, UINT64_MAX)`, skip redundant bloom rebuilds in `vka_tex_prepare`, early-return empty `vksx_clear`, bump `GW_WIDE_MAX` 16 -> 64 | `dm/gfx/vk_android/vka_tex.c`, `dm/gfx/vk_android/vka_spanix.h`, `peanuts-docs/agents/symptoms.md`, `peanuts-docs/reference/frame-rate.md` | Carried (drop once upstreamed in `igawa6`) |
| `sky-docs/` init | Branch tracking and audit docs | `sky-docs/*` | Fork-only |

## Sync Procedure (with `igawa6/peanuts-native`)
1. `git fetch upstream main dev` (and `git fetch origin`)
2. Check if any carried patch above is already in `upstream/main` (or `upstream/dev`); if so, drop it during rebase.
3. Rebase `sky-perf` onto the target upstream commit: `git rebase <target>`
4. Re-run host tests: `make -C dm/host/tests android-spanix android-tbuf nvn-ftix`
5. Update **Base**, **Last synced**, and the **Carried Patches** table in this file.
