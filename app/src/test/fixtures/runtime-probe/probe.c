/*
 * Cerberus runtime probe.
 * Small windowed Windows x86-64 program used to exercise the GameNative
 * custom-game path. The source is part of this project and has no third-party code.
 *
 * Build (w64devkit or any mingw-w64 x86_64 gcc):
 *   gcc -mwindows -O2 -municode -o CerberusProbe.exe probe.c
 */
#define WIN32_LEAN_AND_MEAN
#include <windows.h>

static int clicks;
static wchar_t status[160] = L"Aguardando teclado e mouse. Esc ou Alt+F4 encerra.";

static void paint(HWND hwnd) {
    PAINTSTRUCT ps;
    HDC hdc = BeginPaint(hwnd, &ps);
    const wchar_t *title = L"Cerberus runtime probe";
    TextOutW(hdc, 24, 24, title, lstrlenW(title));
    TextOutW(hdc, 24, 56, status, lstrlenW(status));
    EndPaint(hwnd, &ps);
}

static LRESULT CALLBACK wnd_proc(HWND hwnd, UINT msg, WPARAM wparam, LPARAM lparam) {
    switch (msg) {
    case WM_LBUTTONDOWN:
        clicks++;
        wsprintfW(status, L"Mouse: clique %d em %d,%d", clicks, (int)(short)LOWORD(lparam), (int)(short)HIWORD(lparam));
        InvalidateRect(hwnd, NULL, TRUE);
        return 0;
    case WM_KEYDOWN:
        if (wparam == VK_ESCAPE) {
            DestroyWindow(hwnd);
            return 0;
        }
        wsprintfW(status, L"Teclado: tecla virtual %u", (unsigned)wparam);
        InvalidateRect(hwnd, NULL, TRUE);
        return 0;
    case WM_PAINT:
        paint(hwnd);
        return 0;
    case WM_DESTROY:
        PostQuitMessage(0);
        return 0;
    default:
        return DefWindowProcW(hwnd, msg, wparam, lparam);
    }
}

int WINAPI wWinMain(HINSTANCE instance, HINSTANCE previous, PWSTR command, int show) {
    WNDCLASSW window_class;
    HWND hwnd;
    MSG message;

    (void)previous;
    (void)command;
    ZeroMemory(&window_class, sizeof(window_class));
    window_class.lpfnWndProc = wnd_proc;
    window_class.hInstance = instance;
    window_class.lpszClassName = L"CerberusProbeWindow";
    window_class.hCursor = LoadCursorW(NULL, IDC_ARROW);
    window_class.hbrBackground = (HBRUSH)(COLOR_WINDOW + 1);
    RegisterClassW(&window_class);
    hwnd = CreateWindowExW(
        0,
        window_class.lpszClassName,
        L"Cerberus runtime probe",
        WS_OVERLAPPEDWINDOW | WS_VISIBLE,
        CW_USEDEFAULT,
        CW_USEDEFAULT,
        720,
        420,
        NULL,
        NULL,
        instance,
        NULL);
    if (!hwnd) {
        return 1;
    }
    ShowWindow(hwnd, show);
    while (GetMessageW(&message, NULL, 0, 0) > 0) {
        TranslateMessage(&message);
        DispatchMessageW(&message);
    }
    return (int)message.wParam;
}
