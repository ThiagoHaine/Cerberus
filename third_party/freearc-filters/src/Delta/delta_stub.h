#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <stdio.h>

typedef unsigned char byte, BYTE, uint8;
typedef uint16_t uint16;
typedef uint32_t uint32;
typedef int32_t int32;
typedef uint64_t uint64;
typedef uint64_t MemSize;
typedef unsigned int uint;

#define kb (1024u)
#define mb (1024u * kb)
#define mymax(a, b) ((a) > (b) ? (a) : (b))
#define iterate_var(i, num) for (int i = 0; i < (num); i++)
#define zeroArray(arr) (memset(arr, 0, sizeof(arr)))
#define stat(x) ((void)0)
static int verbose = 0;

#define FREEARC_OK 0
#define FREEARC_ERRCODE_READ (-6)
#define FREEARC_ERRCODE_NOT_IMPLEMENTED (-8)

typedef int CALLBACK_FUNC(const char *what, void *data, int size, void *auxdata);

#define READ(buf, size)                                                    \
{                                                                          \
    int localSize = (int)(size);                                           \
    int localErrCode;                                                      \
    if (localSize && (localErrCode = callback("read", (buf), localSize, auxdata)) != localSize) { \
        errcode = localErrCode < 0 ? localErrCode : FREEARC_ERRCODE_READ;  \
        goto finished;                                                     \
    }                                                                      \
}

#define WRITE(buf, size)                                                   \
{                                                                          \
    int localSize = (int)(size);                                           \
    int localErrCode;                                                      \
    if (localSize && (localErrCode = callback("write", (buf), localSize, auxdata)) < 0) { \
        errcode = localErrCode;                                            \
        goto finished;                                                     \
    }                                                                      \
}

#define READ_LEN_OR_EOF(len, buf, size)                                    \
{                                                                          \
    int localErrCode;                                                      \
    if ((localErrCode = (len) = callback("read", (buf), (size), auxdata)) <= 0) { \
        errcode = localErrCode;                                            \
        goto finished;                                                     \
    }                                                                      \
}

#define READ4(var)                                                         \
{                                                                          \
    unsigned char localHeader[4];                                          \
    READ(localHeader, 4);                                                  \
    (var) = (int)(localHeader[0] | (localHeader[1] << 8) | (localHeader[2] << 16) | (localHeader[3] << 24)); \
}

#define READ4_OR_EOF(var)                                                  \
{                                                                          \
    int localHeaderSize;                                                   \
    unsigned char localHeader[4];                                          \
    READ_LEN_OR_EOF(localHeaderSize, localHeader, 4);                      \
    if (localHeaderSize != 4) { errcode = FREEARC_ERRCODE_READ; goto finished; } \
    (var) = (int)(localHeader[0] | (localHeader[1] << 8) | (localHeader[2] << 16) | (localHeader[3] << 24)); \
}
