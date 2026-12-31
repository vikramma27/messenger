/* The door from Kotlin (app.relay.ai.TinyEars) to tinyASR. One recognition at a time, on one thread. */
#include "tinyasr.h"
#include "tinylid.h"
#include <jni.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#define J(name) JNIEXPORT JNICALL Java_app_relay_ai_TinyEars_##name

static jbyteArray bytes(JNIEnv *e, const char *s) { /* as bytes: NewStringUTF wants another kind of UTF-8 */
    if (!s) return NULL;
    jsize n = 0; while (s[n]) n++;
    jbyteArray b = (*e)->NewByteArray(e, n);
    if (b) (*e)->SetByteArrayRegion(e, b, 0, n, (const jbyte *) s);
    return b;
}
jlong J(load)(JNIEnv *e, jobject o, jstring asr, jstring vad) {
    (void) o; char err[300] = "";
    const char *a = (*e)->GetStringUTFChars(e, asr, NULL), *v = (*e)->GetStringUTFChars(e, vad, NULL);
    tinyasr_models *m = a && v ? tinyasr_load_file(a, v, err, sizeof err) : NULL;
    if (a) (*e)->ReleaseStringUTFChars(e, asr, a);
    if (v) (*e)->ReleaseStringUTFChars(e, vad, v);
    return (jlong) (intptr_t) m;
}
jlong J(begin)(JNIEnv *e, jobject o, jlong m, jstring lang) {
    (void) o; char err[300] = "";
    const char *l = (*e)->GetStringUTFChars(e, lang, NULL);
    tinyasr_session *s = l ? tinyasr_session_new((const tinyasr_models *) (intptr_t) m, l, NULL, 0, 0, err, sizeof err) : NULL;
    if (l) (*e)->ReleaseStringUTFChars(e, lang, l);
    return (jlong) (intptr_t) s;
}
jbyteArray J(push)(JNIEnv *e, jobject o, jlong s, jfloatArray pcm, jint n) {
    (void) o;
    if (n < 0 || n > (*e)->GetArrayLength(e, pcm)) return NULL;
    jfloat *f = (*e)->GetFloatArrayElements(e, pcm, NULL);
    if (!f) return NULL;
    const char *x = tinyasr_session_push((tinyasr_session *) (intptr_t) s, f, (size_t) n);
    (*e)->ReleaseFloatArrayElements(e, pcm, f, JNI_ABORT);
    return bytes(e, x);
}
jbyteArray J(finish)(JNIEnv *e, jobject o, jlong s) { (void) o; return bytes(e, tinyasr_session_finish((tinyasr_session *) (intptr_t) s)); }
void J(end)(JNIEnv *e, jobject o, jlong s) { (void) e; (void) o; tinyasr_session_free((tinyasr_session *) (intptr_t) s); }
void J(free)(JNIEnv *e, jobject o, jlong m) { (void) e; (void) o; tinyasr_free((tinyasr_models *) (intptr_t) m); }

/* A recording from its beginning to its end: every stretch is heard with what comes after it, which makes fewer mistakes than live. It keeps a small window, however long it is. */
jlong J(open)(JNIEnv *e, jobject o, jlong m, jstring lang) {
    (void) o; char err[300] = "";
    const char *l = (*e)->GetStringUTFChars(e, lang, NULL);
    tinyasr_file *f = l ? tinyasr_file_new((const tinyasr_models *) (intptr_t) m, l, 0, err, sizeof err) : NULL;
    if (l) (*e)->ReleaseStringUTFChars(e, lang, l);
    return (jlong) (intptr_t) f;
}
void J(feed)(JNIEnv *e, jobject o, jlong f, jfloatArray pcm, jint n) {
    (void) o;
    if (n < 0 || n > (*e)->GetArrayLength(e, pcm)) return;
    jfloat *x = (*e)->GetFloatArrayElements(e, pcm, NULL);
    if (!x) return;
    tinyasr_file_push((tinyasr_file *) (intptr_t) f, x, (size_t) n);
    (*e)->ReleaseFloatArrayElements(e, pcm, x, JNI_ABORT);
}
void J(last)(JNIEnv *e, jobject o, jlong f) { (void) e; (void) o; tinyasr_file_finish((tinyasr_file *) (intptr_t) f); }
jbyteArray J(next)(JNIEnv *e, jobject o, jlong f) { (void) o; return bytes(e, tinyasr_file_next((tinyasr_file *) (intptr_t) f)); }
void J(shut)(JNIEnv *e, jobject o, jlong f) { (void) e; (void) o; tinyasr_file_free((tinyasr_file *) (intptr_t) f); }

/* Which of two languages is spoken. */
static uint8_t *whole(const char *path, size_t *n) {
    FILE *f = path ? fopen(path, "rb") : NULL; if (!f) return NULL;
    uint8_t *b = NULL; long k = fseek(f, 0, SEEK_END) ? -1 : ftell(f);
    if (k > 0 && k < 64 << 20 && !fseek(f, 0, SEEK_SET) && (b = malloc((size_t) k)) && fread(b, 1, (size_t) k, f) != (size_t) k) { free(b); b = NULL; }
    fclose(f); *n = b ? (size_t) k : 0; return b;
}
jlong J(judge)(JNIEnv *e, jobject o, jstring lid, jstring vad) {
    (void) o; size_t n = 0, k = 0;
    const char *a = (*e)->GetStringUTFChars(e, lid, NULL), *v = (*e)->GetStringUTFChars(e, vad, NULL);
    uint8_t *x = whole(a, &n), *y = whole(v, &k);
    if (a) (*e)->ReleaseStringUTFChars(e, lid, a);
    if (v) (*e)->ReleaseStringUTFChars(e, vad, v);
    TinylidModel *m = x && y ? tinylid_load(x, n) : NULL;
    if (m && tinylid_set_vad(m, y, k)) { tinylid_free(m); m = NULL; }
    free(x); free(y); return (jlong) (intptr_t) m;
}
/* How likely the first of "a,b" is, 0 to 1; -1: nobody speaks. */
jfloat J(which)(JNIEnv *e, jobject o, jlong m, jfloatArray pcm, jint n, jstring langs) {
    (void) o; char got[32] = ""; float p = 0; int32_t ok = -1;
    if (n <= 0 || n > (*e)->GetArrayLength(e, pcm)) return -1;
    const char *l = (*e)->GetStringUTFChars(e, langs, NULL); jfloat *x = l ? (*e)->GetFloatArrayElements(e, pcm, NULL) : NULL;
    if (x) { ok = tinylid_detect((const TinylidModel *) (intptr_t) m, x, (size_t) n, l, got, sizeof got, &p); (*e)->ReleaseFloatArrayElements(e, pcm, x, JNI_ABORT); }
    size_t k = strlen(got); int first = l && k && !strncmp(l, got, k) && l[k] == ',';
    if (l) (*e)->ReleaseStringUTFChars(e, langs, l);
    return ok == 1 ? (first ? p : 1 - p) : -1;
}
void J(dismiss)(JNIEnv *e, jobject o, jlong m) { (void) e; (void) o; tinylid_free((TinylidModel *) (intptr_t) m); }
