// JNI bridge to whisper.cpp for app.voicejournal.transcribe.Whisper.
// One transcription at a time (the app queues them), so progress and the
// cancel flag are plain globals.
#include <jni.h>
#include <atomic>
#include <string>
#include <android/log.h>
#include "whisper.h"

#define TAG "WhisperJni"

static std::atomic<int> g_progress{0};
static std::atomic<bool> g_abort{false};

static void on_progress(struct whisper_context *, struct whisper_state *, int progress, void *) {
    g_progress.store(progress);
}

static bool should_abort(void *) {
    return g_abort.load();
}

extern "C" JNIEXPORT jlong JNICALL
Java_app_voicejournal_transcribe_Whisper_nativeInit(JNIEnv *env, jobject, jstring path) {
    const char *p = env->GetStringUTFChars(path, nullptr);
    whisper_context_params cp = whisper_context_default_params();
    cp.use_gpu = false;
    whisper_context *ctx = whisper_init_from_file_with_params(p, cp);
    env->ReleaseStringUTFChars(path, p);
    return reinterpret_cast<jlong>(ctx);
}

extern "C" JNIEXPORT void JNICALL
Java_app_voicejournal_transcribe_Whisper_nativeFree(JNIEnv *, jobject, jlong ctx) {
    if (ctx) whisper_free(reinterpret_cast<whisper_context *>(ctx));
}

extern "C" JNIEXPORT jint JNICALL
Java_app_voicejournal_transcribe_Whisper_nativeProgress(JNIEnv *, jobject) {
    return g_progress.load();
}

extern "C" JNIEXPORT void JNICALL
Java_app_voicejournal_transcribe_Whisper_nativeAbort(JNIEnv *, jobject) {
    g_abort.store(true);
}

/**
 * Returns the transcript as UTF-8 bytes (whisper can emit byte sequences that
 * JNI's modified UTF-8 rejects), or null if whisper failed or was stopped.
 */
extern "C" JNIEXPORT jbyteArray JNICALL
Java_app_voicejournal_transcribe_Whisper_nativeTranscribe(
        JNIEnv *env, jobject, jlong handle, jfloatArray samples, jint threads, jstring prompt) {
    auto *ctx = reinterpret_cast<whisper_context *>(handle);
    if (!ctx) return nullptr;
    g_progress.store(0);
    g_abort.store(false);

    whisper_full_params wp = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    wp.n_threads = threads;
    wp.language = "en";
    wp.translate = false;
    wp.print_progress = false;
    wp.print_realtime = false;
    wp.print_special = false;
    wp.print_timestamps = false;
    wp.suppress_blank = true;
    wp.progress_callback = on_progress;
    wp.abort_callback = should_abort;

    const char *pr = prompt ? env->GetStringUTFChars(prompt, nullptr) : nullptr;
    if (pr && pr[0]) wp.initial_prompt = pr;

    jsize n = env->GetArrayLength(samples);
    jfloat *pcm = env->GetFloatArrayElements(samples, nullptr);
    int rc = whisper_full(ctx, wp, pcm, n);
    env->ReleaseFloatArrayElements(samples, pcm, JNI_ABORT);
    if (pr) env->ReleaseStringUTFChars(prompt, pr);

    if (rc != 0 || g_abort.load()) {
        __android_log_print(ANDROID_LOG_WARN, TAG, "whisper_full failed or stopped: %d", rc);
        return nullptr;
    }
    std::string out;
    int segs = whisper_full_n_segments(ctx);
    for (int i = 0; i < segs; i++) {
        const char *t = whisper_full_get_segment_text(ctx, i);
        if (t) out += t;
    }
    g_progress.store(100);
    jbyteArray bytes = env->NewByteArray((jsize) out.size());
    env->SetByteArrayRegion(bytes, 0, (jsize) out.size(), reinterpret_cast<const jbyte *>(out.data()));
    return bytes;
}
