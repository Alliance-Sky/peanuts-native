"""GPU clock floor idle-gap wake, single-frame spike, GMU post-sleep re-apply, thermal latch, and ADPF fast-path."""
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[3]


class FloorWake(unittest.TestCase):
    @unittest.skipUnless(shutil.which('cc'), 'C compiler required')
    def test_gpu_floor_wake_and_thermal(self):
        dev_src = (ROOT / 'dm/gfx/vk_android/vka_dev.c').read_text()
        b1_s = dev_src.index('enum { FSPAN = 64 };')
        b1_e = dev_src.index('void vka_floor_stats(', b1_s)
        block_auto = dev_src[b1_s:b1_e]

        b2_s = dev_src.index('static int floor_mode(void)')
        b2_e = dev_src.index('\n#endif', b2_s)
        block_gpu_floor = dev_src[b2_s:b2_e]

        # Also extract the tail thermal guard line from floor_set_ so we verify AUTO=2 directly.
        self.assertIn(
            'if (tail) s = (atomic_load(&g_tail_n) > 0 && !vka_thermal_is_released()) ? s : 0;',
            dev_src,
        )
        self.assertIn('if (vka_hung()) return;', dev_src[dev_src.index('static void floor_set_'):b2_s])

        harness = r'''
#include <assert.h>
#include <math.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

static struct { int perf_hint; pthread_mutex_t qmu; } V = { 0, PTHREAD_MUTEX_INITIALIZER };
static int g_kg_n = 1;
static _Atomic int g_tail_n = 0;
static _Atomic uint64_t g_last_done_ns = 0;

static uint64_t g_now_ns = 1000000000ull;
static uint64_t g_frame_num = 1;
static uint64_t g_done_fence = 10, g_queued_fence = 10;
static int g_hung = 0;
static int g_movie = 0;
static int g_ts = 0;
static float g_hr = 0.2f;
static int g_env_auto = 1;
static int g_env_top = 100;
static int g_env_wake_gap = 80;
static int g_env_wake_ms = 400;
static int g_env_adpf = 1;
static int g_env_via_adpf = 1;
static int g_env_beat = 1;

static uint64_t now_ns(void) { return g_now_ns; }
static uint64_t vka_done(void) { return g_done_fence; }
static uint64_t vka_fence_queued(void) { return g_queued_fence; }
static int vka_hung(void) { return g_hung; }
static int vka_thermal_status(void) { return g_ts; }
static float vka_thermal_headroom(void) { return g_hr; }
int vka_thermal_is_released(void);
static int floor_via(const char *m) { (void)m; return g_env_via_adpf; }
uint64_t vka_frame(void) { return g_frame_num; }
int dm_movie_playing(void) { return g_movie; }

static double g_gpu_hist[4096];
static int g_mtl_gpu_calls = 0;
double mtl_gpu_ms(uint64_t f) { g_mtl_gpu_calls++; return f < 4096 ? g_gpu_hist[f] : 0.0; }

static int VKA_ENV(const char *k, int d) {
    if (!strcmp(k, "DM_VK_GPU_FLOOR_AUTO")) return g_env_auto;
    if (!strcmp(k, "DM_VK_GPU_FLOOR")) return g_env_top;
    if (!strcmp(k, "DM_VK_GPU_FLOOR_WAKE_GAP_MS")) return g_env_wake_gap;
    if (!strcmp(k, "DM_VK_GPU_FLOOR_WAKE_MS")) return g_env_wake_ms;
    if (!strcmp(k, "DM_VK_GPU_FLOOR_ADPF")) return g_env_adpf;
    if (!strcmp(k, "PN_GPU_FLOOR_BEAT")) return g_env_beat;
    return d;
}
static double VKA_ENVF(const char *k, double d) { (void)k; return d; }
#define VLOG(...) ((void)0)

static int g_set_calls = 0, g_last_s = -1, g_last_tail = -1, g_last_again = -1;
static int g_wake_calls = 0, g_beat_calls = 0, g_beat_last_s = -1;

static void floor_set_(int s, int tail, int again) {
    if (vka_hung()) return;
    if (tail) s = (atomic_load(&g_tail_n) > 0 && !vka_thermal_is_released()) ? s : 0;
    g_set_calls++; g_last_s = s; g_last_tail = tail; g_last_again = again;
}
void vka_perf_gpu_wake(void) { g_wake_calls++; }
void peanuts_gpu_floor_beat(int s, int ms) { (void)ms; g_beat_calls++; g_beat_last_s = s; }

''' + block_auto + '\n' + block_gpu_floor + r'''

static void step_frame(double span_ms, double gpu_ms, uint64_t dt_ms, int done_gap_ms) {
    g_frame_num++;
    g_now_ns += dt_ms * 1000000ull;
    if (g_frame_num < 4096) g_gpu_hist[g_frame_num] = gpu_ms;
    vka_floor_span(g_frame_num, (uint64_t)(span_ms * 1e6));
    vka_floor_present((uint64_t)(span_ms * 1e6));
    atomic_store(&g_last_done_ns, g_now_ns - (uint64_t)done_gap_ms * 1000000ull);
    vka_gpu_floor();
}

int main(void) {
    // --- 1. Host-DCVS AUTO=1: warm up into steady 0% floor ---
    g_kg_host = 1; g_kg_n = 1; V.perf_hint = 0; g_env_auto = 1; g_env_top = 100;
    for (int i = 0; i < 400; i++) step_frame(7.0, 5.5, 16, 4);
    assert(g_last_s == 0);
    uint64_t f0_before = g_floor_frames[0];
    uint64_t f4_before = g_floor_frames[4];

    // --- 2. CPU idle gap (120 ms) after active 3D (5.5 ms) triggers instant wake to 100% ---
    g_wake_calls = 0;
    step_frame(7.0, 5.5, 120, 120);
    assert(g_last_s == 100);
    assert(g_beat_last_s == 100);
    assert(g_wake_calls == 0); // KGSL owns floor; no redundant ADPF wake
    assert(g_floor_frames[4] == f4_before + 1); // honest post-overlay accounting
    assert(g_floor_frames[0] == f0_before);

    // Holds 100% during 400 ms window
    for (int i = 0; i < 10; i++) step_frame(7.0, 5.5, 16, 4);
    assert(g_last_s == 100);

    // Expires after 400 ms
    for (int i = 0; i < 20; i++) step_frame(7.0, 5.5, 16, 4);
    assert(g_last_s == 0);

    // --- 3. Anti-loop: repeated idle gaps without 3 normal frames do NOT re-trigger ---
    step_frame(7.0, 5.5, 120, 120); // triggers wake (normal_frames became 3 during expiry)
    assert(g_last_s == 100);
    // Advance past 400 ms with 0 normal frames (staying in gap)
    g_now_ns += 500000000ull;
    step_frame(7.0, 5.5, 120, 120); // normal_frames == 0 -> suppressed!
    assert(g_last_s == 0);
    step_frame(7.0, 5.5, 16, 4); // normal_frames = 1
    step_frame(7.0, 5.5, 16, 4); // normal_frames = 2
    step_frame(7.0, 5.5, 120, 120); // still < 3 -> suppressed!
    assert(g_last_s == 0);
    step_frame(7.0, 5.5, 16, 4); // normal_frames = 3
    step_frame(7.0, 5.5, 120, 120); // now >= 3 -> wakes!
    assert(g_last_s == 100);
    for (int i = 0; i < 35; i++) step_frame(7.0, 5.5, 16, 4);
    assert(g_last_s == 0);

    // --- 4. 2D / low-GPU (<4.0 ms) suppresses idle-gap wake ---
    for (int i = 0; i < 10; i++) step_frame(5.0, 2.0, 16, 4);
    step_frame(5.0, 2.0, 120, 120);
    assert(g_last_s == 0);

    // --- 5. Video cutscene (dm_movie_playing() == 1) suppresses both idle-gap & spike wake ---
    for (int i = 0; i < 10; i++) step_frame(7.0, 6.0, 16, 4);
    g_movie = 1;
    step_frame(7.0, 6.0, 120, 120);
    assert(g_last_s == 0);
    step_frame(7.0, 17.5, 16, 4); // 17.5 >= 16.67, but movie playing
    step_frame(7.0, 6.0, 16, 4);
    assert(g_last_s == 0);
    g_movie = 0;

    // --- 5b. 65 ms gap (< 80 ms default) does NOT trigger wake ---
    step_frame(7.0, 6.0, 65, 65);
    assert(g_last_s == 0);

    // --- 6. Single-frame GPU spike (>= per, < 2000ms) triggers boost; in-budget (15.5ms) & >= 2000ms ignored ---
    step_frame(7.0, 15.5, 16, 4); // < 16.67 ms (in-budget, zero dropped frames)
    step_frame(7.0, 5.5, 16, 4);
    assert(g_last_s == 0);
    step_frame(7.0, 2500.0, 16, 4); // hang/suspend outlier
    step_frame(7.0, 5.5, 16, 4);
    assert(g_last_s == 0);
    step_frame(7.0, 17.2, 16, 4); // 17.2 >= 16.67 (over budget)
    step_frame(7.0, 5.5, 16, 4);  // k=1 sees 17.2 ms -> boosts!
    assert(g_last_s == 100);

    // --- 6b. Multi-submission per frame skips redundant mtl_gpu_ms scans ---
    g_mtl_gpu_calls = 0;
    for (int sub = 0; sub < 20; sub++) vka_gpu_floor(); // boosted -> 0 scans
    assert(g_mtl_gpu_calls == 0);

    // --- 7. Live DM_VK_GPU_FLOOR_WAKE_MS=0 cancels active boost immediately ---
    g_env_wake_ms = 0;
    step_frame(7.0, 5.5, 16, 4);
    assert(g_last_s == 0);
    g_env_wake_ms = 400;

    // --- 8. Thermal release cancels active boost and blocks AUTO=2 tail ---
    for (int i = 0; i < 10; i++) step_frame(7.0, 5.5, 16, 4);
    step_frame(7.0, 5.5, 120, 120);
    assert(g_last_s == 100);
    g_ts = 3; // SEVERE thermal
    step_frame(7.0, 5.5, 16, 4);
    assert(g_last_s == 0);
    assert(vka_thermal_is_released() == 1);
    // AUTO=2 tail commit respects thermal release atomically
    g_env_auto = 2;
    atomic_store(&g_tail_n, 1);
    vka_floor_commit(1);
    assert(g_last_tail == 1 && g_last_s == 0);
    // Thermal recovery clears release
    g_ts = 0; g_hr = 0.50f;
    g_frame_num++;
    vka_floor_commit(1);
    assert(vka_thermal_is_released() == 0);
    assert(g_last_tail == 1 && g_last_s == 100);
    g_env_auto = 1; atomic_store(&g_tail_n, 0);

    // --- 9. GMU-DCVS (g_kg_host=0): idle_gap with s > 0 forces again=1; perf_hint=1 does not ---
    g_kg_host = 0; g_env_auto = 0;
    step_frame(7.0, 5.5, 16, 4); // sets sent_f
    step_frame(7.0, 5.5, 16, 4); // normal frame: again=0
    assert(g_last_again == 0);
    step_frame(7.0, 5.5, 120, 120); // idle_gap with s=100 on GMU-DCVS -> again=1!
    assert(g_last_s == 100 && g_last_again == 1);
    V.perf_hint = 1;
    step_frame(7.0, 5.5, 120, 120); // perf_hint=1 -> again=0
    assert(g_last_again == 0);
    V.perf_hint = 0;

    // --- 10. ADPF-only (non-KGSL, non-perf_hint): 0 scans on normal frames; idle_gap calls vka_perf_gpu_wake(), not floor_set_ ---
    g_kg_n = 0; g_kg_host = 0; V.perf_hint = 0; g_env_adpf = 1; g_env_via_adpf = 1;
    g_mtl_gpu_calls = 0;
    for (int i = 0; i < 35; i++) step_frame(7.0, 5.5, 16, 4);
    assert(g_mtl_gpu_calls == 0);
    int sets_before = g_set_calls;
    g_wake_calls = 0;
    step_frame(7.0, 5.5, 120, 120);
    assert(g_wake_calls == 1);
    assert(g_set_calls == sets_before);

    // --- 11. vka_hung() early-exits both vka_gpu_floor() and floor_set_() ---
    g_hung = 1;
    g_kg_n = 1; g_env_auto = 0;
    int sc = g_set_calls;
    step_frame(7.0, 5.5, 120, 120);
    assert(g_set_calls == sc);
    g_hung = 0;

    return 0;
}
'''
        with tempfile.TemporaryDirectory() as td:
            src, exe = Path(td) / 'wake.c', Path(td) / 'wake'
            src.write_text(harness)
            built = subprocess.run(
                ['cc', '-std=gnu11', '-O2', '-Wall', '-Wextra', '-Werror', '-Wno-address', '-Wno-unused-function', str(src), '-o', str(exe), '-lm'],
                capture_output=True, text=True,
            )
            self.assertEqual(built.returncode, 0, built.stderr)
            ran = subprocess.run([str(exe)], capture_output=True, text=True)
            self.assertEqual(ran.returncode, 0, ran.stderr)

    @unittest.skipUnless(shutil.which('cc'), 'C compiler required')
    def test_adpf_gpu_wake_and_spike(self):
        perf_src = (ROOT / 'dm/gfx/vk_android/vka_perf.c').read_text()
        s1 = perf_src.index('void vka_perf_gpu_wake(void) {')
        e1 = perf_src.index('\nstatic int span_pct(void)', s1)
        wake_fn = perf_src[s1:e1]

        s2 = perf_src.index('void vka_perf_frame(double period_s) {')
        e2 = perf_src.index('\n// ---------- The pace line', s2)
        frame_fn = perf_src[s2:e2]

        harness = r'''
#include <assert.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <time.h>

typedef struct APerformanceHintSession APerformanceHintSession;
typedef struct AWorkDuration AWorkDuration;
static APerformanceHintSession *g_s = (APerformanceHintSession *)0x1;
static pthread_mutex_t g_mu = PTHREAD_MUTEX_INITIALIZER;
static int64_t g_target = 16666667, g_last_inc = 0;
_Atomic int64_t vka_period_min_ns = 16666667;

static int g_adpf_gpu = 1, g_wake_ms = 400, g_adpf_floor = 1, g_th_rel = 0, g_movie = 0;
static uint64_t g_f = 20;
static double g_gpu_ms[128];
static uint64_t g_span_ns[128], g_start_ns[128];
static uint64_t g_now_ns = 10000000000ull;

static int g_inc_calls = 0, g_inc_cpu = -1, g_inc_gpu = -1;
static char g_inc_reason[64];

static int fake_increase(APerformanceHintSession *s, int cpu, int gpu, const char *reason) {
    (void)s;
    g_inc_calls++; g_inc_cpu = cpu; g_inc_gpu = gpu;
    snprintf(g_inc_reason, sizeof(g_inc_reason), "%s", reason ? reason : "");
    return 0;
}
static int fake_target(APerformanceHintSession *s, int64_t t) { (void)s; (void)t; return 0; }
static int fake_report(APerformanceHintSession *s, int64_t w) { (void)s; (void)w; return 0; }
static AWorkDuration *fake_wd_create(void) { return (AWorkDuration *)0x2; }
static void fake_wd_rel(AWorkDuration *w) { (void)w; }
static void fake_wd_set(AWorkDuration *w, int64_t v) { (void)w; (void)v; }
static int fake_report2(APerformanceHintSession *s, AWorkDuration *w) { (void)s; (void)w; return 0; }

static struct {
    int (*increase)(APerformanceHintSession *, int, int, const char *);
    int (*target)(APerformanceHintSession *, int64_t);
    int (*report)(APerformanceHintSession *, int64_t);
    int (*report2)(APerformanceHintSession *, AWorkDuration *);
    AWorkDuration *(*wd_create)(void);
    void (*wd_rel)(AWorkDuration *);
    void (*wd_start)(AWorkDuration *, int64_t);
    void (*wd_total)(AWorkDuration *, int64_t);
    void (*wd_cpu)(AWorkDuration *, int64_t);
    void (*wd_gpu)(AWorkDuration *, int64_t);
} H = {
    fake_increase, fake_target, fake_report, fake_report2,
    fake_wd_create, fake_wd_rel, fake_wd_set, fake_wd_set, fake_wd_set, fake_wd_set
};

static int avail(void) { return 1; }
static void pace_tick(double p) { (void)p; }
static void vka_perf_thread(int n) { (void)n; }
static void session_update(void) {}
static int span_pct(void) { return g_adpf_floor ? 100 : 0; }
static int64_t vka_floor_period_ns(void) { return 16666667; }
static int64_t span_target(double p, int pct) { (void)p; (void)pct; return 16666667; }
static int64_t adpf_target_ns(int64_t raw) { return raw * 70 / 100; }
static int64_t vka_cap_period_clamp(int64_t ns) { return ns; }
static uint64_t vka_frame(void) { return g_f; }
static double mtl_gpu_ms(uint64_t f) { return f < 128 ? g_gpu_ms[f] : 0.0; }
static uint64_t vka_floor_span_of(uint64_t f) { return f < 128 ? g_span_ns[f] : 0; }
static uint64_t vka_frame_start_ns(uint64_t f) { return f < 128 ? g_start_ns[f] : 0; }
static uint64_t now_ns(void) { return g_now_ns; }
static int vka_floor_adpf(void) { return g_adpf_floor; }
static int vka_thermal_is_released(void) { return g_th_rel; }
int dm_movie_playing(void) { return g_movie; }

static int VKA_ENV(const char *k, int d) {
    if (!strcmp(k, "DM_VK_ADPF_GPU")) return g_adpf_gpu;
    if (!strcmp(k, "DM_VK_GPU_FLOOR_WAKE_MS")) return g_wake_ms;
    return d;
}
static void noop_log(const char *fmt, ...) { (void)fmt; }
#define VLOG(...) noop_log(__VA_ARGS__)
#define VRED(...) noop_log(__VA_ARGS__)

''' + wake_fn + '\n' + frame_fn + r'''

int main(void) {
    // 1. vka_perf_gpu_wake fires GPU-only increase and rate-limits within 500 ms.
    g_last_inc = 0; g_inc_calls = 0;
    vka_perf_gpu_wake();
    assert(g_inc_calls == 1 && g_inc_cpu == 0 && g_inc_gpu == 1);
    assert(strcmp(g_inc_reason, "gpu idle wake") == 0);
    vka_perf_gpu_wake();
    assert(g_inc_calls == 1); // rate-limited

    // 2. Thermal release blocks vka_perf_gpu_wake.
    g_last_inc = 0; g_th_rel = 1;
    vka_perf_gpu_wake();
    assert(g_inc_calls == 1);
    g_th_rel = 0;

    // 3. DM_VK_ADPF_GPU=0 blocks vka_perf_gpu_wake.
    g_last_inc = 0; g_adpf_gpu = 0;
    vka_perf_gpu_wake();
    assert(g_inc_calls == 1);
    g_adpf_gpu = 1;

    // 4. vka_perf_frame single-frame GPU spike fast path (ADPF-only): in-budget (15.5ms) ignored, over-budget (17.2ms) fires.
    g_f = 29;
    g_gpu_ms[27] = 15.5; // < 16.67 ms (in-budget)
    g_span_ns[27] = 10000000;
    g_start_ns[27] = g_now_ns - 30000000ull;
    g_last_inc = 0; g_inc_calls = 0;
    vka_perf_frame(1.0 / 60.0);
    assert(g_inc_calls == 0);

    g_f = 30;
    g_gpu_ms[28] = 17.2; // >= 16.67 ms (over budget)
    g_span_ns[28] = 10000000;
    g_start_ns[28] = g_now_ns - 30000000ull;
    g_last_inc = 0; g_inc_calls = 0;
    vka_perf_frame(1.0 / 60.0);
    assert(g_inc_calls == 1 && g_inc_cpu == 0 && g_inc_gpu == 1);
    assert(strcmp(g_inc_reason, "gpu frame spike") == 0);

    // 5. Same gpu_f (28) does NOT re-fire even if g_last_inc is reset.
    g_last_inc = 0;
    vka_perf_frame(1.0 / 60.0);
    assert(g_inc_calls == 1);

    // 6. Outlier >= 2000 ms is ignored.
    g_f = 31; g_gpu_ms[29] = 2500.0; g_span_ns[29] = 10000000; g_start_ns[29] = g_now_ns - 30000000ull;
    g_last_inc = 0;
    vka_perf_frame(1.0 / 60.0);
    assert(g_inc_calls == 1);

    // 7. Movie playing and thermal release suppress spike fast path.
    g_f = 32; g_gpu_ms[30] = 17.2; g_span_ns[30] = 10000000; g_start_ns[30] = g_now_ns - 30000000ull;
    g_movie = 1; g_last_inc = 0;
    vka_perf_frame(1.0 / 60.0);
    assert(g_inc_calls == 1);
    g_movie = 0; g_th_rel = 1;
    g_f = 33; g_gpu_ms[31] = 17.2; g_span_ns[31] = 10000000; g_start_ns[31] = g_now_ns - 30000000ull;
    vka_perf_frame(1.0 / 60.0);
    assert(g_inc_calls == 1);
    g_th_rel = 0;

    // 8. Non-ADPF device (vka_floor_adpf() == 0) does NOT fire spike fast path.
    g_adpf_floor = 0;
    g_f = 34; g_gpu_ms[32] = 17.2; g_span_ns[32] = 10000000; g_start_ns[32] = g_now_ns - 30000000ull;
    g_last_inc = 0;
    vka_perf_frame(1.0 / 60.0);
    assert(g_inc_calls == 1);

    return 0;
}
'''
        with tempfile.TemporaryDirectory() as td:
            src, exe = Path(td) / 'perf.c', Path(td) / 'perf'
            src.write_text(harness)
            built = subprocess.run(
                ['cc', '-std=gnu11', '-O2', '-Wall', '-Wextra', '-Werror', '-Wno-address', str(src), '-o', str(exe)],
                capture_output=True, text=True,
            )
            self.assertEqual(built.returncode, 0, built.stderr)
            ran = subprocess.run([str(exe)], capture_output=True, text=True)
            self.assertEqual(ran.returncode, 0, ran.stderr)


if __name__ == '__main__':
    unittest.main()
