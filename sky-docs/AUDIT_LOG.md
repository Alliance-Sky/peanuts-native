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
