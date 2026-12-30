#include "tinyasr.h"
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
/* live MODEL VAD LANG FILE.f32...: spoken into the running recognition as from a microphone, 100 ms at a time; every answer that says something */
int main(int n, char **a) {
    char err[300] = ""; tinyasr_models *m = tinyasr_load_file(a[1], a[2], err, sizeof err); if (!m) { printf("NOT LOADED %s\n", err); return 1; }
    printf("chunk %u ms\n", tinyasr_chunk_ms(m));
    for (int i = 4; i < n; i++) {
        FILE *f = fopen(a[i], "rb"); static float pcm[16000 * 62]; memset(pcm, 0, sizeof pcm); size_t k = fread(pcm, 4, 16000 * 60, f) + 16000 * 2; fclose(f);
        tinyasr_session *s = tinyasr_session_new(m, a[3], NULL, 0, 0, err, sizeof err); if (!s) { printf("NO SESSION %s\n", err); return 1; }
        clock_t t = clock(); printf("== %s\n", a[i]);
        for (size_t p = 0; p + 1600 <= k; p += 1600) { const char *x = tinyasr_session_push(s, pcm + p, 1600); if (x && strcmp(x, "[]")) printf("%.1f %s\n", (p + 1600) / 16000.0, x); }
        const char *x = tinyasr_session_finish(s); printf("END %s | %.0f ms of %.0f\n", x ? x : "-", (clock() - t) * 1000.0 / CLOCKS_PER_SEC, k / 16.0); tinyasr_session_free(s);
    }
    tinyasr_free(m); return 0;
}
