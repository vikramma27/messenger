/* The door from Kotlin (app.relay.ai.TinyEars) to tinyASR. One recognition at a time, on one thread. */
#include "tinyasr.h"
#include <jni.h>
#include <stdlib.h>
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
