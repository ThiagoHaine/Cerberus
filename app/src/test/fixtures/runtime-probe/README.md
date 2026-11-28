# Sonda de runtime

Programa Windows x86-64 de janela, escrito para este projeto, sem código de terceiros.

Compilação com w64devkit 2.11.0 (MinGW-w64, gcc):

```
gcc -mwindows -O2 -municode -o CerberusProbe.exe probe.c
```

A janela mostra "Cerberus runtime probe", conta cliques do mouse, mostra a tecla pressionada e encerra com Esc ou pelo botão fechar.

Jogos de código aberto que podem servir a um teste mais longo, quando houver espaço e rede para o Wine: OpenTTD (GPL-2.0) e SuperTux (GPL-3.0). Eles não substituem esta sonda e não são baixados automaticamente.
