#include <stdio.h>
#include <stdint.h>

typedef uint64_t MemSize;
int delta_decompress(MemSize BlockSize, int ExtendedTables, int (*callback)(const char *, void *, int, void *), void *auxdata);

struct Io {
    FILE *in;
    FILE *out;
};

static int callback(const char *what, void *buf, int size, void *aux) {
    Io *io = (Io *)aux;
    if (what[0] == 'r') {
        return (int)fread(buf, 1, size, io->in);
    }
    if (what[0] == 'w') {
        if (fwrite(buf, 1, size, io->out) != (size_t)size) return -11;
        return size;
    }
    return 0;
}

int main(int argc, char **argv) {
    if (argc != 3) {
        fprintf(stderr, "usage: delta input output\n");
        return 2;
    }
    Io io;
    io.in = fopen(argv[1], "rb");
    io.out = fopen(argv[2], "wb");
    if (!io.in || !io.out) return 2;
    int rc = delta_decompress(8u * 1024u * 1024u, 0, callback, &io);
    fclose(io.in);
    fclose(io.out);
    if (rc != 0) fprintf(stderr, "delta_decompress %d\n", rc);
    return rc == 0 ? 0 : 3;
}
