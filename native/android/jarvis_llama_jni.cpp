#include <jni.h>
#include <android/log.h>

#include <algorithm>
#include <cstdint>
#include <limits>
#include <new>
#include <mutex>
#include <memory>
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
std::string last_stop_reason = "NOT_RUN";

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

// JNI's GetStringUTFChars/NewStringUTF use Modified UTF-8. llama.cpp expects
// standard UTF-8, so convert explicitly to preserve supplementary characters.
bool java_string_to_utf8(JNIEnv * env, jstring value, std::string & output) {
    const jsize length = env->GetStringLength(value);
    const jchar * chars = env->GetStringChars(value, nullptr);
    if (chars == nullptr) return false;

    try {
    output.clear();
    output.reserve(static_cast<size_t>(length) * 3);
    for (jsize i = 0; i < length; ++i) {
        uint32_t cp = chars[i];
        if (cp >= 0xD800 && cp <= 0xDBFF) {
            if (i + 1 < length && chars[i + 1] >= 0xDC00 && chars[i + 1] <= 0xDFFF) {
                cp = 0x10000 + ((cp - 0xD800) << 10) + (chars[++i] - 0xDC00);
            } else {
                cp = 0xFFFD;
            }
        } else if (cp >= 0xDC00 && cp <= 0xDFFF) {
            cp = 0xFFFD;
        }

        if (cp <= 0x7F) {
            output.push_back(static_cast<char>(cp));
        } else if (cp <= 0x7FF) {
            output.push_back(static_cast<char>(0xC0 | (cp >> 6)));
            output.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        } else if (cp <= 0xFFFF) {
            output.push_back(static_cast<char>(0xE0 | (cp >> 12)));
            output.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
            output.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        } else {
            output.push_back(static_cast<char>(0xF0 | (cp >> 18)));
            output.push_back(static_cast<char>(0x80 | ((cp >> 12) & 0x3F)));
            output.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
            output.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        }
    }
    } catch (...) {
        env->ReleaseStringChars(value, chars);
        throw;
    }
    env->ReleaseStringChars(value, chars);
    return true;
}

jstring utf8_to_java_string(JNIEnv * env, const std::string & input) {
    std::vector<jchar> output;
    output.reserve(input.size());
    const auto * bytes = reinterpret_cast<const unsigned char *>(input.data());
    size_t i = 0;
    while (i < input.size()) {
        uint32_t cp = 0xFFFD;
        const unsigned char first = bytes[i];
        size_t count = 0;
        if (first <= 0x7F) {
            cp = first;
            count = 1;
        } else if (first >= 0xC2 && first <= 0xDF) {
            cp = first & 0x1F;
            count = 2;
        } else if (first >= 0xE0 && first <= 0xEF) {
            cp = first & 0x0F;
            count = 3;
        } else if (first >= 0xF0 && first <= 0xF4) {
            cp = first & 0x07;
            count = 4;
        }

        bool valid = count != 0 && i + count <= input.size();
        if (valid) {
            for (size_t j = 1; j < count; ++j) {
                if ((bytes[i + j] & 0xC0) != 0x80) {
                    valid = false;
                    break;
                }
                cp = (cp << 6) | (bytes[i + j] & 0x3F);
            }
            if ((count == 2 && cp < 0x80) ||
                (count == 3 && cp < 0x800) ||
                (count == 4 && cp < 0x10000) ||
                (cp >= 0xD800 && cp <= 0xDFFF) || cp > 0x10FFFF) {
                valid = false;
            }
        }

        if (!valid) {
            cp = 0xFFFD;
            count = 1;
        }
        i += count;

        if (cp <= 0xFFFF) {
            output.push_back(static_cast<jchar>(cp));
        } else {
            cp -= 0x10000;
            output.push_back(static_cast<jchar>(0xD800 + (cp >> 10)));
            output.push_back(static_cast<jchar>(0xDC00 + (cp & 0x3FF)));
        }
    }
    if (output.empty()) return env->NewStringUTF("");
    return env->NewString(output.data(), static_cast<jsize>(output.size()));
}
} // namespace

extern "C"
JNIEXPORT jstring JNICALL
Java_ru_letspav_jarvis_LlamaNative_nativeLastStopReason(JNIEnv * env, jobject) {
    std::lock_guard<std::mutex> lock(runtime_mutex);
    return utf8_to_java_string(env, last_stop_reason);
}

extern "C"
JNIEXPORT jstring JNICALL
Java_ru_letspav_jarvis_LlamaNative_nativeSystemInfo(JNIEnv * env, jobject) {
    return env->NewStringUTF(llama_print_system_info());
}

extern "C"
JNIEXPORT jint JNICALL
Java_ru_letspav_jarvis_LlamaNative_nativeLoadModel(JNIEnv * env, jobject, jstring model_path) {
    try {
    if (model_path == nullptr) return 1;

    std::string path_copy;
    if (!java_string_to_utf8(env, model_path, path_copy) || path_copy.empty()) return 1;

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
    const int32_t trained_context = llama_model_n_ctx_train(model);
    // Reject malformed/unsupported metadata instead of converting a negative
    // training context to a huge unsigned value and creating an invalid context.
    if (trained_context <= 1) {
        log_info("Model reports an invalid training context size.");
        release_locked();
        return 3;
    }
    context_params.n_ctx = std::min(CONTEXT_LIMIT, static_cast<uint32_t>(trained_context));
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
    } catch (const std::bad_alloc &) {
        std::lock_guard<std::mutex> lock(runtime_mutex);
        release_locked();
        log_info("Model load failed: out of memory.");
        return 4;
    } catch (...) {
        std::lock_guard<std::mutex> lock(runtime_mutex);
        release_locked();
        log_info("Model load failed: unexpected native exception.");
        return 5;
    }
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
        JNIEnv * env, jobject, jstring system_prompt, jstring prompt, jint max_tokens) {
    try {
    if (system_prompt == nullptr || prompt == nullptr || max_tokens <= 0) return env->NewStringUTF("");

    std::string system;
    std::string input;
    if (!java_string_to_utf8(env, system_prompt, system) ||
        !java_string_to_utf8(env, prompt, input) || system.empty() || input.empty() ||
        system.size() > static_cast<size_t>(std::numeric_limits<int32_t>::max()) ||
        input.size() > static_cast<size_t>(std::numeric_limits<int32_t>::max())) {
        return env->NewStringUTF("");
    }

    std::lock_guard<std::mutex> lock(runtime_mutex);
    last_stop_reason = "ERROR";
    if (model == nullptr || context == nullptr) {
        last_stop_reason = "MODEL_NOT_LOADED";
        return env->NewStringUTF("");
    }

    const llama_vocab * vocab = llama_model_get_vocab(model);
    const int32_t ctx_limit = static_cast<int32_t>(llama_n_ctx(context));
    if (ctx_limit <= 1) return env->NewStringUTF("");

    // Use the model's embedded chat template rather than feeding raw user text.
    // If the GGUF has no usable template, fail closed instead of producing
    // malformed or misleading assistant output.
    const char * chat_template = llama_model_chat_template(model, nullptr);
    if (chat_template == nullptr) return env->NewStringUTF("");

    const llama_chat_message messages[] = {
        {"system", system.c_str()},
        {"user", input.c_str()}
    };
    const size_t combined_size = system.size() + input.size();
    if (combined_size > (static_cast<size_t>(std::numeric_limits<int32_t>::max()) - 512) / 2) {
        last_stop_reason = "PROMPT_TOO_LARGE";
        return env->NewStringUTF("");
    }
    std::vector<char> formatted_prompt(combined_size * 2 + 512);
    int32_t formatted_size = llama_chat_apply_template(
            chat_template, messages, 2, true,
            formatted_prompt.data(), static_cast<int32_t>(formatted_prompt.size()));
    if (formatted_size < 0) { last_stop_reason = "CHAT_TEMPLATE_ERROR"; return env->NewStringUTF(""); }
    if (static_cast<size_t>(formatted_size) >= formatted_prompt.size()) {
        formatted_prompt.resize(static_cast<size_t>(formatted_size) + 1);
        formatted_size = llama_chat_apply_template(
                chat_template, messages, 2, true,
                formatted_prompt.data(), static_cast<int32_t>(formatted_prompt.size()));
    }
    if (formatted_size <= 0 ||
        static_cast<size_t>(formatted_size) >= formatted_prompt.size()) {
        last_stop_reason = "CHAT_TEMPLATE_ERROR";
        return env->NewStringUTF("");
    }
    const std::string formatted_text(formatted_prompt.data(), static_cast<size_t>(formatted_size));

    const size_t token_buffer_limit = static_cast<size_t>(ctx_limit) + 16;
    std::vector<llama_token> tokens(std::min(formatted_text.size() + 16, token_buffer_limit));
    int32_t token_count = llama_tokenize(
            vocab, formatted_text.c_str(), static_cast<int32_t>(formatted_text.size()),
            tokens.data(), static_cast<int32_t>(tokens.size()), true, true);
    if (token_count < 0) {
        const size_t required_tokens = static_cast<size_t>(-token_count);
        if (required_tokens >= static_cast<size_t>(ctx_limit)) return env->NewStringUTF("");
        tokens.resize(required_tokens);
        token_count = llama_tokenize(
                vocab, formatted_text.c_str(), static_cast<int32_t>(formatted_text.size()),
                tokens.data(), static_cast<int32_t>(tokens.size()), true, true);
    }
    if (token_count <= 0 || token_count >= ctx_limit - 1) {
        last_stop_reason = "PROMPT_EXCEEDS_CONTEXT";
        return env->NewStringUTF("");
    }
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

    std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)> sampler(
            llama_sampler_chain_init(llama_sampler_chain_default_params()), llama_sampler_free);
    if (sampler == nullptr) {
        llama_memory_clear(llama_get_memory(context), true);
        return env->NewStringUTF("");
    }
    llama_sampler * greedy = llama_sampler_init_greedy();
    if (greedy == nullptr) {
        llama_memory_clear(llama_get_memory(context), true);
        return env->NewStringUTF("");
    }
    llama_sampler_chain_add(sampler.get(), greedy);

    std::string output;
    const int32_t generation_limit = std::min(static_cast<int32_t>(max_tokens), 256);
    const llama_token eos = llama_vocab_eos(vocab);
    const llama_token eot = llama_vocab_eot(vocab);
    char piece[256];
    last_stop_reason = "MAX_TOKENS";

    for (int32_t i = 0; i < generation_limit && token_count + i < ctx_limit; ++i) {
        const llama_token token = llama_sampler_sample(sampler.get(), context, -1);
        if (token == eos || token == eot) {
            last_stop_reason = token == eos ? "EOS" : "EOT";
            break;
        }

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
        if (llama_decode(context, batch) != 0) { last_stop_reason = "DECODE_ERROR"; break; }
    }

    if (last_stop_reason == "MAX_TOKENS" && token_count + generation_limit >= ctx_limit) {
        last_stop_reason = "CONTEXT_LIMIT";
    }
    sampler.reset();
    llama_memory_clear(llama_get_memory(context), true);
    return utf8_to_java_string(env, output);
    } catch (const std::bad_alloc &) {
        std::lock_guard<std::mutex> lock(runtime_mutex);
        if (context != nullptr) llama_memory_clear(llama_get_memory(context), true);
        log_info("Generation failed: out of memory.");
        return env->NewStringUTF("");
    } catch (...) {
        std::lock_guard<std::mutex> lock(runtime_mutex);
        if (context != nullptr) llama_memory_clear(llama_get_memory(context), true);
        log_info("Generation failed: unexpected native exception.");
        return env->NewStringUTF("");
    }
}
