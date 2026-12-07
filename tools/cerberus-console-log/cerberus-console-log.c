/*
 * cerberus-console-log — copy a live Windows console into a log file.
 *
 * arc-unpack draws its percentage bar only when stderr is a real console.
 * Redirecting that stream hides the bar. This process shares the console,
 * watches the screen buffer, and rewrites the log whenever that text
 * changes. A crash that never reaches the stop file still leaves the
 * last screen, including the tool's error, for the close dialog.
 *
 * Linked only to kernel32 so Proton does not need the UCRT.
 * GPL-3.0-or-later, same terms as Cerberus.
 */
#define WIN32_LEAN_AND_MEAN
#include <windows.h>

#define MAX_COLS 240
#define MAX_ROWS 120
#define MAX_LINES 80

static char transcript[MAX_LINES][MAX_COLS + 1];
static char screen[MAX_ROWS][MAX_COLS + 1];
static int held;

static int same(const char *a, const char *b) {
    while (*a && *a == *b) {
        a++;
        b++;
    }
    return *a == *b;
}

static void copy_str(char *dst, const char *src) {
    int i = 0;
    while (src[i] && i < MAX_COLS) {
        dst[i] = src[i];
        i++;
    }
    dst[i] = 0;
}

static const char *find_char(const char *s, char ch) {
    while (*s) {
        if (*s == ch) return s;
        s++;
    }
    return 0;
}

static int starts_evshim(const char *s) {
    const char *p = "evshim:";
    while (*p) {
        char a = *s++;
        char b = *p++;
        if (a >= 'A' && a <= 'Z') a = (char)(a - 'A' + 'a');
        if (b >= 'A' && b <= 'Z') b = (char)(b - 'A' + 'a');
        if (a != b) return 0;
    }
    return 1;
}

static int is_bar(const char *s) {
    return find_char(s, '%') != 0 || (find_char(s, '[') != 0 && find_char(s, ']') != 0);
}

static void remember(const char *line) {
    if (held >= MAX_LINES) {
        int row;
        for (row = 1; row < MAX_LINES; row++) copy_str(transcript[row - 1], transcript[row]);
        held = MAX_LINES - 1;
    }
    copy_str(transcript[held], line);
    held++;
}

static int observe(char screen[][MAX_COLS + 1], int count) {
    int i, k, match;
    if (count <= 0) return 0;
    if (held >= count) {
        match = 1;
        for (i = 0; i < count; i++) {
            if (!same(transcript[held - count + i], screen[i])) {
                match = 0;
                break;
            }
        }
        if (match) return 0;
    }
    /* The percentage bar rewrites its own row. Keep one copy of that row. */
    if (held >= count && count >= 1 && is_bar(screen[count - 1])) {
        match = 1;
        for (i = 0; i < count - 1; i++) {
            if (!same(transcript[held - count + i], screen[i])) {
                match = 0;
                break;
            }
        }
        if (match) {
            copy_str(transcript[held - 1], screen[count - 1]);
            return 1;
        }
    }
    k = 0;
    for (k = held < count ? held : count; k >= 0; k--) {
        match = 1;
        for (i = 0; i < k; i++) {
            if (!same(transcript[held - k + i], screen[i])) {
                match = 0;
                break;
            }
        }
        if (match) break;
    }
    if (k >= count) return 0;
    for (i = k; i < count; i++) remember(screen[i]);
    return 1;
}

static int read_screen(HANDLE con, char lines[][MAX_COLS + 1], int *count) {
    CONSOLE_SCREEN_BUFFER_INFO info;
    CHAR_INFO row[MAX_COLS];
    int width, height, start, y, n = 0;
    if (!GetConsoleScreenBufferInfo(con, &info)) return 0;
    width = info.dwSize.X;
    if (width < 1) return 0;
    if (width > MAX_COLS) width = MAX_COLS;
    height = info.dwSize.Y;
    if (height < 1) return 0;
    start = 0;
    if (height > MAX_ROWS) {
        start = height - MAX_ROWS;
        height = MAX_ROWS;
    }
    for (y = 0; y < height; y++) {
        COORD size;
        COORD origin;
        SMALL_RECT rect;
        int x, end;
        char *dst;
        size.X = (SHORT)width;
        size.Y = 1;
        origin.X = 0;
        origin.Y = 0;
        rect.Left = 0;
        rect.Top = (SHORT)(start + y);
        rect.Right = (SHORT)(width - 1);
        rect.Bottom = rect.Top;
        dst = lines[n];
        if (!ReadConsoleOutputA(con, row, size, origin, &rect)) return 0;
        end = 0;
        for (x = 0; x < width; x++) {
            unsigned char ch = (unsigned char)row[x].Char.AsciiChar;
            dst[x] = (ch == 0 || ch == '\r' || ch == '\n') ? ' ' : (char)ch;
            if (dst[x] != ' ') end = x + 1;
        }
        dst[end] = 0;
        if (end == 0 || starts_evshim(dst)) continue;
        n++;
    }
    *count = n;
    return 1;
}

static const char *skip_arg(const char *s) {
    if (*s == '"') {
        s++;
        while (*s && *s != '"') s++;
        if (*s == '"') s++;
    } else {
        while (*s && *s != ' ' && *s != '\t') s++;
    }
    while (*s == ' ' || *s == '\t') s++;
    return s;
}

static void copy_arg(char *dst, const char *s) {
    int i = 0;
    if (*s == '"') {
        s++;
        while (*s && *s != '"' && i < MAX_PATH - 1) dst[i++] = *s++;
    } else {
        while (*s && *s != ' ' && *s != '\t' && i < MAX_PATH - 1) dst[i++] = *s++;
    }
    dst[i] = 0;
}

static int write_log(const char *path) {
    HANDLE file;
    int i;
    file = CreateFileA(path, GENERIC_WRITE, FILE_SHARE_READ, NULL, CREATE_ALWAYS, FILE_ATTRIBUTE_NORMAL, NULL);
    if (file == INVALID_HANDLE_VALUE) return 0;
    for (i = 0; i < held; i++) {
        DWORD written = 0;
        int n = 0;
        while (transcript[i][n]) n++;
        WriteFile(file, transcript[i], (DWORD)n, &written, NULL);
        WriteFile(file, "\r\n", 2, &written, NULL);
    }
    CloseHandle(file);
    return 1;
}

void entry(void) {
    char log_path[MAX_PATH];
    char stop_path[MAX_PATH];
    const char *cmd;
    HANDLE con;
    int code = 1;

    cmd = skip_arg(GetCommandLineA());
    if (!*cmd) ExitProcess(2);
    copy_arg(log_path, cmd);
    cmd = skip_arg(cmd);
    if (!*cmd) ExitProcess(2);
    copy_arg(stop_path, cmd);

    con = CreateFileA("CONOUT$", GENERIC_READ | GENERIC_WRITE,
                       FILE_SHARE_READ | FILE_SHARE_WRITE, NULL, OPEN_EXISTING, 0, NULL);
    if (con == INVALID_HANDLE_VALUE) ExitProcess(1);

    while (GetFileAttributesA(stop_path) == INVALID_FILE_ATTRIBUTES) {
        int count = 0;
        if (!read_screen(con, screen, &count)) break;
        if (observe(screen, count)) write_log(log_path);
        Sleep(200);
    }
    if (write_log(log_path)) code = 0;
    CloseHandle(con);
    ExitProcess(code);
}
