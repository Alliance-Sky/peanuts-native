// PEANUTS: profile_rt_env_overrides (profile_rt.c): DM_<KEY>=0 / 1 replaces a loaded profile's switch for one run, anything else leaves it, and the message
// names what changed. Built and run once by peanuts/scripts/check-runtime-profile.sh against any title's profile.bin
#include "profile_rt.h"
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

static int fails;
#define CHECK(c, ...) do { if (!(c)) { fails++; printf("FAIL: "); printf(__VA_ARGS__); printf("\n"); } } while (0)

static void one(const char *env, uint32_t *field) {
    char msg[256], want[64];
    unsetenv(env); uint32_t was = *field; profile_rt_env_overrides(msg, sizeof msg);
    CHECK(*field == was, "%s unset: the profile's %u kept, got %u", env, was, *field);
    for (int v = 0; v < 2; v++) {
        setenv(env, v ? "1" : "0", 1); profile_rt_env_overrides(msg, sizeof msg);
        snprintf(want, sizeof want, "%s=%d", env, v);
        CHECK(*field == (uint32_t)v, "%s=%d: field %u", env, v, *field);
        CHECK(strstr(msg, want) != NULL, "%s=%d: the message names it: '%s'", env, v, msg);
    }
    setenv(env, "yes", 1); *field = was; profile_rt_env_overrides(msg, sizeof msg);
    CHECK(*field == was, "%s=yes: ignored, got %u", env, *field);
    CHECK(strstr(msg, env) == NULL, "%s=yes: not in the message '%s'", env, msg);
    unsetenv(env);
}

int main(int argc, char **argv) {
    if (argc != 2) { fprintf(stderr, "usage: env_override <profile.bin>\n"); return 2; }
    const char *err = profile_rt_load(argv[1]);
    if (err) { fprintf(stderr, "profile_rt_load: %s\n", err); return 2; }
    one("DM_AVC_LOW_LATENCY", &g_profile.avc_low_latency);
    one("DM_RENDER_COND", &g_profile.render_cond);
    one("DM_TEX_DIRTY_UPLOAD", &g_profile.tex_dirty_upload);
    one("DM_TEX_FLUSH_UPLOAD", &g_profile.tex_flush_upload);
    one("DM_PERF_BOOST", &g_profile.perf_boost);
    one("DM_SWKBD_WORD_GUARD", &g_profile.ikb_word_guard);
    one("DM_PUSH_DESC_QCOM_OLD_OFF", &g_profile.push_desc_qcom_old_off);
    one("DM_SB_GW", &g_profile.sb_gw);
    {
        char m[256];
        setenv("DM_MOVIE_NV12_COLORSPACE", "3", 1); profile_rt_env_overrides(m, sizeof m);
        CHECK(g_profile.movie_nv12_colorspace == 3 && strstr(m, "DM_MOVIE_NV12_COLORSPACE=3"), "colorspace=3");
        setenv("DM_MOVIE_NV12_COLORSPACE", "9", 1); profile_rt_env_overrides(m, sizeof m);
        CHECK(g_profile.movie_nv12_colorspace == 3, "colorspace=9 ignored");
        unsetenv("DM_MOVIE_NV12_COLORSPACE");

        setenv("DM_VK_BASELINE", "20260401", 1); profile_rt_env_overrides(m, sizeof m);
        CHECK(g_profile.baseline == 20260401u && strstr(m, "DM_VK_BASELINE=20260401"), "baseline=20260401");
        unsetenv("DM_VK_BASELINE");

        setenv("DM_STDALLOC_CAP_MB", "1024", 1); profile_rt_env_overrides(m, sizeof m);
        CHECK(g_profile.stdalloc_cap == (1024ull << 20) && strstr(m, "DM_STDALLOC_CAP_MB=1024"), "stdalloc_cap=1024");
        unsetenv("DM_STDALLOC_CAP_MB");

        setenv("DM_SYS_RESOURCE_MB", "0", 1); profile_rt_env_overrides(m, sizeof m);
        CHECK(g_profile.sys_resource == 0 && strstr(m, "DM_SYS_RESOURCE_MB=0"), "sys_resource=0");
        setenv("DM_SYS_RESOURCE_MB", "32", 1); profile_rt_env_overrides(m, sizeof m);
        CHECK(g_profile.sys_resource == (32ull << 20), "sys_resource=32");
        unsetenv("DM_SYS_RESOURCE_MB");

        setenv("DM_NVN_SHADER_KEY_SKIP", "0x30,4", 1); profile_rt_env_overrides(m, sizeof m);
        CHECK(g_profile.shader_key_skip_off == 0x30 && g_profile.shader_key_skip_len == 4 && strstr(m, "DM_NVN_SHADER_KEY_SKIP=0x30,4"), "shader_key_skip=0x30,4");
        setenv("DM_NVN_SHADER_KEY_SKIP", "0x900,4", 1); profile_rt_env_overrides(m, sizeof m);
        CHECK(g_profile.shader_key_skip_off == 0x30 && g_profile.shader_key_skip_len == 4, "shader_key_skip out-of-range ignored");
        unsetenv("DM_NVN_SHADER_KEY_SKIP");

        uint64_t r0 = g_profile.mem_reserve, s0 = g_profile.mem_stack;
        setenv("DM_MEM_RESERVE_MB", "6144", 1); setenv("DM_MEM_STACK_MB", "128", 1); profile_rt_env_overrides(m, sizeof m);
        CHECK(g_profile.mem_reserve == (6144ull << 20) && g_profile.mem_stack == (128ull << 20), "mem_reserve/stack override");
        setenv("DM_MEM_RESERVE_MB", "256", 1); profile_rt_env_overrides(m, sizeof m);
        CHECK(g_profile.mem_reserve == (6144ull << 20), "too-small mem_reserve rejected");
        unsetenv("DM_MEM_RESERVE_MB"); unsetenv("DM_MEM_STACK_MB");
        g_profile.mem_reserve = r0; g_profile.mem_stack = s0;

        setenv("DM_UE_FPS_CVAR", "t.MaxFPS", 1); profile_rt_env_overrides(m, sizeof m);
        CHECK(!strcmp(g_profile.ue_fps_cvar, "t.MaxFPS") && strstr(m, "DM_UE_FPS_CVAR=t.MaxFPS"), "ue_fps_cvar");
        unsetenv("DM_UE_FPS_CVAR");

        setenv("DM_ROMFS_SUBST", "a.bin=b.bin", 1); profile_rt_env_overrides(m, sizeof m);
        CHECK(!strcmp(g_profile.romfs_subst, "a.bin=b.bin") && strstr(m, "DM_ROMFS_SUBST=<set>"), "romfs_subst");
        unsetenv("DM_ROMFS_SUBST");
    }
    char msg[8]; setenv("DM_AVC_LOW_LATENCY", "0", 1); profile_rt_env_overrides(msg, sizeof msg);   // a short buffer stays terminated
    CHECK(memchr(msg, 0, sizeof msg) != NULL, "a short message buffer is terminated");
    printf("env_override: %s\n", fails ? "FAILED" : "ok");
    return fails != 0;
}
