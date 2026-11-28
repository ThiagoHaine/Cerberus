/*
 * Cerberus 2D probe. Draws a moving square and beeps on click.
 * Build: gcc -mwindows -O2 -municode -o CerberusProbe2D.exe probe2d.c -lgdi32 -luser32
 */
#define WIN32_LEAN_AND_MEAN
#include <windows.h>

static int x = 40;

static LRESULT CALLBACK wnd_proc(HWND hwnd, UINT msg, WPARAM wparam, LPARAM lparam) {
    switch (msg) {
    case WM_TIMER:
        x = (x + 8) % 280;
        InvalidateRect(hwnd, NULL, TRUE);
        return 0;
    case WM_LBUTTONDOWN:
        MessageBeep(MB_OK);
        return 0;
    case WM_KEYDOWN:
        if (wparam == VK_ESCAPE) DestroyWindow(hwnd);
        return 0;
    case WM_PAINT: {
        PAINTSTRUCT ps;
        HDC hdc = BeginPaint(hwnd, &ps);
        RECT box = {x, 80, x + 48, 128};
        HBRUSH brush = CreateSolidBrush(RGB(139, 92, 246));
        const wchar_t *title = L"Cerberus 2D probe";
        TextOutW(hdc, 24, 24, title, lstrlenW(title));
        FillRect(hdc, &box, brush);
        DeleteObject(brush);
        EndPaint(hwnd, &ps);
        return 0;
    }
    case WM_DESTROY:
        PostQuitMessage(0);
        return 0;
    default:
        return DefWindowProcW(hwnd, msg, wparam, lparam);
    }
}

int WINAPI wWinMain(HINSTANCE instance, HINSTANCE previous, PWSTR command, int show) {
    (void)previous;
    (void)command;
    WNDCLASSW window = {0};
    window.lpfnWndProc = wnd_proc;
    window.hInstance = instance;
    window.lpszClassName = L"CerberusProbe2D";
    window.hCursor = LoadCursor(NULL, IDC_ARROW);
    window.hbrBackground = (HBRUSH)(COLOR_WINDOW + 1);
    RegisterClassW(&window);
    HWND hwnd = CreateWindowExW(0, window.lpszClassName, L"Cerberus 2D probe",
        WS_OVERLAPPEDWINDOW | WS_VISIBLE, CW_USEDEFAULT, CW_USEDEFAULT, 480, 320,
        NULL, NULL, instance, NULL);
    ShowWindow(hwnd, show);
    SetTimer(hwnd, 1, 50, NULL);
    MSG message;
    while (GetMessageW(&message, NULL, 0, 0)) {
        TranslateMessage(&message);
        DispatchMessageW(&message);
    }
    return 0;
}
