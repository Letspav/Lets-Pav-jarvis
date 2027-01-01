#include <jni.h>
#include <android/log.h>

#include <algorithm>
#include <mutex>
#include <string>
#include <unistd.h>

#include "llama.h"

namespace {
constexpr char LOG_TAG[] = "JarvisLlama";
constexpr uint32_t CONTEXT_LIMIT = 2048;
constexpr uint32_t BATCH_LIMIT = 64;
constexpr int THREAD_LIMIT = 2;

std::mutex runtime_mutex;
llama_model * model = nullptr;
llama_context * context = nullptr;
bool backend_initialized = false;

void log_info(const char * message) {
    __android_log_print(ANDROID_LOG_INFO, LOG_TAG, "%s", message);
}

void release_locked() {
    if (context != nullptr) {
        llama_free(context);
        context = nullptr;
    }
    if (model != nullptr) {
        llama_model_free(model);
        model = nullptr;
    }
    if (backend_initialized) {
        llama_backend_free();
        backend_initialized = false;
    }
}
} // namespace

extern "C"
JNIEXPORT jstring JNICALL
Java_ru_letspav_jarvis_LlamaNative_nativeSystemInfo(JNIEnv * env, jobject) {
    return env->NewStringUTF(llama_print_system_info());
}

extern "C"
JNIEXPORT jint JNICALL
Java_ru_letspav_jarvis_LlamaNative_nativeLoadModel(JNIEnv * env, jobject, jstring model_path) {
    if (model_path == nullptr) return 1;

    const char * path = env->GetStringUTFChars(model_path, nullptr);
    if (path == nullptr) return 1;
    const std::string path_copy(path);
    env->ReleaseStringUTFChars(model_path, path);

    std::lock_guard<std::mutex> lock(runtime_mutex);
    release_locked();

    llama_backend_init();
    backend_initialized = true;

    llama_model_params model_params = llama_model_default_params();
    model = llama_model_load_from_file(path_copy.c_str(), model_params);
    if (model == nullptr) {
        log_info("Model load failed.");
        release_locked();
        return 2;
    }

    llama_context_params context_params = llama_context_default_params();
    const uint32_t trained_context = llama_model_n_ctx_train(model);
    context_params.n_ctx = std::min(CONTEXT_LIMIT, trained_context);
    context_params.n_batch = BATCH_LIMIT;
    context_params.n_ubatch = BATCH_LIMIT;
    context_params.n_threads = THREAD_LIMIT;
    context_params.n_threads_batch = THREAD_LIMIT;

    context = llama_init_from_model(model, context_params);
    if (context == nullptr) {
        log_info("Context initialization failed.");
        release_locked();
        return 3;
    }

    log_info("Model and low-memory context loaded.");
    return 0;
}

extern "C"
JNIEXPORT void JNICALL
Java_ru_letspav_jarvis_LlamaNative_nativeUnloadModel(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> lock(runtime_mutex);
    release_locked();
}
