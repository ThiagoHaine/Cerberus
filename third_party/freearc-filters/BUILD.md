# Decodificadores dispack070 e delta

Fontes do FreeArc (Bulat Ziganshin), no formato usado pelos volumes `dispack070` e `delta`. Os executáveis em `GameNative/app/src/main/assets/freearc/` foram gerados a partir desta árvore e validados no Thor com Proton 9 x86_64 e Box64.

O programa é GPL-2.0 e roda como processo separado. Não entra no código nativo do APK.

Compilador usado: llvm-mingw UCRT x86_64 (`g++` 2026-11-17).

```
g++ -O2 -c src/DisPack/DisPack.cpp -o dispack.o
g++ -O2 -DFREEARC_DECOMPRESS_ONLY -DDELTA_LIBRARY -c src/Delta/Delta.cpp -o delta.o
g++ -O2 -static -static-libgcc -static-libstdc++ -std=c++17 src/dispack_main.cpp dispack.o -o dispack070.exe
g++ -O2 -static -static-libgcc -static-libstdc++ -std=c++17 src/delta_main.cpp delta.o -o delta.exe
```

Os comandos partem deste diretório. Cada programa lê `entrada saida` e devolve 0 quando o bloco fecha.

`DisPack.hpp` não inclui o `Common.h` do FreeArc. Os acessos little-endian ficam no próprio cabeçalho, para o filtro compilar sem o restante da árvore. `Delta.cpp` inclui `delta_stub.h` no lugar de `Compression.h` e é compilado só com o caminho de descompressão.
