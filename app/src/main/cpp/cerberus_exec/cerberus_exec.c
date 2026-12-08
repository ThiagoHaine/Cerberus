/*
 * cerberus_exec — let Box64 re-exec itself without being wrapped again.
 *
 * libredirect's execve hook rewrites every ELF as
 *   linker64 <program> <program> <args...>
 * Box64 then treats argv[1] as the x86_64 guest. A FitGirl codec is started
 * by Box64 re-executing itself (`box64 wine-preloader wine rz.exe`), so the
 * rewrite becomes `box64 box64 wine-preloader ...` and Box64 tries to
 * emulate its own ARM64 binary. That SIGSEGV kills the unpack with no
 * message on the console.
 *
 * This library is the first LD_PRELOAD. An exec of box64 or box86 goes
 * straight to the kernel; every other exec is left to the next hook.
 *
 * GPL-3.0-or-later, same terms as Cerberus.
 */
#define _GNU_SOURCE
#include <ctype.h>
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <stdlib.h>
#include <string.h>
#include <sys/syscall.h>
#include <unistd.h>

static int is_box(const char *path) {
    const char *base;
    if (!path || !path[0]) return 0;
    base = strrchr(path, '/');
    base = base ? base + 1 : path;
    return strcmp(base, "box64") == 0 || strcmp(base, "box86") == 0;
}

static int raw_exec(const char *path, char *const argv[], char *const envp[]) {
    return (int)syscall(__NR_execve, path, argv, envp);
}

static int next_exec(const char *path, char *const argv[], char *const envp[]) {
    int (*next)(const char *, char *const[], char *const[]) = dlsym(RTLD_NEXT, "execve");
    if (!next) return raw_exec(path, argv, envp);
    return next(path, argv, envp);
}

int execve(const char *path, char *const argv[], char *const envp[]) {
    if (is_box(path)) return raw_exec(path, argv, envp);
    return next_exec(path, argv, envp);
}

static int ends_with_ci(const char *text, const char *suffix) {
    size_t text_len = strlen(text);
    size_t suffix_len = strlen(suffix);
    size_t i;
    if (text_len < suffix_len) return 0;
    text += text_len - suffix_len;
    for (i = 0; i < suffix_len; i++) {
        if (tolower((unsigned char)text[i]) != tolower((unsigned char)suffix[i])) return 0;
    }
    return 1;
}

/*
 * Wine 9 starts one conhost.exe per console. Cuphead's codecs each get one.
 * The first conhost is the cmd console; later ones are only --server.
 * Exiting before wineserver init makes the parent's CreateProcess fail.
 * init_console ignores that and leaves existing std handles in place.
 *
 * Active only when this process inherited CERBERUS_SKIP_HEADLESS_CONHOST=1
 * or its WINEPREFIX contains .cerberus-skip-conhost. Game prefixes never
 * have that file, and a game session does not delete anything here.
 * The "first console" sentinel lives in that same prefix.
 */
static int prefix_file(char *out, size_t cap, const char *prefix, const char *name) {
    size_t prefix_len = strlen(prefix);
    size_t name_len = strlen(name);
    if (prefix_len == 0 || prefix_len + 1 + name_len + 1 > cap) return 0;
    memcpy(out, prefix, prefix_len);
    out[prefix_len] = '/';
    memcpy(out + prefix_len + 1, name, name_len + 1);
    return 1;
}
static int has_token(const char *buf, int n, const char *token) {
    int i;
    for (i = 0; i < n; ) {
        const char *item = buf + i;
        int len = (int)strlen(item);
        if (strcmp(item, token) == 0) return 1;
        i += len + 1;
    }
    return 0;
}

static void skip_headless_conhost(void) __attribute__((constructor));
static void skip_headless_conhost(void) {
    const char *flag = getenv("CERBERUS_SKIP_HEADLESS_CONHOST");
    const char *prefix = getenv("WINEPREFIX");
    char enable[1024];
    char sentinel[1024];
    char buf[16384];
    int fd, n, i;
    int conhost = 0;
    int headless = 0;
    int enabled = flag && strcmp(flag, "1") == 0;
    if (!enabled && prefix && prefix_file(enable, sizeof(enable), prefix, ".cerberus-skip-conhost"))
        enabled = access(enable, F_OK) == 0;
    if (!enabled) return;
    fd = open("/proc/self/cmdline", O_RDONLY | O_CLOEXEC);
    if (fd < 0) return;
    n = (int)read(fd, buf, sizeof(buf) - 1);
    close(fd);
    if (n <= 0) return;
    buf[n] = '\0';
    for (i = 0; i < n; ) {
        char *token = buf + i;
        int len = (int)strlen(token);
        if (ends_with_ci(token, "conhost.exe")) conhost = 1;
        if (strcmp(token, "--headless") == 0) headless = 1;
        i += len + 1;
    }
    if (!conhost) return;
    if (headless) _exit(0);
    if (!has_token(buf, n, "--server")) return;
    if (has_token(buf, n, "--unix") || has_token(buf, n, "--width") || has_token(buf, n, "--signal"))
        return;
    if (!prefix || !prefix_file(sentinel, sizeof(sentinel), prefix, ".cerberus-first-conhost")) return;
    fd = open(sentinel, O_CREAT | O_EXCL | O_WRONLY | O_CLOEXEC, 0644);
    if (fd >= 0) {
        close(fd);
        return;
    }
    if (errno == EEXIST) _exit(0);
}
