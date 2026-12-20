# Upstream Sync Ledger

- **Branch:** `sky-perf`
- **Base (`origin/main` / `igawa6` `0.2.2.1`):** `f96bf82a465bbf9f93af7d937a2ceaf6753ae175` (2026-12-17)
- **Last synced:** 2026-12-20

## Carried Patches on Top of Base
| Commit / Source | Summary | Touched Paths | Status |
|---|---|---|---|
| `2765cea5` (`fix/vka-tbuf-pending-fast-path`) | Fast-path whole-memory `vka_tex_gw_tbuf_pending(0, UINT64_MAX)`, skip redundant bloom rebuilds in `vka_tex_prepare`, early-return empty `vksx_clear`, bump `GW_WIDE_MAX` 16 -> 64 | `dm/gfx/vk_android/vka_tex.c`, `dm/gfx/vk_android/vka_spanix.h`, `peanuts-docs/agents/symptoms.md`, `peanuts-docs/reference/frame-rate.md` | Carried (drop once upstreamed in `igawa6`) |
| `sky-perf` (`vka_mem` maps snapshot) | Adaptive 64 KiB/256 KiB `g_pblk_shift` (<=16 GiB vs >16 GiB AS), non-guest `prot_mark` early exit, raw `open`+`read`+inline hex `/proc/self/maps` parser (`16 KiB` static / `4 KiB` stack) | `dm/gfx/vk_android/vka_mem.c` | Fork-only |
| `sky-docs/` init | Branch tracking and audit docs | `sky-docs/*` | Fork-only |

## Sync Procedure (with `igawa6/peanuts-native`)
1. `git fetch upstream main dev` (and `git fetch origin`)
2. Check if any carried patch above is already in `upstream/main` (or `upstream/dev`); if so, drop it during rebase.
3. Rebase `sky-perf` onto the target upstream commit: `git rebase <target>`
4. Re-run host tests: `make -C dm/host/tests android-spanix android-tbuf nvn-ftix`
5. Update **Base**, **Last synced**, and the **Carried Patches** table in this file.

## Picked from `android-native/peanuts-engine` (`2026-12-20`)
- **Group A — Vulkan / NVN / Audio Perf (12):** `6ef94379`, `39d91036`, `fd4dbf74`, `6c229a4f`, `8ece7731`, `50586adf`, `1cc4949b`, `9759ee4f`, `0c0225c1`, `dba33c85`, `aad690e2`, `ff94aaa1`
- **Group B — OOM Guards, GPU Floor/ADPF, `profile_rt` Overrides & Direct Import (7):** `83b62b2a`, `0baddc3f`, `c3bc4565`, `fefdb0fc`, `baca544e`, `25d3c544`, `d9daad62`
- **Runtime Hardening Bundle (1):** `5b79e571` (12 upstream runtime PRs, excluding `docs/UPSTREAM_SYNC.md`)
- **Draw-Path Perf Follow-up (2):** `9dc6323e`, `d9cc7ca9`
- **Adapted Ports (2):** `39b06d03` (lock-free recording-thread PSO caches), `57337469` (non-prime shader compiler affinity + ADPF cap clamp)
- **NVN / Draw / PSO Hot-Path Ports (6):** `9fc02ab2` (per-list `g_syncfree`), `83458686` (`rec_raw` + `shp_bind` bounds reject), `42140499` (inline `bind_state` + clear/vattr `rec_raw`), `240c9c15` (UBO dedup + `make_images` FB check + `ub_align` bitmask), `8c1df9ef` (dispatch/mesh `getenv` cache + worker `realloc` guards), `96e03972` (hottest-first `opt_main` prioritization)
- **Swapchain / Stability & Audio Ring Ports (5 -> 4 commits):** `d3eb56e3` (present/timeline fence guards, FSR error free, driver scan NUL), `dbeea7b4`+`6b71f6f0` (swapchain hardening + bounded `SURFACE_LOST` recovery + semaphore cleanup), `802e3ab2` (framegen alloc guards, prewarm skip/free, shader lib race/twin fallback, sparse overflow/qsort), `0a4271e1` (audio feeder ring `memcpy` coalescing + OOM guards)
- **Texture & Shader Perf Ports (3):** `465276d2` (pipelined upload-batch barriers, conditional prepare barrier, skip edge re-hash), `7bf3bb3a` (lookup-first `cs_obtain`, 200ms `mem_avail_mb` cache, single SPIR-V decompress, atomics & OOM guards), `2f9bbe9e` (active `g_watch` list in `vka_tex_prepare`, cached `by_maxsz`, lock-coalesced warm `id_view`)
- **Thermal Headroom / ADPF / GPU Floor Ports (10 -> 4 commits):** `544fe4a3`+`6fb89cde` (GPL linked pipeline retire, cached `vka_thermal_status`/`vka_thermal_headroom`, `hle_audio.c` teardown fix, 100us encoder spin), `6fb89cde`..`935251ae` (thermal-headroom GPU floor release hysteresis, 0% host-DCVS start, light-scene unpin, 1200-frame backoff cap), `b0bbaac3`..`9f789525` (`g_as_depth` condvar, thermal-headroom PSO gating in `opt_main`/`pf_main`/`pw_main`/`pp_main`, `DM_VK_PSO_PREP_THREADS=2`, `hle_cheats.c` suspend backoff), `793ff12b`+`185a06dc` (opt-in ADPF guest threads behind `DM_VK_ADPF_GUEST=0` and >16.7ms `adpf_target_ns` scaling)
- **Fork Release CI (`sky-perf-release.yml`):** Full signed `Peanuts Dev` (`dev.nxnative.android.peanutsdev`) release APK workflow on `sky-perf` + 2-line `-PnxRequireSeeds=false` Gradle property guard in `android/app/build.gradle`
- **Local Tuning & Fixes (`sky-perf`):** `3c57044f` (drop `g_nx > 0` 300/600 chunk escalation in `vka_exec.c` to fix P5R Adreno 650 Turnip GPU-busy spikes), `0782223a` (set `PN_GPU_FLOOR_BEAT_MS` default to 15 ms), `401d2969` (Tier-1 perf/audio/pacing fixes: cached `DM_VK_SWAP_RB`/`DM_VK_PICTURE_ASPECT`, `hle_audren.c` `nanosleep` split + `pn_audio_follow` outside `render_lock`, WSOLA signed-square argmax, AAudio ring clamp, SDK 1.3.1 mixer `wb_len` hoist + nice -16, `floor_auto` startup thermal release + cap-change window reset, `peanuts_gpufloor.c` atomic double-checked beat, `hle_fpslock.c` cutscene `lim` phase reset, `vka_pso.c` lock-free `g_opt_waiting`/`g->tid` + `__thread pstate`), `93388f18` (Tier-2 `vka_tex.c`: off-`g_tmu` pre-sampling of `/proc/meminfo` + PSI + `vkGetPhysicalDeviceMemoryProperties2` in `vka_tex_prepare`, and `g_watch` overlap scan in `unref_locked`), `347f1d06` (Tier-2 `nvn_dirty.c` block-strided scans + best-fit retired slot reuse, and `vka_memu.c` pressure-gated idle extra-arena trim), `b2caaac2` (Batch 1 Vulkan/HLE hot-path fixes: shared 128-entry `vka_fmt_props` cache, lock-free `vka_fence_next`, cacheline-aligned `vka_enc` `running`, unified `vka_perf` thermal polling, `aa_feeder` suspend backoff, cached `DM_RUMBLE_LOG`/`DM_ROMFS_SUBST`, `voice_render` `s->played` hoist, single-pass `hle_thread` `lock_handoff`, geometric `g_samp_cap` + `g_sres` OOM guard, `vka_mem` `join_cap` hoist, single `CLOCK_MONOTONIC` read in `peanuts.c`), `285ef8f5` (Batch 2 long-frame/ADPF/graph fixes: deferred `[longframe]` formatting via raw `g_lf`/`g_fe` rings in `hle_nvn.c`/`vka_perf.c`, `trylock(&g_mu)` + `_Atomic g_ngt` in `vka_perf.c`, Hoare quickselect median + hoisted atomics + precomputed `colpx[4]` in `peanuts_graph.c`)
- **Peanuts Dev Updater, Automated Notes & Kit Pinning (`sky-perf`):** `b56d26d1` (point `Peanuts Dev` in-app updater at `Alliance-Sky/peanuts-native` + `sky-perf-` tag support), `4771f4f5`+`12c1b5cc` (plain-English `sky-docs/RELEASE_NOTES.md` + `sky-docs/gen_release_notes.py` auto-generator with `New:`/`Fix:`/`Notes:` trailers), `5f508a48`+`fea07ca5` (pin `Peanuts Dev` remote build kits to `peanuts/VERSION` via `BuildConfig.NX_KITS_VERSION` so fork version bumps keep upstream kit hotfixes)
