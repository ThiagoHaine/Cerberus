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
#include <dlfcn.h>
#include <errno.h>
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
