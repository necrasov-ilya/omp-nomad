#include <jni.h>
#include <string.h>
#include "tinyasr.h"

// One coroutine owns the models and the optional preview session. It frees the
// session before starting the file pass, then the models, including on cancel.
JNIEXPORT jlong JNICALL Java_dev_nksv_omp_TinyAsrNative_load(
        JNIEnv *env, jobject self, jstring model, jstring vad) {
    (void)self;
    const char *path = (*env)->GetStringUTFChars(env, model, NULL);
    if (!path) return 0;
    const char *vad_path = (*env)->GetStringUTFChars(env, vad, NULL);
    tinyasr_models *models = NULL;
    if (vad_path) {
        models = tinyasr_load_file(path, vad_path, NULL, 0);
        (*env)->ReleaseStringUTFChars(env, vad, vad_path);
    }
    (*env)->ReleaseStringUTFChars(env, model, path);
    if (models) tinyasr_set_threads(models, 2);
    return (jlong)(intptr_t)models;
}

JNIEXPORT void JNICALL Java_dev_nksv_omp_TinyAsrNative_free(JNIEnv *env, jobject self, jlong models) {
    (void)env;
    (void)self;
    tinyasr_free((tinyasr_models *)(intptr_t)models);
}

JNIEXPORT jlong JNICALL Java_dev_nksv_omp_TinyAsrNative_start(
        JNIEnv *env, jobject self, jlong models, jstring language) {
    (void)self;
    const char *lang = (*env)->GetStringUTFChars(env, language, NULL);
    if (!lang) return 0;
    // Greedy, adaptive low-CPU preview. The final pass still uses beam 4.
    tinyasr_session *session = tinyasr_session_new((tinyasr_models *)(intptr_t)models,
                                                  lang, NULL, 1, 1, NULL, 0);
    (*env)->ReleaseStringUTFChars(env, language, lang);
    return (jlong)(intptr_t)session;
}

JNIEXPORT void JNICALL Java_dev_nksv_omp_TinyAsrNative_stop(JNIEnv *env, jobject self, jlong session) {
    (void)env;
    (void)self;
    tinyasr_session_free((tinyasr_session *)(intptr_t)session);
}

// Copy before the next TinyASR call reuses its UTF-8 buffer.
static jbyteArray copy_json(JNIEnv *env, const char *json) {
    jsize size = (jsize)strlen(json);
    jbyteArray bytes = (*env)->NewByteArray(env, size);
    if (bytes) (*env)->SetByteArrayRegion(env, bytes, 0, size, (const jbyte *)json);
    return bytes;
}

#define CHUNK 2048
static int read_pcm(JNIEnv *env, jshortArray samples, jsize offset, jsize n, float *pcm) {
    jshort chunk[CHUNK];
    if (n <= 0 || n > CHUNK) return 0;
    (*env)->GetShortArrayRegion(env, samples, offset, n, chunk);
    if ((*env)->ExceptionCheck(env)) return 0;
    for (jsize j = 0; j < n; ++j) pcm[j] = chunk[j] / 32768.0f;
    return 1;
}

JNIEXPORT jbyteArray JNICALL Java_dev_nksv_omp_TinyAsrNative_push(
        JNIEnv *env, jobject self, jlong session, jshortArray samples, jint offset, jint n) {
    (void)self;
    float pcm[CHUNK];
    if (!read_pcm(env, samples, offset, n, pcm)) return NULL;
    const char *events = tinyasr_session_push((tinyasr_session *)(intptr_t)session, pcm, (size_t)n);
    return events && strcmp(events, "[]") != 0 ? copy_json(env, events) : NULL;
}

static int drain(JNIEnv *env, tinyasr_file *file, jobject sink, jmethodID accept) {
    const char *json;
    while ((json = tinyasr_file_next(file)) != NULL) {
        jbyteArray bytes = copy_json(env, json);
        if (!bytes) return 0;
        if (!(*env)->ExceptionCheck(env))
            (*env)->CallVoidMethod(env, sink, accept, bytes);
        (*env)->DeleteLocalRef(env, bytes);
        if ((*env)->ExceptionCheck(env)) return 0;
    }
    return 1;
}

JNIEXPORT jboolean JNICALL Java_dev_nksv_omp_TinyAsrNative_decode(
        JNIEnv *env, jobject self, jlong models, jstring language, jshortArray samples,
        jint size, jobject sink) {
    (void)self;
    if (size < 0 || size > (*env)->GetArrayLength(env, samples)) return JNI_FALSE;
    jclass consumer = (*env)->GetObjectClass(env, sink);
    if (!consumer) return JNI_FALSE;
    jmethodID accept = (*env)->GetMethodID(env, consumer, "accept", "(Ljava/lang/Object;)V");
    if (!accept) return JNI_FALSE;
    const char *lang = (*env)->GetStringUTFChars(env, language, NULL);
    if (!lang) return JNI_FALSE;
    tinyasr_file *file = tinyasr_file_new((tinyasr_models *)(intptr_t)models, lang, 4, NULL, 0);
    (*env)->ReleaseStringUTFChars(env, language, lang);
    if (!file) return JNI_FALSE;
    jboolean ok = JNI_FALSE;
    for (jsize i = 0; i < size;) {
        float pcm[CHUNK];
        const jsize n = size - i < CHUNK ? size - i : CHUNK;
        // A null callback is a cancellation point even for silent audio.
        (*env)->CallVoidMethod(env, sink, accept, NULL);
        if ((*env)->ExceptionCheck(env) || !read_pcm(env, samples, i, n, pcm)) goto done;
        tinyasr_file_push(file, pcm, (size_t)n);
        if (!drain(env, file, sink, accept)) goto done;
        i += n;
    }
    tinyasr_file_finish(file);
    ok = drain(env, file, sink, accept) ? JNI_TRUE : JNI_FALSE;
done:
    tinyasr_file_free(file);
    return ok;
}
