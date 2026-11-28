/*
 * Cerberus 3D probe. One colored triangle through OpenGL.
 * Build: gcc -mwindows -O2 -municode -o CerberusProbe3D.exe probe3d.c -lopengl32 -lgdi32 -luser32
 */
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <GL/gl.h>

static HGLRC context;

static void draw(void) {
    glClearColor(0.06f, 0.07f, 0.08f, 1.f);
    glClear(GL_COLOR_BUFFER_BIT);
    glBegin(GL_TRIANGLES);
    glColor3f(0.55f, 0.36f, 0.96f);
    glVertex2f(0.f, 0.6f);
    glColor3f(0.95f, 0.96f, 0.97f);
    glVertex2f(-0.6f, -0.5f);
    glVertex2f(0.6f, -0.5f);
    glEnd();
}

static LRESULT CALLBACK wnd_proc(HWND hwnd, UINT msg, WPARAM wparam, LPARAM lparam) {
    switch (msg) {
    case WM_KEYDOWN:
        if (wparam == VK_ESCAPE) DestroyWindow(hwnd);
        return 0;
    case WM_PAINT: {
        PAINTSTRUCT ps;
        HDC hdc = BeginPaint(hwnd, &ps);
        wglMakeCurrent(hdc, context);
        draw();
        SwapBuffers(hdc);
        EndPaint(hwnd, &ps);
        return 0;
    }
    case WM_DESTROY:
        wglMakeCurrent(NULL, NULL);
        wglDeleteContext(context);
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
    window.lpszClassName = L"CerberusProbe3D";
    window.hCursor = LoadCursor(NULL, IDC_ARROW);
    RegisterClassW(&window);
    HWND hwnd = CreateWindowExW(0, window.lpszClassName, L"Cerberus 3D probe",
        WS_OVERLAPPEDWINDOW | WS_VISIBLE, CW_USEDEFAULT, CW_USEDEFAULT, 640, 480,
        NULL, NULL, instance, NULL);
    HDC hdc = GetDC(hwnd);
    PIXELFORMATDESCRIPTOR format = {sizeof(format), 1, PFD_DRAW_TO_WINDOW | PFD_SUPPORT_OPENGL | PFD_DOUBLEBUFFER,
        PFD_TYPE_RGBA, 24};
    int chosen = ChoosePixelFormat(hdc, &format);
    SetPixelFormat(hdc, chosen, &format);
    context = wglCreateContext(hdc);
    wglMakeCurrent(hdc, context);
    ShowWindow(hwnd, show);
    MSG message;
    while (GetMessageW(&message, NULL, 0, 0)) {
        TranslateMessage(&message);
        DispatchMessageW(&message);
    }
    return 0;
}
