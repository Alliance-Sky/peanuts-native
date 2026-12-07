// PEANUTS: online play's nn::ssl (dm/peanuts/net/pn_ssl.c, on the vendored Mbed TLS): a Connection destroyed while the game's other threads wait in it. A reader and
// a writer wait in the handshake to a server on 127.0.0.1 that never answers. Destroy ends both (R_NO_SOCKET), and the connection is freed only after the last
// of them has left it. Built with the address sanitizer: a use after the free is an error, and so is a connection that is never freed (a leak at exit). Then a
// handshake that failed stays failed. Linux only, as t_pn_net_coop.c; nothing leaves the machine
#include "../../peanuts/net/pn_net.h"
#include <sys/types.h>
#include <sys/socket.h>
pid_t gettid(void);   // glibc declares it only with _GNU_SOURCE, which the host headers do not take on Linux (plat.h's sigcontext)
#undef PN_FORCE
#undef PN_FORCE_BIG
#define PN_FORCE(mangled, why, ret, cname, ...) static ret cname(__VA_ARGS__)   // the online hooks as plain functions of this test
#define PN_FORCE_BIG(mangled, why, ret, cname, ...) const char cname##_bs[1] = {0}; static ret cname(__VA_ARGS__)   // _bs: what pn_ssl.c's BOTH table points at
#include "../../peanuts/net/pn_ssl.c"   // pn_net.c is t_pn_ssl_destroy_net.c's (the two share names of their own)
#include <stdio.h>
#include <time.h>
int t_socket_tcp(void);                                    // t_pn_ssl_destroy_net.c: the online hooks' Socket and Connect
int t_connect(int g, const unsigned char *sa, unsigned n);

module_t *g_mod;
int g_nmod;
static int g_errno;
static int *errno_loc(void) { return &g_errno; }
void *guest_sym(const char *name) { return !strcmp(name, "__errno_location") ? (void *)errno_loc : NULL; }
module_t *module_of(const void *p) { (void)p; return NULL; }
void dm_thread_native_wait(int entering) { (void)entering; }
void *dm_bigstack_caller(void *ra) { return ra; }
const void *plat_table(const char *name, unsigned long *size) { (void)name; *size = 0; return NULL; }
int dm_sk_poll(void *fds, uint64_t n, int ms) { (void)fds; (void)n; (void)ms; return 0; }   // hle_net.c's: no descriptor here is upstream's
int dm_sk_select(int nfds, const uint64_t *r, const uint64_t *w, const uint64_t *e, const int64_t *tv) { (void)nfds; (void)r; (void)w; (void)e; (void)tv; return 0; }
int dm_sk_geterr(void) { return 0; }
void dm_nifm_local_mode(int on) { (void)on; }

static int checks, failures;
#define CHECK(c, text) do { checks++; if (!(c)) { failures++; fprintf(stderr, "FAIL: %s\n", text); } } while (0)
static char t_ctx, t_conn, t_conn2;   // the game's objects: only their addresses count
static Result g_read_r = 1, g_write_r = 1;
static void *reader(void *u) { (void)u; char b[16]; int n = 0; g_read_r = cn_read(&t_conn, b, &n, sizeof b); return NULL; }
static void *writer(void *u) { (void)u; int n = 0; g_write_r = cn_write(&t_conn, "hello", &n, 5); return NULL; }

static int server(uint16_t *port) {   // a TCP server on 127.0.0.1 that takes connections and never answers
    int s = socket(AF_INET, SOCK_STREAM, 0); struct sockaddr_in a = {.sin_family = AF_INET, .sin_addr.s_addr = htonl(INADDR_LOOPBACK)}; socklen_t l = sizeof a;
    if (s < 0 || bind(s, (struct sockaddr *)&a, sizeof a) || listen(s, 4) || getsockname(s, (struct sockaddr *)&a, &l)) return -1;
    *port = ntohs(a.sin_port); return s;
}
static int game_socket(uint16_t port) {   // the game's blocking TCP socket, connected through the online hooks
    int g = t_socket_tcp();
    unsigned char sa[16] = {16, 2, (unsigned char)(port >> 8), (unsigned char)port, 127, 0, 0, 1};
    return g >= 0 && t_connect(g, sa, sizeof sa) == 0 ? g : -1;
}

int main(void) {
    uint16_t port = 0; int srv = server(&port);
    CHECK(srv >= 0, "a server on 127.0.0.1");
    if (srv < 0) return 1;
    int g = game_socket(port), peer = accept(srv, NULL, NULL);
    CHECK(g >= 0 && peer >= 0, "the game's socket connects");
    CHECK(ctx_create(&t_ctx, 1) == RES_OK && cn_create(&t_conn, &t_ctx) == RES_OK && cn_host(&t_conn, "server.test", 11) == RES_OK && cn_socket(&t_conn, g) == RES_OK,
          "a Connection on it, blocking, with a host name");
    pthread_t a, b; pthread_create(&a, NULL, reader, NULL); pthread_create(&b, NULL, writer, NULL);
    nanosleep(&(struct timespec){0, 300000000}, NULL);   // both wait for the server's hello by now
    CHECK(g_read_r == 1 && g_write_r == 1, "the reader and the writer are waiting in the handshake");
    CHECK(cn_destroy(&t_conn) == RES_OK, "Destroy while two calls wait in the connection");
    pthread_join(a, NULL); pthread_join(b, NULL);
    CHECK(g_read_r == R_NO_SOCKET && g_write_r == R_NO_SOCKET, "both waiting calls end: the connection is gone");
    { char x[4]; int n = 0; CHECK(cn_read(&t_conn, x, &n, sizeof x) == R_NO_SOCKET, "a call after Destroy finds no connection"); }
    close(peer);

    // a handshake that failed stays failed: the server closes at once
    g = game_socket(port); peer = accept(srv, NULL, NULL); close(peer);
    CHECK(cn_create(&t_conn2, &t_ctx) == RES_OK && cn_host(&t_conn2, "server.test", 11) == RES_OK && cn_socket(&t_conn2, g) == RES_OK, "a second Connection");
    { char x[4]; int n = 0; Result r1 = cn_read(&t_conn2, x, &n, sizeof x), r2 = cn_read(&t_conn2, x, &n, sizeof x);
      CHECK(r1 == R_INTERNAL && r2 == R_INTERNAL, "the handshake fails, and the next call fails without trying again"); }
    CHECK(cn_destroy(&t_conn2) == RES_OK && ctx_destroy(&t_ctx) == RES_OK, "Destroy frees it at once (no call in it)");
    close(srv);
    printf("ssl Destroy with calls in flight: %d checks, %d failed\n", checks, failures);
    return failures != 0;
}
