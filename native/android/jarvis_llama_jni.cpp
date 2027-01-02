#include <jni.h>
#include <android/log.h>

#include <algorithm>
#include <mutex>
#include <string>
#include <vector>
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

extern "C"
JNIEXPORT jstring JNICALL
Java_ru_letspav_jarvis_LlamaNative_nativeGenerate(
        JNIEnv * env, jobject, jstring prompt, jint max_tokens) {
    if (prompt == nullptr) return env->NewStringUTF("");

    const char * chars = env->GetStringUTFChars(prompt, nullptr);
    if (chars == nullptr) return env->NewStringUTF("");
    const std::string input(chars);
    env->ReleaseStringUTFChars(prompt, chars);

    std::lock_guard<std::mutex> lock(runtime_mutex);
    if (model == nullptr || context == nullptr) return env->NewStringUTF("");

    const llama_vocab * vocab = llama_model_get_vocab(model);
    const int32_t ctx_limit = static_cast<int32_t>(llama_n_ctx(context));
    if (input.empty() || ctx_limit <= 0) return env->NewStringUTF("");

    std::vector<llama_token> tokens(input.size() + 16);
    int32_t token_count = llama_tokenize(
            vocab, input.c_str(), static_cast<int32_t>(input.size()),
            tokens.data(), static_cast<int32_t>(tokens.size()), true, false);
    if (token_count < 0) {
        tokens.resize(static_cast<size_t>(-token_count));
        token_count = llama_tokenize(
                vocab, input.c_str(), static_cast<int32_t>(input.size()),
                tokens.data(), static_cast<int32_t>(tokens.size()), true, false);
    }
    if (token_count <= 0 || token_count >= ctx_limit - 1) return env->NewStringUTF("");
    tokens.resize(static_cast<size_t>(token_count));

    llama_memory_clear(llama_get_memory(context), true);
    for (size_t offset = 0; offset < tokens.size(); offset += BATCH_LIMIT) {
        const size_t count = std::min(static_cast<size_t>(BATCH_LIMIT), tokens.size() - offset);
        llama_batch batch = llama_batch_get_one(tokens.data() + offset, static_cast<int32_t>(count));
        if (llama_decode(context, batch) != 0) {
            llama_memory_clear(llama_get_memory(context), true);
            return env->NewStringUTF("");
        }
    }

    llama_sampler * sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
    if (sampler == nullptr) {
        llama_memory_clear(llama_get_memory(context), true);
        return env->NewStringUTF("");
    }
    llama_sampler_chain_add(sampler, llama_sampler_init_greedy());

    std::string output;
    const int32_t generation_limit = std::max(1, std::min(static_cast<int32_t>(max_tokens), 256));
    const llama_token eos = llama_vocab_eos(vocab);
    const llama_token eot = llama_vocab_eot(vocab);
    char piece[256];

    for (int32_t i = 0; i < generation_limit && token_count + i < ctx_limit; ++i) {
        const llama_token token = llama_sampler_sample(sampler, context, -1);
        if (token == eos || token == eot) break;

        int32_t piece_size = llama_token_to_piece(vocab, token, piece,
                static_cast<int32_t>(sizeof(piece)), 0, true);
        if (piece_size < 0) {
            std::vector<char> larger(static_cast<size_t>(-piece_size));
            piece_size = llama_token_to_piece(vocab, token, larger.data(),
                    static_cast<int32_t>(larger.size()), 0, true);
            if (piece_size > 0) output.append(larger.data(), static_cast<size_t>(piece_size));
        } else if (piece_size > 0) {
            output.append(piece, static_cast<size_t>(piece_size));
        }

        llama_batch batch = llama_batch_get_one(const_cast<llama_token *>(&token), 1);
        if (llama_decode(context, batch) != 0) break;
    }

    llama_sampler_free(sampler);
    llama_memory_clear(llama_get_memory(context), true);
    return env->NewStringUTF(output.c_str());
}
