#include "tinyasr.h"
#include <stdio.h>
#include <stdlib.h>
#include <time.h>
/* hear MODEL VAD LANG FILE.f32...: what is understood in each, one line each */
static double now(void) { struct timespec t; clock_gettime(CLOCK_MONOTONIC, &t); return t.tv_sec * 1000.0 + t.tv_nsec / 1e6; }
int main(int n, char **a) {
    char err[300] = ""; double t = now();
    tinyasr_models *m = tinyasr_load_file(a[1], a[2], err, sizeof err);
    if (!m) { printf("NOT LOADED %s\n", err); return 1; }
    printf("loaded in %.0f ms, languages:", now() - t); for (uint32_t i = 0; i < tinyasr_lang_count(m); i++) printf(" %s", tinyasr_lang(m, i)); puts("");
    for (int i = 4; i < n; i++) {
        FILE *f = fopen(a[i], "rb"); static float pcm[16000 * 60]; size_t k = fread(pcm, 4, 16000 * 60, f); fclose(f); t = now();
        tinyasr_file *x = tinyasr_file_new(m, a[3], 4, err, sizeof err); if (!x) { printf("NO FILE %s\n", err); return 1; }
        tinyasr_file_push(x, pcm, k); tinyasr_file_finish(x); printf("%s | %.0f ms |", a[i], now() - t);
        for (const char *s; (s = tinyasr_file_next(x));) printf(" %s", s); puts(""); tinyasr_file_free(x);
    }
    tinyasr_free(m); return 0;
}
