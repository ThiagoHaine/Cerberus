#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <vector>

typedef uint8_t sU8;
typedef uint32_t sU32;
typedef int sInt;
typedef bool sBool;
sBool DisUnFilter(sU8 *source, sU32 sourceSize, sU8 *dest, sU32 destSize, sU32 memory);

static const unsigned TAG_DATA = 0xC71B3AE1u;
static bool is_tag(unsigned x) { return (x ^ TAG_DATA) < 0x10u; }
static const unsigned TAG_EXE = TAG_DATA + 1;

static uint32_t read32(FILE *in, bool *eof) {
    unsigned char b[4];
    size_t n = fread(b, 1, 4, in);
    if (n == 0) { *eof = true; return 0; }
    if (n != 4) { fprintf(stderr, "short read\n"); exit(2); }
    return (uint32_t)b[0] | ((uint32_t)b[1] << 8) | ((uint32_t)b[2] << 16) | ((uint32_t)b[3] << 24);
}

int main(int argc, char **argv) {
    if (argc != 3) {
        fprintf(stderr, "usage: dispack070 input output\n");
        return 2;
    }
    FILE *in = fopen(argv[1], "rb");
    FILE *out = fopen(argv[2], "wb");
    if (!in || !out) { fprintf(stderr, "open failed\n"); return 2; }
    bool eof = false;
    uint32_t chunk = read32(in, &eof);
    if (eof) { fprintf(stderr, "empty\n"); return 2; }
    const uint32_t block = chunk < (64u << 20) ? (64u << 20) : chunk;
    std::vector<unsigned char> src(block + block / 4 + 1024), dst(block + 2);
    uint32_t base = 1u << 30;
    for (;;) {
        uint32_t tag = read32(in, &eof);
        if (eof) break;
        if (!is_tag(tag) || tag == TAG_DATA) {
            uint32_t len;
            int done = 0;
            if (tag == TAG_DATA) {
                len = read32(in, &eof);
            } else {
                done = 4;
                len = chunk;
                src[0] = (unsigned char)tag;
                src[1] = (unsigned char)(tag >> 8);
                src[2] = (unsigned char)(tag >> 16);
                src[3] = (unsigned char)(tag >> 24);
            }
            if (len > src.size()) { fprintf(stderr, "len %u\n", len); return 3; }
            if (fread(src.data() + done, 1, len - done, in) != len - done) {
                fprintf(stderr, "data short\n"); return 3;
            }
            if (fwrite(src.data(), 1, len, out) != len) return 4;
            base += len;
        } else if (tag == TAG_EXE) {
            uint32_t outSize = read32(in, &eof);
            uint32_t inSize = read32(in, &eof);
            if (outSize > block || inSize > src.size()) {
                fprintf(stderr, "block out=%u in=%u chunk=%u\n", outSize, inSize, chunk);
                return 3;
            }
            if (fread(src.data(), 1, inSize, in) != inSize) { fprintf(stderr, "exe short\n"); return 3; }
            if (!DisUnFilter(src.data(), inSize, dst.data(), outSize, base)) {
                fprintf(stderr, "DisUnFilter failed at %u\n", base);
                return 3;
            }
            if (fwrite(dst.data(), 1, outSize, out) != outSize) return 4;
            base += outSize;
        } else {
            fprintf(stderr, "bad tag %08x\n", tag);
            return 3;
        }
    }
    fclose(in);
    fclose(out);
    return 0;
}
