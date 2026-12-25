// Write-protect dirty-page tracking for guest memory: pool pages of packaged textures (CPU writes, GPU reads) are set read-only after upload, and as soon as the game writes it faults -> mark dirty, unprotect;
// before use, check the write generation of the covered pages and re-upload if newer than at upload time. NVN semantics: a texture descriptor points to pool memory, and the GPU reads the current content every time
// (measured: the game writes streamed assets into texture storage that is still being sampled, without re-registering).
// Signal handler constraint: the page-fault path uses only atomic operations and mprotect, no allocation, no locks.
#include "nvn_dirty.h"
#include "../../host/dm.h"
#include <stdatomic.h>
#include <errno.h>
#include <pthread.h>
#include <sys/mman.h>
#include <unistd.h>
#include <sched.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#if defined(__aarch64__) && defined(__linux__)
#include <sys/ucontext.h>
#endif
#ifdef __ANDROID__
#define DIRTY_BLOCK_KB 64
#else
#define DIRTY_BLOCK_KB 0
#endif

// Order of page state and mprotect: the side changing protection first sets the state to BUSY and sets the final state only after mprotect has landed; other threads wait when they see BUSY.
//   set read-only: NONE -> BUSY -> mprotect(read-only) -> PROT; unprotect: PROT -> BUSY -> mprotect(writable) -> NONE.
// Invariant: a page whose state is NONE is always writable, one whose state is PROT is always read-only. Setting read-only used to be "record PROT, then mprotect"; in between, another thread's unprotect-before-write
// (the movie decoder thread writing a frame into texture storage, a disk read into a guest buffer) could set the state back to NONE, then the mprotect landed => the page read-only with state NONE: a game thread writing it got only
// "re-execute" from the fault handler and spun forever; a host system call reading into it saw NONE in prep_write, skipped, and failed with EFAULT (reproduced by t_dirty_race).
// BUSY lasts at most one mprotect (plus a few atomic writes when setting read-only). The wait is capped at BUSY_WAIT_MS and reports red beyond it: in the fault handler it then returns "not our page" so the crash handler reports truthfully
enum { PG_NONE = 0, PG_PROT = 1, PG_BUSY = 2 };
enum { BUSY_WAIT_MS = 2000 };
// Tracked ranges = the memory pools (registered by MemoryPoolInitialize). After a pool is destroyed its live=0 slot is reused; the signal handler scans without locks.
// The table grows in blocks of 1,024 slots, up to 262,144; a block is never moved or freed, so the signal handler reads it without locks. A pool past the end goes untracked: its textures count
// as dirty and are re-uploaded at every use. The table was a fixed 256 slots (Zelda has about 300 pools at the title), then a fixed 4,096, and Breath of the Wild reaches 4,006 pools in its first
// shrine. The scans only cover slots in use, so the capacity itself costs nothing
enum { BLK_SHIFT = 10, BLK = 1 << BLK_SHIFT, NBLK = 256, MAX_RANGE = BLK * NBLK };
// Ranges are rounded to host pages (16 KB) but guest memory pools are only 4 KB aligned: adjacent pools share their first / last pages, so one address can fall in several registered ranges.
// So: "is this texture tracked" looks for a range that holds its whole span; a fault / host pre-write unprotects and stamps every range covering that page; pool destruction identifies its range by the pool's exact start mem.
// (Previously the first range containing the address was always taken: two SMBW ASTC 6x5 textures whose pool's first page is shared with a small preceding pool were judged untracked and re-uploaded on every use, about 6 MB per frame)
// PEANUTS (upstream nxnative's fix, "A pool registered over memory an earlier pool held counts older stamps as written"): born is the clock when the range was registered.
// A page's generation starts at 0 then, so a stamp taken before that (content checked in a pool this memory held before, or while no pool held it) saw no newer generation
// although the game wrote there in between without a fault: a stamp older than born counts as written (nvn_dirty_since_span, nvn_dirty_bounds_since)
typedef struct { _Atomic uintptr_t base, end; uintptr_t mem; _Atomic(_Atomic uint8_t *) state; _Atomic(_Atomic uint64_t *) gen; uint8_t *ever; size_t cap; _Atomic int live, red; _Atomic uint64_t born, seq; } range_t;   // PEANUTS(upstream-candidate): red: a write protection in it failed (logged once); seq: seqlock (odd = slot being reused)
typedef struct { uintptr_t base, end; _Atomic uint8_t *state; _Atomic uint64_t *gen; } range_snap_t;
static _Atomic(range_t *) g_blk[NBLK];
static inline range_t *rg(int i) { return &atomic_load_explicit(&g_blk[i >> BLK_SHIFT], memory_order_acquire)[i & (BLK - 1)]; }
static _Atomic int g_nr;
// Lazy lock-free chunk-to-group index (0 KiB static .bss; 64 KiB heap allocated only once g_nr >= CIDX_THRESH).
// Each 64 KiB virtual-address chunk holds a 64-bit monotonic mask of 64-slot groups (folded mod 64 past 4,096 slots).
// Ranges >= 512 MiB set their group bit in g_cidx_all. Updates use release fetch_or before r->live = 1; readers are async-signal-safe.
enum { CIDX_SHIFT = 16, CIDX_N = 8192, CIDX_MASK = CIDX_N - 1, CIDX_GRP_SHIFT = 6, CIDX_GRP = 1 << CIDX_GRP_SHIFT, CIDX_THRESH = 128 };
static _Atomic(_Atomic uint64_t *) g_cidx;
static _Atomic uint64_t g_cidx_all;
static void cidx_add(_Atomic uint64_t *idx, int slot, uintptr_t base, uintptr_t end) {
    if (!idx || end <= base) return;
    uint64_t bit = 1ull << ((unsigned)(slot >> CIDX_GRP_SHIFT) & 63u);
    uintptr_t c0 = base >> CIDX_SHIFT, c1 = (end - 1) >> CIDX_SHIFT;
    if (c1 - c0 + 1 >= CIDX_N) {
        atomic_fetch_or_explicit(&g_cidx_all, bit, memory_order_release);
        return;
    }
    for (uintptr_t c = c0; c <= c1; c++)
        atomic_fetch_or_explicit(&idx[c & CIDX_MASK], bit, memory_order_release);
}
static uintptr_t g_pg, g_shift;
// Protection changes in blocks of this many bytes, aligned to it, less one (DM_DIRTY_BLOCK_KB; 0 = by the page). Android's GPU memory is mapped by the kernel driver, and such maps never merge
// again once mprotect has split them: page-by-page tracking left a mapping per page ever protected, and Mario Kart World reached the system's limit of 65,530 mappings a process
// (39,726 of them single pages of /kgsl-3d0), after which any allocation in the process fails. In blocks, splits only land on block boundaries. The cost is on the safe side: a write
// stamps the whole block, so a texture beside the written one may upload again, so it starts only under pressure: when DM_DIRTY_BLOCK_AT separate regions have been protected for the first time. Regions, not pages:
// a large texture is many pages and one split, and Donkey Kong Bananza passes 16,384 pages at its title with 4,000 textures. Games that never get there stay page by page, with no extra uploads
static _Atomic uintptr_t g_bmask;
static uintptr_t g_bwant; static uint64_t g_ever, g_block_at;   // the block mask to use; regions first protected (under g_slot_mu), and the count where blocks start
static _Atomic uint64_t g_now = 1;
static _Atomic uint64_t g_faults, g_preps;
static _Atomic uint64_t g_adds_total;
static _Atomic int g_live, g_live_peak;   // number of registered pools and peak (for the memory readout line)
void nvn_dirty_stat(int *live, int *peak, int *cap) { *live = atomic_load(&g_live); *peak = atomic_load(&g_live_peak); *cap = MAX_RANGE; }
static _Atomic int g_overflow_logged;
static pthread_mutex_t g_slot_mu = PTHREAD_MUTEX_INITIALIZER;   // Pool creation, retirement and protection serialize descriptor lifetime; the page-fault path does not touch this mutex
static _Atomic uint64_t g_mp_calls, g_mp_pages, g_mp_ticks;   // This module's mprotect: call count, pages covered, time spent (mach timebase, safe in the page-fault path too)
// Failed mprotect calls: counted, with the last one's errno, address, length and protection (nvn_dirty_mp_fail, nvn_dirty_debug). A page's state follows what mprotect did, not
// what was asked: a protection that failed leaves the page NONE (writable) and GEN_UNPROT, an unprotection that failed leaves it PROT. Until 2026-11-09 a failure was only counted
// and the pages were marked PROT anyway: a page left writable never faulted, every later CPU write into it was missed and its textures kept their first upload
// (peanuts-docs/reference/memory.md "A failed write protection hid CPU writes")
static _Atomic uint64_t g_mp_fail; static _Atomic int g_mp_errno, g_mp_fail_prot; static _Atomic uintptr_t g_mp_fail_a; static _Atomic size_t g_mp_fail_n;
// 0 = done, else the errno. errno is put back as it was: this runs in the page-fault handler too, and the interrupted code may be reading it
static int mp(uintptr_t a, size_t len, int prot) {
    int saved = errno, err = 0;
    uint64_t t = plat_abs_time();
    if (mprotect((void *)a, len, prot)) {
        err = errno ? errno : -1;
        atomic_store(&g_mp_errno, err); atomic_store(&g_mp_fail_a, a); atomic_store(&g_mp_fail_n, len); atomic_store(&g_mp_fail_prot, prot); atomic_fetch_add(&g_mp_fail, 1);
    }
    atomic_fetch_add(&g_mp_ticks, plat_abs_time() - t); atomic_fetch_add(&g_mp_calls, 1); atomic_fetch_add(&g_mp_pages, len >> g_shift);
    errno = saved;
    return err;
}
// The generation of a page whose write protection failed: writable and never faulting, so no write to it can be seen. It is above every stamp, so each texture over it counts as
// written at every check (uploaded again, as an untracked texture is) until a later protection of the page succeeds and stamps it
#define GEN_UNPROT UINT64_MAX

static plat_timebase_t g_tb;   // obtained when the first pool is registered (the fault path only multiplies and divides)
static _Atomic int g_busy_red;
// Wait for this page to leave BUSY. Returns 1 = it has left; 0 = waited past the limit (reported red once). Usable in a signal handler: only atomic reads, mach_absolute_time and sched_yield
static int busy_wait(const range_snap_t *s, uintptr_t p) {
    uint64_t t0 = 0;
    for (unsigned n = 1; atomic_load(&s->state[p]) == PG_BUSY; n++) {
        if (n & 0x3ff) continue;
        uint64_t now = plat_abs_time(); if (!t0) t0 = now;
        if ((now - t0) * g_tb.numer / g_tb.denom > (uint64_t)BUSY_WAIT_MS * 1000000ull) {
            if (!atomic_exchange(&g_busy_red, 1)) LOG("[RED] dirty-page tracking: page %p stuck 'busy' for over %d ms (the thread changing its protection has not finished), no longer waiting", (void *)(s->base + (p << g_shift)), BUSY_WAIT_MS);
            return 0; }
        sched_yield();
    }
    return 1;
}
static int live_at(int i) { return atomic_load_explicit(&rg(i)->live, memory_order_acquire); }
static inline int snap_range(const range_t *r, range_snap_t *s, uint64_t *seq_out, uint64_t *born_out) {
    uint64_t q = atomic_load_explicit(&r->seq, memory_order_acquire);
    if (q & 1u) return 0;
    if (!atomic_load_explicit(&r->live, memory_order_relaxed)) return 0;
    s->base = atomic_load_explicit(&r->base, memory_order_relaxed);
    s->end = atomic_load_explicit(&r->end, memory_order_relaxed);
    s->state = atomic_load_explicit(&r->state, memory_order_relaxed);
    s->gen = atomic_load_explicit(&r->gen, memory_order_relaxed);
    if (born_out) *born_out = atomic_load_explicit(&r->born, memory_order_relaxed);
    atomic_thread_fence(memory_order_acquire);
    if (atomic_load_explicit(&r->seq, memory_order_relaxed) != q) return 0;
    if (seq_out) *seq_out = q;
    return 1;
}
static inline range_snap_t snap_locked(const range_t *r) {
    return (range_snap_t){
        atomic_load_explicit(&r->base, memory_order_relaxed),
        atomic_load_explicit(&r->end, memory_order_relaxed),
        atomic_load_explicit(&r->state, memory_order_relaxed),
        atomic_load_explicit(&r->gen, memory_order_relaxed),
    };
}
// The registered range that holds all of [a, a+len) (used for a texture's tracking / protection / dirty check)
static range_t *find_span(uintptr_t a, size_t len) {
    _Atomic uint64_t *idx = len ? atomic_load_explicit(&g_cidx, memory_order_acquire) : NULL;
    if (idx) {
        uint64_t mask = atomic_load_explicit(&idx[(a >> CIDX_SHIFT) & CIDX_MASK], memory_order_acquire)
                      | atomic_load_explicit(&g_cidx_all, memory_order_acquire);
        if (!mask) return NULL;
        int n = atomic_load_explicit(&g_nr, memory_order_acquire);
        while (mask) {
            int g = __builtin_ctzll(mask);
            mask &= mask - 1;
            for (int base_slot = g << CIDX_GRP_SHIFT; base_slot < n; base_slot += CIDX_GRP * 64) {
                range_t *blk = atomic_load_explicit(&g_blk[base_slot >> BLK_SHIFT], memory_order_acquire);
                int j0 = base_slot & (BLK - 1);
                int cnt = n - base_slot; if (cnt > CIDX_GRP) cnt = CIDX_GRP;
                for (int j = j0; j < j0 + cnt; j++) {
                    range_t *r = &blk[j]; range_snap_t s;
                    if (snap_range(r, &s, NULL, NULL) && a >= s.base && a + len <= s.end) return r;
                }
            }
        }
        return NULL;
    }
    int n = atomic_load(&g_nr);
    for (int b = 0, rem = n; rem > 0; b++, rem -= BLK) {
        range_t *blk = atomic_load_explicit(&g_blk[b], memory_order_acquire);
        int m = rem < BLK ? rem : BLK;
        for (int j = 0; j < m; j++) {
            range_t *r = &blk[j]; range_snap_t s;
            if (snap_range(r, &s, NULL, NULL) && a >= s.base && a + len <= s.end) return r;
        }
    }
    return NULL;
}
// Pages p..q widened to their blocks, within the range
static void block_bounds(const range_snap_t *s, uintptr_t *p, uintptr_t *q) {
    uintptr_t a = (s->base + (*p << g_shift)) & ~g_bmask, b = (s->base + (*q << g_shift)) | g_bmask;
    if (a < s->base) a = s->base;
    if (b >= s->end) b = s->end - 1;
    *p = (a - s->base) >> g_shift; *q = (b - s->base) >> g_shift;
}
static void stamp_page(const range_snap_t *s, uintptr_t p) {
    atomic_store(&s->gen[p], atomic_fetch_add(&g_now, 1) + 1);
    // Publish completion after the generation: a checker may have cached "clean" using the incremented clock before the generation store. Both fault and host-write paths
    // must invalidate that cached clock, as the page stays writable until the next upload protects it again.
    atomic_fetch_add(&g_now, 1);
}
// The caller has already changed the state from PROT to BUSY. 0 = done; else the errno: the page is still read-only, so it stays PROT (NONE is always writable) and the caller
// reports it as not released (a fault on it then reaches the crash handler, which says what it is, instead of re-executing the write forever)
static int unprotect_page(const range_snap_t *s, uintptr_t p) {
    if (mp(s->base + (p << g_shift), g_pg, PROT_READ | PROT_WRITE)) { atomic_store(&s->state[p], PG_PROT); return 1; }
    stamp_page(s, p);
    atomic_store(&s->state[p], PG_NONE);
    return 0;
}
// Unprotect one page of a range: if protected, unprotect and stamp it; if another thread is changing its protection, wait for it to finish and look again -- if the other side was setting read-only, the page is PROT after the wait and still has to be unprotected
// (an unprotect-before-write never reaches the fault handler, so it must be done here). Returns 1 = this page is managed by this module; 0 = it is not, the wait on BUSY timed out, or it could not be made writable
static int release_page(const range_snap_t *s, uintptr_t p, _Atomic uint64_t *count) {
    for (;;) {
        uint8_t st = PG_PROT;
        if (atomic_compare_exchange_strong(&s->state[p], &st, PG_BUSY)) { if (unprotect_page(s, p)) return 0; if (count) atomic_fetch_add(count, 1); return 1; }
        if (st != PG_BUSY) return atomic_load(&s->gen[p]) != 0;   // already NONE: just unprotected by another thread (the fault happened before the unprotect) -> re-execute; pages never protected are not ours
        if (!busy_wait(s, p)) return 0;
    }
}
static void release_pages(const range_snap_t *s, uintptr_t p, uintptr_t q, _Atomic uint64_t *count);
// A write fault releases the run of protected pages around the faulting page (up to g_frun pages each way, DM_DIRTY_FAULT_RUN_KB, default 1024), in one mprotect, not
// the page alone. Placed GPU memory is mapped by the kernel driver (/dev/kgsl-3d0), and its maps never merge again once split: a page made writable in the middle of a
// read-only stretch left two more maps. Kirby and the Forgotten Land overwrites hundreds of MiB of protected texture storage when it loads an area (60,864 write faults
// in about 10 s, 2026-11-13); page by page that passed vm.max_map_count (65,530) between two looks of the maps budget (vka_mem.c maps_tick, every 5 s), and from then on
// every mmap, mprotect and thread creation in the process failed with ENOMEM: an unprotect failed and the write crashed the game, placed maps failed, MapMemory stopped
// the host, Java could not start a thread. A whole run is one protection call's stretch (one texture's pages, nvn_dirty_protect), so releasing it splits nothing; the
// cap bounds what a write next to many textures stamps. The textures over the run upload again at their next use, as the pages the game is overwriting would anyway
static uintptr_t g_frun = 256;
static void fault_run(const range_snap_t *s, uintptr_t *p, uintptr_t *q) {
    size_t np = (s->end - s->base) >> g_shift; uintptr_t lo = *p, hi = *q;
    while (lo > 0 && *p - lo < g_frun && atomic_load(&s->state[lo - 1]) == PG_PROT) lo--;
    while (hi + 1 < np && hi - *q < g_frun && atomic_load(&s->state[hi + 1]) == PG_PROT) hi++;
    *p = lo; *q = hi;
}
// PEANUTS: DM_DIRTY_FAULT_SITES=<ms> (diagnostic, restart; default 0 = off): which code writes into write-protected texture storage. The fault handler counts each
// write fault by the faulting instruction (pc, with the return address lr beside it) and the pages the fault released (its run, DM_DIRTY_FAULT_RUN_KB), in a fixed table
// of atomics (the handler takes no lock); every that many ms the replay thread (vka_tex_prepare) logs the 12 sites with the most faults as module+offset ("host" for
// the host's own code), so a game that rewrites the same bytes every frame can be traced to the routine that does it
enum { FS_N = 512 };
static _Atomic uint64_t g_fs_pc[FS_N], g_fs_lr[FS_N], g_fs_n[FS_N], g_fs_pg[FS_N], g_fs_drop;
static int g_fs_ms;   // set before the fault hook is registered (nvn_dirty_add_range)
static void fs_note(void *uc, uint64_t pages) {
#if defined(__aarch64__) && defined(__linux__)
    if (!g_fs_ms || !uc) return;
    const ucontext_t *u = (const ucontext_t *)uc; uint64_t pc = u->uc_mcontext.pc, lr = u->uc_mcontext.regs[30];
    unsigned h = (unsigned)((pc >> 2) * 2654435761u) % FS_N;
    for (int i = 0; i < 32; i++) {
        unsigned k = (h + (unsigned)i) % FS_N; uint64_t cur = atomic_load_explicit(&g_fs_pc[k], memory_order_relaxed);
        if (!cur) { uint64_t z = 0; if (atomic_compare_exchange_strong(&g_fs_pc[k], &z, pc)) { atomic_store_explicit(&g_fs_lr[k], lr, memory_order_relaxed); cur = pc; } else cur = z; }
        if (cur == pc) { atomic_fetch_add_explicit(&g_fs_n[k], 1, memory_order_relaxed); atomic_fetch_add_explicit(&g_fs_pg[k], pages, memory_order_relaxed); return; }
    }
    atomic_fetch_add_explicit(&g_fs_drop, 1, memory_order_relaxed);
#else
    (void)uc; (void)pages;
#endif
}
static void fs_name(uint64_t a, char *b, size_t n) {
    module_t *m = a ? module_of((const void *)(uintptr_t)a) : NULL;
    if (m) snprintf(b, n, "%s+%#llx", m->name, (unsigned long long)((const uint8_t *)(uintptr_t)a - m->base)); else snprintf(b, n, "host %#llx", (unsigned long long)a);
}
void nvn_dirty_fault_sites_tick(void) {
    if (!g_fs_ms) return;
    static uint64_t t0; struct timespec ts; clock_gettime(CLOCK_MONOTONIC, &ts); uint64_t now = (uint64_t)ts.tv_sec * 1000000000ull + (uint64_t)ts.tv_nsec;
    if (!t0) { t0 = now; return; }
    if (now - t0 < (uint64_t)g_fs_ms * 1000000ull) return;
    double sec = (now - t0) / 1e9; t0 = now;
    int top[12], nt = 0; uint64_t tn = 0, tp = 0, cnt[FS_N];
    for (int k = 0; k < FS_N; k++) { cnt[k] = atomic_exchange_explicit(&g_fs_n[k], 0, memory_order_relaxed); tn += cnt[k]; }
    uint64_t pgs[FS_N]; for (int k = 0; k < FS_N; k++) { pgs[k] = atomic_exchange_explicit(&g_fs_pg[k], 0, memory_order_relaxed); tp += pgs[k]; }
    for (int k = 0; k < FS_N; k++) {
        if (!cnt[k]) continue;
        if (nt < 12) { top[nt++] = k; continue; }
        int m = 0; for (int j = 1; j < 12; j++) if (cnt[top[j]] < cnt[top[m]]) m = j;
        if (cnt[k] > cnt[top[m]]) top[m] = k;
    }
    for (int i = 0; i < nt; i++) for (int j = i + 1; j < nt; j++) if (cnt[top[j]] > cnt[top[i]]) { int t = top[i]; top[i] = top[j]; top[j] = t; }
    LOG("[dirty] write fault sites (%.1f s, DM_DIRTY_FAULT_SITES): %.0f faults a second releasing %.0f pages a second (%llu not counted, table full)", sec, tn / sec, tp / sec, (unsigned long long)atomic_exchange(&g_fs_drop, 0));
    for (int i = 0; i < nt; i++) {
        int k = top[i]; char pc[96], lr[96];
        fs_name(atomic_load(&g_fs_pc[k]), pc, sizeof pc); fs_name(atomic_load(&g_fs_lr[k]), lr, sizeof lr);
        LOG("[dirty]   %s (lr %s): %.0f faults a second, %.0f pages released a second", pc, lr, cnt[k] / sec, pgs[k] / sec);
    }
}
static int fault_range(range_t *r, uintptr_t a, void *uc) {
    range_snap_t s;
    if (!snap_range(r, &s, NULL, NULL) || a < s.base || a >= s.end) return 0;
    uintptr_t f = (a - s.base) >> g_shift, p = f, q = f;
    if (atomic_load(&s.state[f]) == PG_PROT) {   // (a page this range never protected releases nothing around it)
        if (g_bmask) block_bounds(&s, &p, &q);
        fault_run(&s, &p, &q);
        release_pages(&s, p, q, &g_faults);   // (the faulting page among them, in one mprotect with its run)
        fs_note(uc, q - p + 1);   // PEANUTS: DM_DIRTY_FAULT_SITES
    }
    return release_page(&s, f, &g_faults);   // its state now: NONE (released above or by another thread) claims it; still PROT tries the page alone
}
static int on_fault(void *addr, int is_write, void *uc) {
    if (!is_write) return 0;
    uintptr_t a = (uintptr_t)addr; int ours = 0;
    _Atomic uint64_t *idx = atomic_load_explicit(&g_cidx, memory_order_acquire);
    if (idx) {
        uint64_t mask = atomic_load_explicit(&idx[(a >> CIDX_SHIFT) & CIDX_MASK], memory_order_acquire)
                      | atomic_load_explicit(&g_cidx_all, memory_order_acquire);
        if (!mask) return 0;
        int n = atomic_load_explicit(&g_nr, memory_order_acquire);
        while (mask) {
            int g = __builtin_ctzll(mask);
            mask &= mask - 1;
            for (int base_slot = g << CIDX_GRP_SHIFT; base_slot < n; base_slot += CIDX_GRP * 64) {
                range_t *blk = atomic_load_explicit(&g_blk[base_slot >> BLK_SHIFT], memory_order_acquire);
                int j0 = base_slot & (BLK - 1);
                int cnt = n - base_slot; if (cnt > CIDX_GRP) cnt = CIDX_GRP;
                for (int j = j0; j < j0 + cnt; j++) ours |= fault_range(&blk[j], a, uc);
            }
        }
        return ours;
    }
    int n = atomic_load(&g_nr);
    for (int b = 0, rem = n; rem > 0; b++, rem -= BLK) {   // Every range sharing the page must be released: releasing only one leaves the other range's state at "protected", and later writes no longer fault and are missed
        range_t *blk = atomic_load_explicit(&g_blk[b], memory_order_acquire);
        int m = rem < BLK ? rem : BLK;
        for (int j = 0; j < m; j++) ours |= fault_range(&blk[j], a, uc);
    }
    return ours;
}
// Unprotect pages p..q of a range with one mprotect per run of protected pages (a host write over a whole texture, e.g. WriteTexels, used to make one system call per 16 KB page:
// Link's Awakening, about 275 a frame). Pages another thread is changing are handled one by one after the run so far is finished, so no BUSY page is held while waiting
static void release_pages(const range_snap_t *s, uintptr_t p, uintptr_t q, _Atomic uint64_t *count) {
    // PEANUTS(upstream-candidate): no early return on a per-range count of protected pages (#618, eeeedd52's nprot): with it LEGO MARVEL Super Heroes drew its streets as
    // noise in every run (Turnip on an Adreno 740 and two Turnip builds on an Adreno 825), and without it in none; a diagnostic build never saw the count disagree with the page states, so
    // how the skip broke it is open (peanuts-docs/reference/nvn-objects.md, "Textures drawn as noise after a skip on a count of protected pages"). Pages already NONE are passed over without a CAS below, which keeps most of that change's saving
    uintptr_t run = 0; int open = 0;
    for (uintptr_t i = p; i <= q + 1; i++) {
        uint8_t st = i <= q ? atomic_load(&s->state[i]) : PG_NONE;   // PEANUTS(upstream-candidate): avoid CAS on PG_NONE pages
        int took = st == PG_PROT && atomic_compare_exchange_strong(&s->state[i], &st, PG_BUSY);
        if (took) { if (!open) { run = i; open = 1; } continue; }
        if (open) {
            if (mp(s->base + (run << g_shift), (i - run) << g_shift, PROT_READ | PROT_WRITE)) {
                // Linux changes protection mapping by mapping, so part of the run may have become writable: page by page, each page's state as it ends up
                for (uintptr_t k = run; k < i; k++) {
                    if (mp(s->base + (k << g_shift), g_pg, PROT_READ | PROT_WRITE)) { atomic_store(&s->state[k], PG_PROT); continue; }   // still read-only: the write faults and is reported
                    stamp_page(s, k); atomic_store(&s->state[k], PG_NONE); if (count) atomic_fetch_add(count, 1);   // PEANUTS(upstream-candidate)
                }
            } else {
                for (uintptr_t k = run; k < i; k++) { stamp_page(s, k); atomic_store(&s->state[k], PG_NONE); }
                if (count) atomic_fetch_add(count, i - run);
            }
            open = 0;
        }
        if (i <= q && st == PG_BUSY) release_page(s, i, count);   // another thread is changing it: wait, then unprotect it if it ended up protected
    }
}
static void prep_range(range_t *r, uintptr_t a, uintptr_t e) {
    range_snap_t s;
    if (!snap_range(r, &s, NULL, NULL) || e <= s.base || a >= s.end) return;   // PEANUTS(upstream-candidate): every overlapping range, as before eeeedd52's nprot skip (#618, release_pages)
    uintptr_t lo = a > s.base ? a : s.base, hi = e < s.end ? e : s.end;
    uintptr_t p = (lo - s.base) >> g_shift, q = (hi - 1 - s.base) >> g_shift;
    if (g_bmask) block_bounds(&s, &p, &q);
    release_pages(&s, p, q, &g_preps);
}
static void prep_write(void *addr, size_t len) {
    uintptr_t a = (uintptr_t)addr, e = a + len;
    if (!len) return;
    _Atomic uint64_t *idx = (e > a) ? atomic_load_explicit(&g_cidx, memory_order_acquire) : NULL;
    if (idx) {
        uintptr_t c0 = a >> CIDX_SHIFT, c1 = (e - 1) >> CIDX_SHIFT;
        if (c1 - c0 < 64) {
            uint64_t mask = atomic_load_explicit(&g_cidx_all, memory_order_acquire);
            for (uintptr_t c = c0; c <= c1; c++) mask |= atomic_load_explicit(&idx[c & CIDX_MASK], memory_order_acquire);
            if (!mask) return;
            int n = atomic_load_explicit(&g_nr, memory_order_acquire);
            while (mask) {
                int g = __builtin_ctzll(mask);
                mask &= mask - 1;
                for (int base_slot = g << CIDX_GRP_SHIFT; base_slot < n; base_slot += CIDX_GRP * 64) {
                    range_t *blk = atomic_load_explicit(&g_blk[base_slot >> BLK_SHIFT], memory_order_acquire);
                    int j0 = base_slot & (BLK - 1);
                    int cnt = n - base_slot; if (cnt > CIDX_GRP) cnt = CIDX_GRP;
                    for (int j = j0; j < j0 + cnt; j++) prep_range(&blk[j], a, e);
                }
            }
            return;
        }
    }
    int n = atomic_load(&g_nr);
    for (int b = 0, rem = n; rem > 0; b++, rem -= BLK) {
        range_t *blk = atomic_load_explicit(&g_blk[b], memory_order_acquire);
        int m = rem < BLK ? rem : BLK;
        for (int j = 0; j < m; j++) prep_range(&blk[j], a, e);
    }
}

// For the crash report (a write fault no hook claimed): every range, live or retired, that covers the address, with the page's state, generation and whether it was ever
// protected. A read-only page that no live range holds as PROT is a protection nobody owns (Kirby, 2026-11-13: writes into placed pool memory left r--s)
static void explain(void *addr) {
    uintptr_t a = (uintptr_t)addr; int n = atomic_load(&g_nr), k = 0;
    for (int i = 0; i < n; i++) {
        range_t *r = rg(i);
        uintptr_t rb = atomic_load_explicit(&r->base, memory_order_relaxed), re = atomic_load_explicit(&r->end, memory_order_relaxed);
        if (a < rb || a >= re) continue;
        uintptr_t p = (a - rb) >> g_shift;
        _Atomic uint64_t *rgen = atomic_load_explicit(&r->gen, memory_order_relaxed);
        _Atomic uint8_t *rst = atomic_load_explicit(&r->state, memory_order_relaxed);
        uint64_t g = rgen ? atomic_load(&rgen[p]) : 0;
        fprintf(stderr, "[dm] fault dirty: range %d %s pool %#lx (%#lx-%#lx): page state %d (0 none, 1 protected, 2 busy), generation %llu (clock %llu), ever protected %d\n",
                i, live_at(i) ? "live" : "retired", (unsigned long)r->mem, (unsigned long)rb, (unsigned long)re, rst ? atomic_load(&rst[p]) : -1,
                (unsigned long long)g, (unsigned long long)atomic_load(&g_now), r->ever ? r->ever[p] : -1);
        if (++k >= 8) break;
    }
    fprintf(stderr, "[dm] fault dirty: %d ranges cover it; blocks of %zu KiB; mprotect failures %llu, the last errno %d (%s) on %#lx+%#zx to prot %d\n", k, g_bmask ? (size_t)(g_bmask + 1) >> 10 : 0,
            (unsigned long long)atomic_load(&g_mp_fail), atomic_load(&g_mp_errno), strerror(atomic_load(&g_mp_errno) > 0 ? atomic_load(&g_mp_errno) : 0),
            (unsigned long)atomic_load(&g_mp_fail_a), atomic_load(&g_mp_fail_n), atomic_load(&g_mp_fail_prot));
}
void nvn_dirty_add_range(const void *mem, size_t size) {
    static int inited;
    if (!inited) dm_fault_explain_register(explain);
    if (!inited) { inited = 1; g_pg = (uintptr_t)getpagesize(); g_shift = __builtin_ctzl(g_pg); plat_timebase(&g_tb);
        { const char *e = getenv("DM_DIRTY_BLOCK_KB"); size_t kb = e ? strtoul(e, NULL, 0) : DIRTY_BLOCK_KB; size_t b = kb << 10;   // a power of two of at least a page, else by the page
          g_bwant = b > g_pg && !(b & (b - 1)) ? b - 1 : 0;
          e = getenv("DM_DIRTY_BLOCK_AT"); g_block_at = e ? strtoull(e, NULL, 0) : 8192;
          if (!g_block_at) g_bmask = g_bwant;
          e = getenv("DM_DIRTY_FAULT_SITES"); g_fs_ms = e ? atoi(e) : 0;   // PEANUTS
#ifdef __ANDROID__
          e = getenv("DM_DIRTY_FAULT_RUN_KB"); { size_t kb = e ? strtoul(e, NULL, 0) : 128; g_frun = (kb << 10) >> g_shift; } } dm_fault_hook_register(on_fault); dm_guest_write_prep_register(prep_write); }   // PEANUTS: 128 KiB each way (256 KiB span) avoids 2 MiB collateral re-upload storms in packed texture pools
#else
          e = getenv("DM_DIRTY_FAULT_RUN_KB"); { size_t kb = e ? strtoul(e, NULL, 0) : 1024; g_frun = (kb << 10) >> g_shift; } } dm_fault_hook_register(on_fault); dm_guest_write_prep_register(prep_write); }
#endif
    atomic_fetch_add(&g_adds_total, 1);
    pthread_mutex_lock(&g_slot_mu);
    uintptr_t base = (uintptr_t)mem & ~(g_pg - 1), end = ((uintptr_t)mem + size + g_pg - 1) & ~(g_pg - 1);
    size_t np = (end - base) >> g_shift;
    int n = atomic_load(&g_nr);
    int slot = -1, fallback = -1; size_t best_cap = ~(size_t)0, fall_cap = ~(size_t)0;
    for (int b = 0, rem = n; rem > 0 && best_cap != np; b++, rem -= BLK) {
        range_t *blk = atomic_load_explicit(&g_blk[b], memory_order_acquire);
        int m = rem < BLK ? rem : BLK;
        for (int j = 0; j < m; j++) {
            range_t *c = &blk[j];
            if (atomic_load_explicit(&c->live, memory_order_acquire)) continue;
            int idx = (b << BLK_SHIFT) + j;
            if (c->cap >= np) { if (c->cap < best_cap) { best_cap = c->cap; slot = idx; if (best_cap == np) break; } }
            else if (c->cap < fall_cap) { fall_cap = c->cap; fallback = idx; }
        }
    }
    if (slot < 0) slot = fallback;
    if (slot < 0) {
        if (n >= MAX_RANGE) {
            int expected = 0;
            if (atomic_compare_exchange_strong(&g_overflow_logged, &expected, 1)) LOG("[RED] dirty-page tracking ranges are full (%d), pool %p not tracked", MAX_RANGE, mem);
            pthread_mutex_unlock(&g_slot_mu); return;
        }
        slot = n;
        if (!atomic_load_explicit(&g_blk[n >> BLK_SHIFT], memory_order_acquire)) {   // published before g_nr counts the slot (the scans read g_nr first)
            range_t *b = calloc(BLK, sizeof *b); if (!b) die("dirty-page tracking range table allocation failed (block %d)", n >> BLK_SHIFT);
            atomic_store_explicit(&g_blk[n >> BLK_SHIFT], b, memory_order_release);
        }
    }
    { int lv = atomic_fetch_add(&g_live, 1) + 1, pk = atomic_load(&g_live_peak); while (lv > pk && !atomic_compare_exchange_weak(&g_live_peak, &pk, lv)) {} }
    range_t *r = rg(slot);
    uint64_t seq = atomic_load_explicit(&r->seq, memory_order_relaxed);
    atomic_store_explicit(&r->seq, seq + 1, memory_order_release);
    atomic_thread_fence(memory_order_seq_cst);
    _Atomic uint8_t *state = atomic_load_explicit(&r->state, memory_order_relaxed);
    _Atomic uint64_t *gen = atomic_load_explicit(&r->gen, memory_order_relaxed);
    uint8_t *ever = r->ever;
    if (r->cap < np) {
        state = calloc(np, 1); gen = calloc(np, sizeof *gen); ever = calloc(np, 1);
        if (!state || !gen || !ever) die("dirty-page table allocation failed (%zu pages)", np);
        // The old array is not freed: the signal handler may still have a very brief stale reader; leak = 9 bytes per page.
        r->cap = np;
    } else {
        memset((void *)state, 0, np); memset((void *)gen, 0, np * sizeof *gen); memset(ever, 0, np);
    }
    atomic_store_explicit(&r->base, base, memory_order_relaxed);
    atomic_store_explicit(&r->end, end, memory_order_relaxed);
    r->mem = (uintptr_t)mem;
    atomic_store_explicit(&r->state, state, memory_order_relaxed);
    atomic_store_explicit(&r->gen, gen, memory_order_relaxed);
    r->ever = ever; atomic_store(&r->red, 0);
    atomic_store_explicit(&r->born, atomic_fetch_add(&g_now, 1) + 1, memory_order_relaxed); atomic_fetch_add(&g_now, 1);   // PEANUTS: published by the release store of live/seq below; stamps taken from now on are past it
    int new_n = slot == n ? n + 1 : n;
    if (slot == n) atomic_store_explicit(&g_nr, new_n, memory_order_release);
    _Atomic uint64_t *idx = atomic_load_explicit(&g_cidx, memory_order_relaxed);
    if (!idx && new_n >= CIDX_THRESH) {
        idx = calloc(CIDX_N, sizeof *idx);
        if (idx) {
            for (int i = 0; i < new_n; i++) {
                if (i == slot || atomic_load_explicit(&rg(i)->live, memory_order_relaxed)) {
                    range_t *ri = rg(i);
                    cidx_add(idx, i, atomic_load_explicit(&ri->base, memory_order_relaxed), atomic_load_explicit(&ri->end, memory_order_relaxed));
                }
            }
            atomic_store_explicit(&g_cidx, idx, memory_order_release);
        }
    } else if (idx) {
        cidx_add(idx, slot, base, end);
    }
    atomic_store_explicit(&r->live, 1, memory_order_release);
    atomic_store_explicit(&r->seq, seq + 2, memory_order_release);
    pthread_mutex_unlock(&g_slot_mu);
}
// Pool destruction: first restore still-protected pages to writable (the pool memory may be reused for something else once returned to the game), then mark invalid
void nvn_dirty_remove_range(const void *mem) {
    pthread_mutex_lock(&g_slot_mu);
    range_t *r = NULL; int n = atomic_load(&g_nr);
    for (int i = 0; i < n && !r; i++) if (live_at(i) && rg(i)->mem == (uintptr_t)mem) r = rg(i);   // Match by the pool's exact start: an adjacent pool sharing a page may have the same rounded base
    if (r) {
        uintptr_t rb = atomic_load_explicit(&r->base, memory_order_relaxed), re = atomic_load_explicit(&r->end, memory_order_relaxed);
        prep_write((void *)rb, re - rb);
        atomic_store_explicit(&r->live, 0, memory_order_release);
        atomic_fetch_sub(&g_live, 1);
    }
    pthread_mutex_unlock(&g_slot_mu);
}
int nvn_dirty_tracked(const void *addr, size_t len) {
    return find_span((uintptr_t)addr, len) != NULL;
}
// The tracked range holding [addr, addr+len), as a handle a caller keeps (packaged textures: the scan over every range ran twice per texture lookup). NULL = untracked
const void *nvn_dirty_span(const void *addr, size_t len) { return len ? find_span((uintptr_t)addr, len) : NULL; }
// Set read-only: mark the pages BUSY first and mark them PROT only after mprotect has landed (for the order and the invariant see the state notes at the top of the file)
void nvn_dirty_protect(const void *addr, size_t len) {
    // Keep this descriptor live through the last mprotect. Retirement restores
    // RW under this same mutex; it must not finish between lookup and PG_BUSY.
    pthread_mutex_lock(&g_slot_mu);
    range_t *r = len ? find_span((uintptr_t)addr, len) : NULL;
    if (!r) { pthread_mutex_unlock(&g_slot_mu); return; }
    range_snap_t s = snap_locked(r);
    uintptr_t a = (uintptr_t)addr, p = (a - s.base) >> g_shift, q = (a + len - 1 - s.base) >> g_shift;
    if (g_bmask) block_bounds(&s, &p, &q);
    // Consecutive pages are merged into one mprotect (per-page calls reach thousands per frame on the first upload of large textures; character select page startup frame 5: 4888 calls).
    // Pages already PROT / BUSY break the consecutive run: do not protect again, and do not touch pages another thread is changing.
    // A BUSY page is waited out (the run so far is protected first, so none of ours is BUSY meanwhile) and looked at again: an unprotect in progress leaves the page writable
    // with a generation the caller's stamp may cover, so skipped, its later writes never faulted and the texture stayed stale (MacNativeGames a166602)
    // A run whose mprotect fails is not protected (vm.max_map_count reached: ENOMEM; see the note at mp). Linux may have made part of it read-only before failing, so the run is
    // made writable again, and its pages stay NONE with GEN_UNPROT: the textures over them count as written at every check instead of keeping their first upload. The clock
    // moves, so the next check runs (vka_tex_prepare scans only when it moved). A page that cannot be made writable again either stays PROT (GEN_UNPROT too): NONE would
    // break the invariant, and its first write faults into unprotect_page. A later protection of such a page that succeeds stamps it (one more upload, then tracked as any
    // other). The failure is logged once per range, after the mutex is let go (a log line takes stderr's lock)
    uintptr_t run = 0, fa = 0; size_t fn = 0; int open = 0, fresh = 0, nfail = 0, ferr = 0, nstuck = 0;
    for (uintptr_t i = p; i <= q + 1; i++) {
        uint8_t st = PG_NONE;
        int took = i <= q && atomic_compare_exchange_strong(&s.state[i], &st, PG_BUSY);
        if (took && !r->ever[i]) { r->ever[i] = 1; if (!fresh) { fresh = 1; if (++g_ever == g_block_at && g_bwant && g_bmask != g_bwant) { g_bmask = g_bwant; LOG("dirty-page tracking: %llu regions protected so far, from now on in blocks of %zu KiB", (unsigned long long)g_ever, (size_t)((g_bwant + 1) >> 10)); } } }
        else fresh = 0;
        if (took && !open) { run = i; open = 1; }
        if (!took && open) {
            uintptr_t ra = s.base + (run << g_shift); size_t rn = (i - run) << g_shift; int err = mp(ra, rn, PROT_READ);
            if (!err) {
                for (uintptr_t k = run; k < i; k++) { if (atomic_load(&s.gen[k]) == GEN_UNPROT) stamp_page(&s, k); atomic_store(&s.state[k], PG_PROT); }
            } else {
                int rerr = mp(ra, rn, PROT_READ | PROT_WRITE);
                for (uintptr_t k = run; k < i; k++) {
                    int w = !rerr || !mp(s.base + (k << g_shift), g_pg, PROT_READ | PROT_WRITE);
                    atomic_store(&s.gen[k], GEN_UNPROT); atomic_store(&s.state[k], w ? PG_NONE : PG_PROT); nstuck += !w;
                }
                atomic_fetch_add(&g_now, 1);
                if (!nfail++) { fa = ra; fn = rn; ferr = err; }
            }
            open = 0;
        }
        if (!took && i <= q && st == PG_BUSY && busy_wait(&s, i)) i--;   // this page again
    }
    int red = nfail && !atomic_exchange(&r->red, 1); uintptr_t rb = s.base, re = s.end, rm = r->mem;
    pthread_mutex_unlock(&g_slot_mu);
    if (red) {
        long maps = -1, maxc = -1;
#if defined(__linux__)
        {   // the process's mappings and their limit: each protection splits a mapping, and past vm.max_map_count mprotect answers ENOMEM
            FILE *f = fopen("/proc/self/maps", "re"); if (f) { int c; maps = 0; while ((c = getc(f)) != EOF) maps += c == '\n'; fclose(f); }
            f = fopen("/proc/sys/vm/max_map_count", "re"); if (f) { if (fscanf(f, "%ld", &maxc) != 1) maxc = -1; fclose(f); }
        }
#endif
        LOG("[RED] dirty-page tracking: mprotect(read-only) of %#lx+%#zx failed (errno %d: %s; %d runs in this call, %llu mprotect failures so far) in pool %#lx (range %#lx-%#lx); "
            "process mappings %ld, vm.max_map_count %ld: those pages stay writable and their textures upload again at every check%s",
            (unsigned long)fa, fn, ferr, strerror(ferr > 0 ? ferr : 0), nfail, (unsigned long long)atomic_load(&g_mp_fail), (unsigned long)rm, (unsigned long)rb, (unsigned long)re, maps, maxc,
            nstuck ? "; some could not be made writable again and stay protected (their first write faults and unprotects them)" : "");
    }
}
// A swap of guest pages under the tracker (the Vulkan replay placing a pool whose textures it already tracks, vka_mem.c place): the swap reads the range's protections,
// copies the pages and puts the protections back on the new ones, so a page this module protected or unprotected meanwhile would come out with the wrong protection for
// its state (read-only and NONE: a writer spins forever; writable and PROT: its writes are missed). So the swap holds the tracker: every protected page of the range is
// released first, as a host write would (stamped: its textures upload again), and g_slot_mu stays held, so nvn_dirty_protect waits until the swap ends. With no page of
// the range protected, the fault and pre-write paths change nothing there. The holder must not wait for anything that waits on nvn_dirty_protect's callers
// Coarser blocks from now on (the Vulkan replay's memory maps budget, vka_mem.c maps_tick): a power of two of at least a page; the block size only grows. Blocks start at
// once whatever DM_DIRTY_BLOCK_AT says. A boundary of the coarser block is also one of every finer block, so no split made before lies where the new blocks would not
// have made one: from here on new splits land only on the coarse boundaries. Pages already protected stay as they are; the next protection or release of a block takes
// the whole coarse block. Returns the block size in force (0 = by the page: the tracker has not started)
size_t nvn_dirty_block_at_least(size_t bytes) {
    pthread_mutex_lock(&g_slot_mu);
    size_t cur = g_bmask ? (size_t)g_bmask + 1 : 0;
    if (g_pg && bytes > cur && bytes > g_pg && !(bytes & (bytes - 1))) {
        g_bwant = bytes - 1; atomic_store(&g_bmask, (uintptr_t)(bytes - 1)); cur = bytes;
        LOG("dirty-page tracking: in blocks of %zu KiB from now on (%llu regions protected so far)", bytes >> 10, (unsigned long long)g_ever);
    }
    pthread_mutex_unlock(&g_slot_mu);
    return cur;
}
size_t nvn_dirty_block_bytes(void) { uintptr_t m = atomic_load(&g_bmask); return m ? (size_t)m + 1 : 0; }
void nvn_dirty_unprotect_unused(const void *addr, size_t len) {   // PEANUTS: release interior block-aligned pages of a destroyed tracked texture so allocator reuse does not fault or trip fault_run on live neighbors
    if (!addr || !len || !g_pg) return;
    pthread_mutex_lock(&g_slot_mu);
    range_t *r = find_span((uintptr_t)addr, len);
    if (r) {
        range_snap_t s = snap_locked(r);
        uintptr_t blk = g_bmask ? g_bmask + 1 : g_pg;
        uintptr_t a = ((uintptr_t)addr + blk - 1) & ~(blk - 1);
        uintptr_t e = ((uintptr_t)addr + len) & ~(blk - 1);
        if (a < s.base) a = s.base;
        if (e > s.end) e = s.end;
        if (e > a) {
            uintptr_t p = (a - s.base) >> g_shift;
            uintptr_t q = (e - 1 - s.base) >> g_shift;
            release_pages(&s, p, q, NULL);
        }
    }
    pthread_mutex_unlock(&g_slot_mu);
}
void nvn_dirty_hold(const void *addr, size_t len) { pthread_mutex_lock(&g_slot_mu); if (g_pg) prep_write((void *)addr, len); }
void nvn_dirty_unhold(void) { pthread_mutex_unlock(&g_slot_mu); }
void nvn_dirty_release_all(void) {
    pthread_mutex_lock(&g_slot_mu);
    int n = atomic_load(&g_nr);
    for (int i = 0; i < n; i++) {
        if (!live_at(i)) continue;
        range_snap_t s = snap_locked(rg(i));
        size_t np = (s.end - s.base) >> g_shift;
        if (np > 0) release_pages(&s, 0, np - 1, NULL);
    }
    pthread_mutex_unlock(&g_slot_mu);
}
uint64_t nvn_dirty_now(void) { return atomic_load(&g_now); }
int nvn_dirty_since_span(const void *span, const void *addr, size_t len, uint64_t stamp) {
    if (!len) return 0;
    range_t *r = (range_t *)span; uintptr_t a0 = (uintptr_t)addr;   // the kept handle still holds the span (a slot reused by another pool over the same memory is as good): no scan
    range_snap_t s; uint64_t seq = 0, born = 0;
    if (!r || !snap_range(r, &s, &seq, &born) || a0 < s.base || a0 + len > s.end) {
        r = find_span(a0, len);
        if (!r || !snap_range(r, &s, &seq, &born) || a0 < s.base || a0 + len > s.end) return 1;   // When untracked or concurrently reused, conservatively treat as dirty
    }
    if (stamp < born) return 1;   // PEANUTS: checked before this pool was registered over the memory (born)
    uintptr_t p = (a0 - s.base) >> g_shift, q = (a0 + len - 1 - s.base) >> g_shift;
    for (uintptr_t i = p; i <= q; i++) if (atomic_load(&s.gen[i]) > stamp) return 1;   // The generation of the last write before upload is <= the stamp; any later write must be > the stamp
    atomic_thread_fence(memory_order_acquire);
    if (atomic_load_explicit(&r->seq, memory_order_relaxed) != seq) return 1;   // slot reused mid-scan: conservatively dirty
    return 0;
}
// The written part of [addr, addr+len) since stamp, by pages: [*lo, *hi) as offsets from addr (clipped to the span). 0 = nothing written; untracked = all of it
int nvn_dirty_bounds_since(const void *span, const void *addr, size_t len, uint64_t stamp, size_t *lo, size_t *hi) {
    *lo = 0; *hi = len;
    if (!len) return 0;
    range_t *r = (range_t *)span; uintptr_t a = (uintptr_t)addr;
    range_snap_t s; uint64_t seq = 0, born = 0;
    if (!r || !snap_range(r, &s, &seq, &born) || a < s.base || a + len > s.end) {
        r = find_span(a, len);
        if (!r || !snap_range(r, &s, &seq, &born) || a < s.base || a + len > s.end) return 1;
    }
    if (stamp < born) return 1;   // PEANUTS: every page counts (born); *lo, *hi are the whole of it already
    uintptr_t p = (a - s.base) >> g_shift, q = (a + len - 1 - s.base) >> g_shift, f = UINTPTR_MAX, l = 0;
    for (uintptr_t i = p; i <= q; i++) if (atomic_load(&s.gen[i]) > stamp) { if (f == UINTPTR_MAX) f = i; l = i; }
    atomic_thread_fence(memory_order_acquire);
    if (atomic_load_explicit(&r->seq, memory_order_relaxed) != seq) { *lo = 0; *hi = len; return 1; }
    if (f == UINTPTR_MAX) return 0;
    uintptr_t b0 = s.base + (f << g_shift), b1 = s.base + ((l + 1) << g_shift);
    *lo = b0 > a ? b0 - a : 0; *hi = b1 - a < len ? b1 - a : len;
    return 1;
}
void nvn_dirty_debug(const void *span, const void *addr, size_t len, uint64_t stamp, char *out, size_t n) {   // diagnostics (DM_VK_NANSCAN): the kept range, the range now, page states and generations
    range_t *k = (range_t *)span, *r = find_span((uintptr_t)addr, len);
    int live = k && atomic_load(&k->live), np = 0, nn = 0, nb = 0, nl = 0, nu = 0; uint64_t mg = 0;
    range_snap_t rs = {0}; int rs_ok = r && snap_range(r, &rs, NULL, NULL) && (uintptr_t)addr >= rs.base && (uintptr_t)addr + len <= rs.end;
    if (rs_ok) { uintptr_t a = (uintptr_t)addr, p = (a - rs.base) >> g_shift, q = (a + len - 1 - rs.base) >> g_shift;
        for (uintptr_t i = p; i <= q; i++) { uint8_t st = atomic_load(&rs.state[i]); np += st == PG_PROT; nn += st == PG_NONE; nb += st == PG_BUSY; uint64_t g = atomic_load(&rs.gen[i]); if (g > mg) mg = g; nu += g == GEN_UNPROT; nl++; } }
    size_t o0 = (size_t)snprintf(out, n, "mprotect failures %llu (errno %d, last %#lx+%#zx prot %d); %d pages whose protection failed; ", (unsigned long long)atomic_load(&g_mp_fail), atomic_load(&g_mp_errno),
                                 (unsigned long)atomic_load(&g_mp_fail_a), (size_t)atomic_load(&g_mp_fail_n), atomic_load(&g_mp_fail_prot), nu);
    if (o0 >= n) return;
    out += o0; n -= o0;
    uintptr_t kb = k ? atomic_load_explicit(&k->base, memory_order_relaxed) : 0, ke = k ? atomic_load_explicit(&k->end, memory_order_relaxed) : 0;
    snprintf(out, n, "kept range %p (%s, %#lx-%#lx), range now %p (%#lx-%#lx, base mem %#lx); %d pages: %d protected, %d writable, %d busy; newest page generation %llu, stamp %llu, clock %llu",
             span, live ? "live" : "dead", (unsigned long)kb, (unsigned long)ke, (void *)r, rs_ok ? (unsigned long)rs.base : 0ul, rs_ok ? (unsigned long)rs.end : 0ul, r ? (unsigned long)r->mem : 0ul,
             nl, np, nn, nb, (unsigned long long)mg, (unsigned long long)stamp, (unsigned long long)atomic_load(&g_now));
}
int nvn_dirty_since(const void *addr, size_t len, uint64_t stamp) { return nvn_dirty_since_span(NULL, addr, len, stamp); }
void nvn_dirty_slot_stats(int *live, int *used_slots, uint64_t *adds_total) {
    int n = atomic_load(&g_nr), active = 0;
    for (int i = 0; i < n; i++) active += live_at(i) != 0;
    *live = active; *used_slots = n; *adds_total = atomic_load(&g_adds_total);
}
void nvn_dirty_stats(uint64_t *faults, uint64_t *preps) { *faults = atomic_load(&g_faults); *preps = atomic_load(&g_preps); }
void nvn_dirty_mp_fail(uint64_t *fails, int *err) { *fails = atomic_load(&g_mp_fail); *err = atomic_load(&g_mp_errno); }
void nvn_dirty_mp_stats(uint64_t *calls, uint64_t *pages, uint64_t *ns) {
    static plat_timebase_t tb; if (!tb.denom) plat_timebase(&tb);
    *calls = atomic_load(&g_mp_calls); *pages = atomic_load(&g_mp_pages); *ns = atomic_load(&g_mp_ticks) * tb.numer / tb.denom;
}
