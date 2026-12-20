# Audit & Regression Log

## 2026-12-20 — `0.2.1` (`8d8214e7`) -> `0.2.2.1` (`f96bf82a`) Audit
- **Root cause of severe multi-game FPS drop (NieR:Automata, P5R, MH Rise, DQ I-II HD, Ori WotW, Xenoblade X DE, Demon Slayer 2):**
  - Commit `9909a8f0` routed `vka_tex_gw_tbuf_pending(0, UINT64_MAX)` (called up to 3x/draw in `vka_draw.c:1776,1952,2347`) into `g_tmu` + full `vksx_query(GWIX_TB)` scans whenever `g_gw_tb > 0`, spiking CPU replay recording to 70-148 ms/frame while GPU busy stayed normal.
  - **Fix:** Cherry-picked `2765cea5`. Verified invariants (single replay thread, `g_gw_tb > 0` guarantees live entry matching `[0, UINT64_MAX)`), clean apply on `f96bf82a`, and passing `t_android_spanix`, `t_android_tbuf`, and `t_nvn_ftix`.
- **Verified non-regressions / scoped changes in `0.2.2` / `0.2.2.1`:**
  - `c9a57f1a` (`0.2.2.1`): Reverted broken shader-library hash from `6108630c`.
  - `1c2588bd` (`0.2.2.1`): Fixed UI-thread `InputDevice` probing stall.
  - `d5d0f9c6`: Fixed `0.2.0`/`0.2.1` over-broad SSBO GPU-write tracking (`DM_VK_SB_UNBOUNDED=1`).
  - `525b8dec`: Indexed `DM_VK_TEX_FOLLOW` `ft_flush` with `vka_spanix.h` (real ranges only; no whole-memory scan hazard).
  - `vka_dgates.h` epoch 3 (`DM_VK_IMG_GPU_ONCE`, `DM_VK_REUP_SAME`, `DM_VK_UB_INC`): Default `0` on `baseline < 3` profiles.
  - `e1d39f5a`: Scoped strictly to `host_bin` (`!V.perf_hint && g_kg_host`, actual windows `min_hold=180`, `fail_win=180`, `reset=600`).
  - `9d9cca25`: Paces `pf_main` under `DM_VK_PSO_PREFETCH=1` (use `DM_VK_PSO_PREFETCH=2` in `env.txt` for unthrottled prefetch).

## `0.1.9` -> `0.2.1` `env.txt` Reference Notes
- **Keep ON (net wins):** `DM_VK_TBUF_STATIC=1`, `DM_VK_IMG_FAMILY=1`, `DM_MEM_FILEBACK_RAM_GB=9`, `DM_VK_GPL_OPT=1`, `DM_VK_PSO_PREP_COVER=1`.
- **Reload-scope corrections:** `DM_VK_TEX_LINGER_FRESH` is Restart (not Live); `DM_VK_SB_UNBOUNDED` and `DM_VK_IMG_DECL_REMAKE` are Live (not Restart).

## 2026-12-20 — `sky-perf` Runtime / Audio / Pacing Audit (`401d2969`)
- **Shipped Tier-1 fixes (`401d2969`, 9 files):**
  - `vka_present.c`: Replaced per-frame `getenv("DM_VK_SWAP_RB")` with `VKA_ENV`, and cached `DM_VK_PICTURE_ASPECT` on `vka_env_gen` + `vka_env_str()`.
  - `hle_audren.c` + `peanuts_audiosync.c`: Split `nanosleep` into `tv_sec`/`tv_nsec` (`>= 1 s` `EINVAL` spin fix), moved `pn_audio_follow()` outside `render_lock()`, and replaced ~243 `sqrt()` calls/window in `ws_best()` with exact signed-square ordering.
  - `hle_audio.c`: Clamped `o->target <= FEED_RING - FEED_CHUNK` and capped `aa_feeder()` writes to `FEED_RING - fill` (keeping `want = 4 * burst` intact for Bluetooth).
  - `hle_audren_svc.c`: Hoisted `wb_len(s, w)` out of the per-sample loop in `voice_render()` and added `#if defined(__ANDROID__)` nice `-16` in `ren_tick()`.
  - `vka_dev.c` + `peanuts_gpufloor.c` + `hle_fpslock.c`: Moved `th_rel` thermal release above `n < 20` (skipping `qsort` while throttled), bounded `floor_auto()` history loops via local `cap_f`/`cap_pn` on `>5%` period changes, fixed `peanuts_gpufloor.c` atomics + underflow with double-checked locking, and reset `next = 0` on `lim != last_lim` for fixed-30 fps cutscenes.
  - `vka_pso.c`: Dropped redundant `g_mu` around `g_opt_waiting` and `_Atomic pid_t tid` in `as_main()`/`cq_main()`, and replaced all 5 `malloc(sizeof *P)` sites with `static __thread pstate tls_pstate`.
- **Confirmed traps intentionally kept untouched:**
  - `vka_mem.c:830` (`unplace` stack copy avoids doubling slow WC reads); `hle_audren_svc.c:191` (submixes index up to `MIXBUF`); `vka_dev.c:1489` (30-frame KGSL re-send needed for GMU); `vka_present.c:1131` (single `VkQueue` requires `V.qmu` across `vkQueuePresentKHR`); `vka_tbuf.c:168` / `vka_exec.c:818` (CPU-written buffer textures & GPU->CPU visibility); `vka_tex.c:5595` (`g_gw[]` in-place compaction); `vka_worker.c:317,440` (`qs_sub->h` lifetime); `vka_exec.c:732` (`VKA_CHUNK_PASS_DEFAULT = 150`).
- **Shipped Tier-2 `vka_tex.c` fixes (`93388f18`):**
  - `vka_tex.c` (`unref_locked`): Narrowed destroyed-tracked-texture overlap scan from full `g_live` to `g_watch` (with `g_watch_oom` fallback to `g_live` and NULL-hole guard for `g_watch_in_scan`), verified against all `track`/`gpu_owned`/`pdead`/`mem` mutations.
  - `vka_tex.c` (`img_limit_update`, `vka_tex_prepare`): Pre-sampled `/proc/meminfo`, `psi_read()`, and `vkGetPhysicalDeviceMemoryProperties2()` (via `_Atomic g_gmp2`) into a stack-local snapshot outside `g_tmu` and `nvn_pool_use(1)` on the 15/60-frame cadence (`g_lim_next_frame`), with inline fallback for `line 2740`.
- **Shipped Tier-2 `nvn_dirty.c` & `vka_memu.c` fixes (`347f1d06`):**
  - `nvn_dirty.c`: Block-strided `find_span`/`on_fault`/`prep_write` scans (1 `acquire` load of `g_blk[b]` per 1,024 slots instead of 2 per slot) and best-fit retired slot reuse in `nvn_dirty_add_range` (exact-fit early exit, smallest-`cap` fallback to minimize 10-byte/page slot-growth leaks). Full interval-tree / signal-handler epoch reclamation intentionally skipped due to SIGSEGV complexity.
  - `vka_memu.c`: Pressure-gated (`vka_tex_join_mem`) idle trim of retired extra arenas (`i != k && !used && fence <= done && idle > 600`), rate-limited via `g_trim_seq` to at most once per 600 mesh submissions so plenty-of-RAM runs keep all arenas warm with zero re-allocation hitches.
- **Shipped Batch 1 Vulkan / HLE hot-path fixes (`b2caaac2`, 15 files):**
  - `vka.h` + `vka_dev.c` + `vka_tex.c` + `vka_tbuf.c` + `vka_exec.c` + `vka_framegen.c`: Shared 128-entry leaf-mutex `vka_fmt_props(VkFormat)` cache (guarded on `cached_pd != V.pd`) replacing uncached `vkGetPhysicalDeviceFormatProperties` calls across texture, texel-buffer, execution, and framegen paths; replaced `vka_fence_next()` `g_fmu` lock with `__atomic_add_fetch(..., __ATOMIC_ACQ_REL)`.
  - `vka_enc.c` + `vka_perf.c` + `vka_mem.c` + `vka_tex.c`: Cacheline-aligned `_Alignas(64) _Atomic int running` in `vka_enc.c`; unified thermal polling (`g_th_once`/`th_init()`, underflow-guarded cadence check, `pace_thermal()`/`dm_thermal_now()` routed through `vka_thermal_status()`); hoisted `join_cap()` outside the contiguous-match loop in `vka_mem.c`; geometric `g_samp_cap` doubling (from 32) and `realloc` OOM guard on `g_sres` in `vka_tex.c`.
  - `hle_audio.c` + `hle_audren_svc.c` + `hle_fs.c` + `hle_hid.c` + `hle_thread.c` + `peanuts.c`: Background-suspend 100 ms backoff in `aa_feeder()`; hoisted `s->played = (uint64_t)s->pf` after the `voice_render()` sample loop; cached `DM_RUMBLE_LOG` (`_Atomic int`) and `DM_ROMFS_SUBST` (`pthread_once`, keeping `DM_GAME_ROMFS_SUBST` dynamic and preserving `NULL` vs `""`); single-pass `lock_handoff()` and deferred `nw` scan in `hle_thread.c`; single `CLOCK_MONOTONIC` read in `peanuts.c`.
  - **Dropped during adversarial audit:** `peanuts_audiosync.c:250` (`mono_ns()` hoist above `g_mu` risks unsigned subtraction underflow in `tempo_step()` under concurrent renderers); `vka_tbuf.c` off-`g_mu` refactor (single-threaded replay callers).
- **Shipped Batch 2 long-frame / ADPF / graph fixes (`285ef8f5`, 3 files):**
  - `hle_nvn.c` + `vka_perf.c`: Replaced per-frame `lf_rec.ex[1100]` and `snprintf` chain with raw scalar deltas in `g_lf[f % LFN]` and a 16-entry `g_fe[f % 16]` ring (`mtl_frame_extra_record`/`mtl_frame_extra_fmt`, preserving weak stubs and `mtl_frame_extra` wrapper); formatting now runs only when `[longframe]` fires 8 frames later while `dm_guest_wait_take()`, `ts_on` (`dm-lfthreads`/`adpf_guest_scan`), and `>= 100 ms` `g_tsq` triggers stay per-frame (-12.5 KiB net BSS).
  - `vka_perf.c`: Switched `vka_perf_frame()` to `pthread_mutex_trylock(&g_mu)` (advancing `reported = rep_cand` only after acquiring `g_mu`) and converted `g_ngt` to `_Atomic int` across all 8 sites so `adpf_guest_scan()` skips `g_mu` when `DM_VK_ADPF_GUEST=0` and `g_ngt == 0`.
  - `peanuts_graph.c`: Replaced `qsort` with Hoare quickselect (`qsel_f`) + linear `max(tmp[0..mid-1])` for even windows, hoisted `gr_plain`/`gr_solid`/`alpha`, and precomputed 4-byte premultiplied `colpx[4]` per bar (`t_peanuts_graph` plain/ASan+UBSan/TSan + 10,000-trial bit-exact fuzz + 128 NaN/Inf/-0 cases).
- **Shipped Batch 3 Vulkan pool / sparse scratch / FS input-mask cache (`400dcf87`, 5 files):**
  - `vka_exec.c`: Added lock-free 32x32 `pop` completion-op pool (`g_pop_pool[32][32]`, 40 KiB BSS, `_Atomic uint32_t g_pop_mask` with acquire CAS in `pop_alloc` and release `atomic_fetch_and` + `uintptr_t` range check in `pop_free`), falling back to `malloc`/`free` for `> 32` ops or pool exhaustion across `sub_commit`, `carry_take`, and `post_run`.
  - `vka_sparse.c`: Replaced 6 per-batch `malloc`/`calloc`/`free` calls in `vks_queue_locked()` (under `g_ks`) with persistent scratch arrays grown via `vks_ensure_cap()` (`while (c < need)` + `SIZE_MAX` overflow guard), compound-literal `.bindCount` zeroing per entry, and unconditional `vks_trim_cap()` for `> 4096`-bind spikes.
  - `vka.h` + `vka_shader.c` + `vka_memu.c`: Cached `vka_memu_fs_input_locs()` on `vka_shader` via plain `fs_in_locs` + `fs_in_state` accessed with `__atomic_load_n`/`__atomic_store_n` acquire/release (TSan-clean across concurrent replay and prewarm workers), resetting both in `vka_shader_remap()`.
- **Shipped `hle_time.c` `LoadTimeZoneRule` log dedup (`fdc8e161`, 1 file):**
  - `hle_time.c`: Guarded `h_time_LoadRule()` with lock-free `static _Atomic int logged` (relaxed load before relaxed exchange) so `time::LoadTimeZoneRule` logs once per run instead of spamming thousands of lines in games that poll `nn::time` frequently.
- **Shipped `vka_exec.c` batched occlusion query completion & `DM_VK_OQ_PRECISE` (`2fc73b4b`, 1 file):**
  - `vka_exec.c`: Replaced per-op `oq_done()` in `post_run()` with `oq_done_batch()`, coalescing consecutive `kind == 5 || kind == 6` ops under one `g_oq_mu` lock with batched `vkGetQueryPoolResults` (up to `OQ_RB=256` per chunk), batched `vkResetQueryPool`, and one `g_oq_ready` release store per contiguous span (preserving exact ordering across `kind 1/2/3/4`, ring wrap, `kind 6` reset-only ops, empty segments, and `VK_NOT_READY`/error paths); gated `OQ.precise` with `DM_VK_OQ_PRECISE` (default `1`, unchanged). Verified plain/ASan+UBSan/TSan bit-exact (`1,200 -> 5` `OQ.get`, `1,200 -> 1` `OQ.hreset`).
