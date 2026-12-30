#include <jni.h>
#include <string.h>
#include "tinyasr.h"

// Copy each JSON piece before TinyASR reuses its UTF-8 buffer. A null callback
// between chunks is a cancellation point, even when the recording is silent.
static int drain(JNIEnv *env, tinyasr_file *file, jobject sink, jmethodID accept) {
    const char *json;
    while ((json = tinyasr_file_next(file)) != NULL) {
        jsize size = (jsize)strlen(json);
        jbyteArray bytes = (*env)->NewByteArray(env, size);
        if (!bytes) return 0;
        (*env)->SetByteArrayRegion(env, bytes, 0, size, (const jbyte *)json);
        if (!(*env)->ExceptionCheck(env))
            (*env)->CallVoidMethod(env, sink, accept, bytes);
        (*env)->DeleteLocalRef(env, bytes);
        if ((*env)->ExceptionCheck(env)) return 0;
    }
    return 1;
}

JNIEXPORT jboolean JNICALL Java_dev_nksv_omp_TinyAsrNative_decode(
        JNIEnv *env, jobject self, jstring model, jstring vad, jstring language,
        jshortArray samples, jobject sink) {
    (void)self;
    jclass consumer = (*env)->GetObjectClass(env, sink);
    if (!consumer) return JNI_FALSE;
    jmethodID accept = (*env)->GetMethodID(env, consumer, "accept", "(Ljava/lang/Object;)V");
    if (!accept) return JNI_FALSE;
    const char *path = (*env)->GetStringUTFChars(env, model, NULL);
    if (!path) return JNI_FALSE;
    const char *vad_path = (*env)->GetStringUTFChars(env, vad, NULL);
    tinyasr_models *models = NULL;
    if (vad_path) {
        models = tinyasr_load_file(path, vad_path, NULL, 0);
        (*env)->ReleaseStringUTFChars(env, vad, vad_path);
    }
    (*env)->ReleaseStringUTFChars(env, model, path);
    if (!models) return JNI_FALSE;

    jboolean ok = JNI_FALSE;
    tinyasr_file *file = NULL;
    tinyasr_set_threads(models, 2);
    const char *lang = (*env)->GetStringUTFChars(env, language, NULL);
    if (!lang) goto done;
    file = tinyasr_file_new(models, lang, 4, NULL, 0);
    (*env)->ReleaseStringUTFChars(env, language, lang);
    if (!file) goto done;

    const jsize size = (*env)->GetArrayLength(env, samples);
    for (jsize i = 0; i < size;) {
        jshort chunk[2048];
        float pcm[2048];
        const jsize n = size - i < 2048 ? size - i : 2048;
        (*env)->CallVoidMethod(env, sink, accept, NULL);
        if ((*env)->ExceptionCheck(env)) goto done;
        (*env)->GetShortArrayRegion(env, samples, i, n, chunk);
        if ((*env)->ExceptionCheck(env)) goto done;
        for (jsize j = 0; j < n; ++j) pcm[j] = chunk[j] / 32768.0f;
        tinyasr_file_push(file, pcm, (size_t)n);
        if (!drain(env, file, sink, accept)) goto done;
        i += n;
    }
    tinyasr_file_finish(file);
    ok = drain(env, file, sink, accept) ? JNI_TRUE : JNI_FALSE;
done:
    tinyasr_file_free(file);
    tinyasr_free(models);
    return ok;
}
