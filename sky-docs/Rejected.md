# Rejected Optimization & Fix Candidates (`sky-perf`)

Every candidate below was audited directly against source code and connected callers/state machines on `sky-perf` and intentionally **rejected or dropped** due to correctness/stability hazards, driver regressions, or negative/negligible performance impact. Do not re-propose without new evidence that resolves the root cause.

## 2026-12-24 (Post-`v0.2.2.11` Audits)

- **`vka_tex.c:548` (`vl_learn` `VKA_ENV` reorder):**
  - **Why rejected:** `vl_pair_ok(a, b)` (`vka_tex.c:509`) calls `vl_bytes(a)` and `vl_bytes(b)` (`vka_tex.c:501–508`), each looping up to 255 iterations over `fmt_ent_of(nf)`. Moving `!vl_pair_ok(a, b)` ahead of cached `VKA_ENV("DM_VK_VIEW_LEARN", 1)` (one acquire load + compare) would **regress** `DM_VK_VIEW_LEARN=0` by running up to 510 iterations before checking the switch, and saves nothing under default `1`.
- **`vka_draw.c:726` (`bcrt_attach` `VKA_ENV` reorder):**
  - **Why rejected:** Cold path—its sole caller (`vka_draw.c:920–921`) already gates it on `!(im->usage & VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT) && f.kind < 3`. Normal render-target binds never enter `bcrt_attach()`, so reordering `VKA_ENV("DM_VK_BC_RT", 1)` yields no meaningful gain.
- **`vka_draw.c:5025` (`g_skip_ndve`) & `vka_draw.c:5179` (`skip`) — scoping/removing skipped-dispatch barriers:**
  - **Why rejected:** Skipping an NDVE or diagnostic dispatch keeps full `vka_barrier(g_cb)` as an ordering safety net for games relying on implicit synchronization at that dispatch boundary. NDVE runs only ~1–4×/frame, so scoping or removing these introduces ordering risk for negligible benefit.
- **`vka_tex.c:2407` (`img_first_use` `VKIF_USE_KEEP` barrier):**
  - **Why rejected:** `VKIF_USE_KEEP` image-family aliases retain prior GPU writes from arbitrary pipeline stages; only the duplicate barrier on `VKIF_USE_ALL && ST_ZERO` was removed (`cf06e0c44`), while `VKIF_USE_KEEP` intentionally remains a full `vka_barrier(cb)`.
- **`vka_tex.c:3529` (`vka_tex_b2t_mirror` pre-dispatch barrier):**
  - **Why rejected:** Must remain a full `vka_barrier(cb)` so prior arbitrary-stage writes to the source buffer/image complete before the compute mirror dispatch reads them (only the trailing post-dispatch barrier at `:3543` was scoped in `ef43ec6a9`).
- **`vka_tex.c:4429` (`img_storage_upgrade` `!im->m.fam` exclusion):**
  - **Why rejected:** Unnecessary—`img_create()` keys image families on `usage` and format list (`vka_tex.c:852–855`), so an upgraded image cleanly receives a new-key or dedicated allocation after copying pixels without corrupting other images in the old family.
- **`vka_draw.c:4652` (`img_retype` `(st_img | st_tbuf)` gate):**
  - **Why rejected:** Graphics corruption bug—`walk_all()` (`vka_draw.c:2422–2428`) sets `st_tbuf` only for `VKA_R_TBUF` and excludes texel buffers from `st_img`, so a compute shader whose only image binding is `VKA_R_IMG + STORAGE_TEXEL_BUFFER` has `(st_img | st_tbuf) & (1u << 5) == 0` and would silently skip integer retyping. (Use `(st_tmask | st_img)` instead.)
- **`vka_draw.c:3155` (`bar_hazard` `st_tex`-only `__builtin_ctz` walk):**
  - **Why rejected:** Barrier/hang hazard—`bar_hazard()` checks `(g_wk.pool[st] & VKA_POOL_READS) || g_wk.n[st] < 0` before `g_wk.st_tex`; walking only `st_tex` would miss bindless texture pool reads and walk overflows on active stages.
- **`vka_draw.c:544` (`rp_obtain` `g_rpmu` lock refactor) & `vka_draw.c:3681, 3691, 4083` (`vka_env_gen` hoist to `vka_draw_sub_begin`):**
  - **Why rejected:** `rp_obtain()` is default-off (`DM_VK_CLASSIC_RP=1` only) and shares `g_rpmu` with PSO worker threads (`vka_pso.c:698` `vka_rp_compat`); hoisting `vka_env_gen` saves only ~3 relaxed atomic loads (~0.5 ns each) while breaking mid-submission live toggling of `skip_fs`, `bisect_drop`, and `DM_VK_BIND_LOG`.
- **`vka_tex.c:5356` (`DM_VK_IMG_DECL_REMAKE` hoist to `vka_tex_sub_begin`) & `vka_tex.c:5879` (`DM_VK_ROWS` hoist out of `scan_n`):**
  - **Why rejected:** `DM_VK_IMG_DECL_REMAKE` is epoch-1 gated in `vka_dgates.h:4`, so hoisting it into `vka_tex_sub_begin()` would emit spurious `[gate]` logs on `baseline < 1` games (same hazard as `DM_VK_REUP_SAME`). `DM_VK_ROWS` is only evaluated after `nvn_dirty_bounds_since()` + `same_skip()` on an actual CPU texture re-upload, where a single cached acquire load is negligible vs. deswizzle/copy cost.

## Earlier Verified Rejections (Cross-Referenced from `AUDIT_LOG.md`)

- **`vka_tex.c` / `vka_draw.c` — scoping 5 entry barriers (`tbuf_view`, `ndsr_fsr`, `ndsr_sgsr`, NDSR blit, `bc_sync_flush_locked` pre-copy):**
  - **Why rejected:** `vka_gbar.c` `g_vkCmdPipelineBarrier` classifies `dst != ALL_COMMANDS` as `VKGB_H_WORK`, emitting an extra `VKGB_B_SETTLE` whenever `G.pend || G.cov` is active, and causes `vka_disp_pend` / `g_ub_trk` WAR pre-barrier trade-offs. All 5 remain full `vka_barrier()`.
- **`vka_exec.c:1525–1538` (`RS_WHY_COPY_KIND` — retaining scaled depth/stencil on `OP_COPY_T2T`):**
  - **Why rejected:** `t2t_depth_draw()` writes `gl_FragDepth` only and cannot write stencil (`kind 4/5`), causing `t2t_path()` to return `T2T_NONE` and drop copies on drivers without `VK_FORMAT_FEATURE_BLIT_DST_BIT` (e.g., Adreno 830 proprietary Qualcomm). Pure depth (`kind 3`) forces `VK_FILTER_NEAREST` (aliasing/halos across `1x` <-> `DM_RES_SCALE`) and adds 2 barriers + a `LOAD_OP_LOAD` render pass per layer (disabling early-Z/LRZ).
- **`vka_tex.c` — raising `DM_VK_PRUNE_MS` default from `0` to `2–4 ms`:**
  - **Why rejected:** `img_create()` does not retry with an unbounded prune on `VK_ERROR_OUT_OF_DEVICE_MEMORY`, risking `NULL`/black textures or `lmkd` kills on 6–8 GB devices.
- **`vka_worker.c:440` (`job_t.h_inline[8]` inline handle array):**
  - **Why rejected:** `job_t` is copied by value through `g_q[256]` onto `worker_main`'s stack and `q->h = j.h` (`vka_worker.c:317`) transfers heap ownership to `qs_free()` (`vka_qsched.h:249`), causing a fatal UAF / invalid `free()` under default `DM_VK_EVENT_WAIT=1`.
- **`vka_tex.c` — hoisting `DM_VK_REUP_SAME` into `vka_tex_sub_begin()`:**
  - **Why rejected:** Epoch-3 gated in `vka_dgates.h:8`; hoisting emits spurious `[gate]` log lines on `baseline < 3` games and trips `peanuts/tests/test_device_smoke.py:134–135`.
- **`vka_draw.c` (`tbuf_static`) — raising `VKTS_STALE` (`64 -> 512`), raising `TBS_CAP`/`TBS_MAX`, or retaining `VKTS_DYNAMIC` across rebuilds:**
  - **Why rejected:** Risks ring-buffer lockout in `vktb_static_get()`; rebuild frequency (8 rebuilds over 12 min in *Hogwarts Legacy*) is already non-thrashing.
- **Blanket host override of `step_ticks_u32 :1` rows:**
  - **Why rejected:** Overloaded across engines (sleep limiter in *The Hundred Line*, Unity `fixedDeltaTime` in *DAVE THE DIVER*, µs frame time in *Digimon Story Time Stranger*).
- **`vka_draw.c` (`drv_seg` hash fast-reject):**
  - **Why rejected:** Adds full-buffer hash cost on misses vs. short-circuiting `memcmp`.
- **`peanuts_audiosync.c:250` (`mono_ns()` hoist above `g_mu`):**
  - **Why rejected:** Risks unsigned subtraction underflow in `tempo_step()` under concurrent renderers.
- **`vka_tbuf.c` off-`g_mu` refactor:**
  - **Why rejected:** Callers are single-threaded on the replay thread; unnecessary complexity for zero gain.
- **`nvn_dirty.c` full interval-tree / signal-handler epoch reclamation:**
  - **Why rejected:** SIGSEGV signal-handler safety complexity; block-strided scans + best-fit retired slot reuse already cover the hot path cleanly.
- **`hle_audio.c` / `hle_audren_svc.c` — shortening the `100 ms` suspend sleep in `aa_feeder` / `ren_tick`:**
  - **Why rejected:** `dm_audio_suspend(1)` already stops `aa_feeder`, and shorter wakeups increase idle battery/thermal wakeups while `g_gs_cv` uses `CLOCK_REALTIME`.
- **`core-v2` ports omitted (`29f4a8a94` Turnip `clear_rect`, `a8ec8b13b` `E_UpdateBindSet`, `2d7c19723` Mali `KEEP_RTVIEW`/`NO_AFBC`, `293dc1ed1` `DM_VK_AHB_ALIAS`, `be31e68ba` ZeroFG):**
  - **Why rejected:** `29f4a8a94` uses `VK_ATTACHMENT_LOAD_OP_LOAD` + `vkCmdClearAttachments` (unnecessary GMEM tile loads); `E_UpdateBindSet` risks concurrent `vkAllocateDescriptorSets(pool)` + `vkUpdateDescriptorSets(dstSet)` hazards on non-conformant mobile drivers; `2d7c19723` leaks RT views and adds `NO_AFBC` bandwidth/thermal cost; `293dc1ed1` slows WC guest-RAM CPU reads, lacks a `HOST_COHERENT` filter, and relies on private `AHardwareBuffer_getNativeHandle` layout; `be31e68ba` adds `+1.3 ms/frame` GPU/thermal cost and `+28 MiB` untracked VRAM while untested on Qualcomm proprietary/Mali.
