#include <jni.h>
#include <android/log.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <mutex>
#include <thread>
#include <string>
#include <vector>

#include "llama.h"

namespace {
constexpr char LOG_TAG[] = "JarvisLlama";
constexpr uint32_t CONTEXT_LIMIT = 2048;
constexpr uint32_t BATCH_LIMIT = 128;

std::mutex runtime_mutex;
// Read independently from the UI thread; never wait for runtime_mutex.
std::atomic<int> generation_stage{0};
std::atomic<int> generation_tokens{0};
std::atomic<int64_t> generation_deadline_ns{0};
std::mutex partial_output_mutex;
std::string partial_output;
llama_model * model = nullptr;
llama_context * context = nullptr;
bool backend_initialized = false;
std::string last_error = "Нет данных о последней генерации.";

int64_t steady_clock_now_ns() {
    return std::chrono::duration_cast<std::chrono::nanoseconds>(
            std::chrono::steady_clock::now().time_since_epoch()).count();
}

bool generation_abort_callback(void *) {
    const int64_t deadline = generation_deadline_ns.load(std::memory_order_relaxed);
    return deadline > 0 && steady_clock_now_ns() >= deadline;
}

class GenerationDeadlineGuard {
public:
    explicit GenerationDeadlineGuard(const std::chrono::steady_clock::time_point & deadline) {
        const int64_t deadline_ns = std::chrono::duration_cast<std::chrono::nanoseconds>(
                deadline.time_since_epoch()).count();
        generation_deadline_ns.store(deadline_ns, std::memory_order_relaxed);
    }

    ~GenerationDeadlineGuard() {
        generation_deadline_ns.store(0, std::memory_order_relaxed);
    }

    GenerationDeadlineGuard(const GenerationDeadlineGuard &) = delete;
    GenerationDeadlineGuard & operator=(const GenerationDeadlineGuard &) = delete;
};

size_t complete_utf8_prefix(const std::string & text) {
    if (text.empty()) return 0;
    size_t lead_index = text.size() - 1;
    unsigned char last = static_cast<unsigned char>(text[lead_index]);
    if ((last & 0x80) == 0) return text.size();
    while (lead_index > 0 &&
            (static_cast<unsigned char>(text[lead_index]) & 0xC0) == 0x80) {
        --lead_index;
    }
    const unsigned char lead = static_cast<unsigned char>(text[lead_index]);
    size_t expected = 1;
    if ((lead & 0xE0) == 0xC0) expected = 2;
    else if ((lead & 0xF0) == 0xE0) expected = 3;
    else if ((lead & 0xF8) == 0xF0) expected = 4;
    else if ((lead & 0x80) != 0) return lead_index;
    return text.size() - lead_index < expected ? lead_index : text.size();
}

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

bool tokenize_prompt(const llama_vocab * vocab, const std::string & prompt, std::vector<llama_token> & tokens) {
    const int32_t required = llama_tokenize(vocab, prompt.c_str(),
            static_cast<int32_t>(prompt.size()), nullptr, 0, true, true);
    if (required >= 0) return false;
    const int32_t capacity = -required;
    if (capacity <= 0 || capacity > static_cast<int32_t>(CONTEXT_LIMIT)) return false;
    tokens.resize(static_cast<size_t>(capacity));
    const int32_t count = llama_tokenize(vocab, prompt.c_str(),
            static_cast<int32_t>(prompt.size()), tokens.data(), capacity, true, true);
    if (count <= 0) return false;
    tokens.resize(static_cast<size_t>(count));
    return true;
}

bool process_prompt(llama_context * ctx, const std::vector<llama_token> & tokens,
        const std::chrono::steady_clock::time_point & deadline) {
    llama_batch_ext * batch = llama_batch_ext_init(ctx);
    if (batch == nullptr) return false;

    bool success = true;
    for (size_t offset = 0; offset < tokens.size() && success; offset += BATCH_LIMIT) {
        if (std::chrono::steady_clock::now() >= deadline) { success = false; break; }
        llama_batch_ext_clear(batch);
        const size_t end = std::min(tokens.size(), offset + BATCH_LIMIT);
        for (size_t i = offset; i < end; ++i) {
            const int32_t index = llama_batch_ext_add_token(batch, 0, tokens[i]);
            if (index < 0) { success = false; break; }
            const llama_pos position = static_cast<llama_pos>(i);
            if (!llama_batch_ext_set_pos(batch, index, &position)) { success = false; break; }
            if (i + 1 == tokens.size() && !llama_batch_ext_set_output_logits(batch, index, true)) {
                success = false;
                break;
            }
        }
        const auto batch_started = std::chrono::steady_clock::now();
        __android_log_print(ANDROID_LOG_INFO, LOG_TAG,
                "Prompt batch started: %zu-%zu of %zu tokens", offset + 1, end, tokens.size());
        if (success && llama_process(ctx, LLAMA_PROCESS_TYPE_DECODE, batch) != 0) {
            success = false;
        }
        const auto batch_elapsed_ms = std::chrono::duration_cast<std::chrono::milliseconds>(
                std::chrono::steady_clock::now() - batch_started).count();
        if (success) {
            generation_tokens.store(static_cast<int>(end), std::memory_order_relaxed);
            __android_log_print(ANDROID_LOG_INFO, LOG_TAG,
                    "Prompt evaluation progress: %zu/%zu tokens; batch took %lld ms",
                    end, tokens.size(), static_cast<long long>(batch_elapsed_ms));
        } else {
            __android_log_print(ANDROID_LOG_ERROR, LOG_TAG,
                    "Prompt batch failed at %zu/%zu after %lld ms",
                    offset, tokens.size(), static_cast<long long>(batch_elapsed_ms));
        }
    }

    llama_batch_ext_free(batch);
    return success;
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
    const uint32_t trained_context = static_cast<uint32_t>(llama_model_n_ctx_train(model));
    context_params.n_ctx = std::min(CONTEXT_LIMIT, trained_context);
    context_params.n_batch = BATCH_LIMIT;
    context_params.n_ubatch = BATCH_LIMIT;
    const unsigned int reported_threads = std::thread::hardware_concurrency();
    // Separate token generation from prompt prefill. On the target big.LITTLE
    // mobile CPU, four decode workers reduce scheduling contention; prompt
    // evaluation can use six workers because its larger batches parallelize better.
    const int decode_threads = reported_threads == 0 ? 4 :
            std::clamp(static_cast<int>(reported_threads), 2, 4);
    const int batch_threads = reported_threads == 0 ? 4 :
            std::clamp(static_cast<int>(reported_threads), 2, 6);
    context_params.n_threads = decode_threads;
    context_params.n_threads_batch = batch_threads;
    __android_log_print(ANDROID_LOG_INFO, LOG_TAG,
            "CPU inference configured: decode=%d threads, prompt=%d threads (hardware concurrency: %u), batch=%u",
            decode_threads, batch_threads, reported_threads, BATCH_LIMIT);

    context = llama_init_from_model(model, context_params);
    if (context == nullptr) {
        log_info("Context initialization failed.");
        release_locked();
        return 3;
    }
    llama_set_abort_callback(context, generation_abort_callback, nullptr);

    log_info("Model and low-memory context loaded.");
    return 0;
}

extern "C"
JNIEXPORT jstring JNICALL
Java_ru_letspav_jarvis_LlamaNative_nativeGenerate(JNIEnv * env, jobject, jstring prompt_text,
        jint requested_tokens, jint timeout_ms) {
    generation_tokens.store(0, std::memory_order_relaxed);
    { std::lock_guard<std::mutex> output_lock(partial_output_mutex); partial_output.clear(); }
    generation_stage.store(1, std::memory_order_relaxed);
    if (prompt_text == nullptr) {
        generation_stage.store(6, std::memory_order_relaxed);
        std::lock_guard<std::mutex> lock(runtime_mutex);
        last_error = "Пустой запрос: JNI получил null.";
        return nullptr;
    }
    const char * chars = env->GetStringUTFChars(prompt_text, nullptr);
    if (chars == nullptr) {
        generation_stage.store(6, std::memory_order_relaxed);
        std::lock_guard<std::mutex> lock(runtime_mutex);
        last_error = "Не удалось прочитать текст запроса из Android.";
        return nullptr;
    }
    const std::string prompt(chars);
    env->ReleaseStringUTFChars(prompt_text, chars);

    std::lock_guard<std::mutex> lock(runtime_mutex);
    const int32_t bounded_timeout_ms = std::clamp(timeout_ms, 1000, 300000);
    const auto deadline = std::chrono::steady_clock::now() +
            std::chrono::milliseconds(bounded_timeout_ms);
    GenerationDeadlineGuard deadline_guard(deadline);
    if (model == nullptr || context == nullptr) {
        generation_stage.store(6, std::memory_order_relaxed);
        last_error = "Нативная модель или контекст не загружены.";
        return nullptr;
    }
    if (prompt.empty()) {
        generation_stage.store(6, std::memory_order_relaxed);
        last_error = "Текст запроса пуст.";
        return nullptr;
    }

    generation_stage.store(2, std::memory_order_relaxed);
    const llama_vocab * vocab = llama_model_get_vocab(model);
    std::vector<llama_token> prompt_tokens;
    if (!tokenize_prompt(vocab, prompt, prompt_tokens)) {
        generation_stage.store(6, std::memory_order_relaxed);
        log_info("Prompt tokenization failed or exceeded context limit.");
        last_error = "Токенизация запроса не удалась или запрос превышает лимит контекста 2048 токенов.";
        return nullptr;
    }

    const uint32_t context_size = std::min(CONTEXT_LIMIT,
            static_cast<uint32_t>(llama_model_n_ctx_train(model)));
    if (prompt_tokens.size() >= static_cast<size_t>(context_size)) {
        generation_stage.store(6, std::memory_order_relaxed);
        log_info("Prompt fills the entire context window.");
        last_error = "Запрос занял всё окно контекста модели; для ответа не осталось места.";
        return nullptr;
    }

    const int32_t requested_limit = std::clamp(requested_tokens, 1, 256);
    const uint32_t remaining_context = context_size - static_cast<uint32_t>(prompt_tokens.size());
    const int32_t generation_limit = static_cast<int32_t>(
            std::min<uint32_t>(static_cast<uint32_t>(requested_limit), remaining_context));

    llama_memory_clear(llama_get_memory(context), true);
    generation_stage.store(3, std::memory_order_relaxed);
    if (!process_prompt(context, prompt_tokens, deadline)) {
        const bool timed_out = std::chrono::steady_clock::now() >= deadline;
        generation_stage.store(timed_out ? 7 : 6, std::memory_order_relaxed);
        log_info(timed_out ? "Prompt evaluation timed out." : "Prompt evaluation failed.");
        last_error = timed_out
                ? "Обработка входного текста превысила лимит " + std::to_string(bounded_timeout_ms / 1000) + " секунд. Обработано токенов: " +
                        std::to_string(generation_tokens.load(std::memory_order_relaxed)) +
                        " из " + std::to_string(prompt_tokens.size()) +
                        ". Причина: медленная или зависшая CPU-обработка prompt в llama.cpp."
                : "llama.cpp не смог обработать входной запрос (prompt evaluation).";
        return nullptr;
    }

    // Prompt tokens and generated answer tokens are separate counters.
    // Reset after prompt evaluation so the UI never reports context tokens as output.
    generation_tokens.store(0, std::memory_order_relaxed);
    llama_sampler * sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
    if (sampler == nullptr) {
        generation_stage.store(6, std::memory_order_relaxed);
        last_error = "Не удалось создать sampler для генерации.";
        return nullptr;
    }
    // Qwen3 non-thinking mode defaults: TopK=20, TopP=0.8, Temperature=0.7.
    llama_sampler_chain_add(sampler, llama_sampler_init_top_k(20));
    llama_sampler_chain_add(sampler, llama_sampler_init_top_p(0.80f, 1));
    llama_sampler_chain_add(sampler, llama_sampler_init_temp(0.70f));
    llama_sampler_chain_add(sampler, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

    llama_batch_ext * batch = llama_batch_ext_init(context);
    if (batch == nullptr) {
        generation_stage.store(6, std::memory_order_relaxed);
        llama_sampler_free(sampler);
        last_error = "Не удалось выделить batch для генерации.";
        return nullptr;
    }

    std::string output;
    bool success = true;
    generation_stage.store(4, std::memory_order_relaxed);
    bool timed_out = false;
    for (int32_t generated = 0; generated < generation_limit; ++generated) {
        if (std::chrono::steady_clock::now() >= deadline) { timed_out = true; break; }
        const llama_token token = llama_sampler_sample(sampler, context, -1);
        if (llama_vocab_is_eog(vocab, token)) break;

        char piece[256];
        const int32_t piece_size = llama_token_to_piece(vocab, token, piece,
                static_cast<int32_t>(sizeof(piece)), 0, false);
        if (piece_size < 0) {
            success = false;
            break;
        }
        output.append(piece, static_cast<size_t>(piece_size));
        {
            std::lock_guard<std::mutex> output_lock(partial_output_mutex);
            partial_output.append(piece, static_cast<size_t>(piece_size));
        }
        generation_tokens.fetch_add(1, std::memory_order_relaxed);

        llama_batch_ext_clear(batch);
        const int32_t index = llama_batch_ext_add_token(batch, 0, token);
        if (index < 0) { success = false; break; }
        const llama_pos position = static_cast<llama_pos>(prompt_tokens.size() + generated);
        if (!llama_batch_ext_set_pos(batch, index, &position) ||
                !llama_batch_ext_set_output_logits(batch, index, true) ||
                llama_process(context, LLAMA_PROCESS_TYPE_DECODE, batch) != 0) {
            success = false;
            break;
        }
    }

    llama_batch_ext_free(batch);
    llama_sampler_free(sampler);
    timed_out = timed_out || std::chrono::steady_clock::now() >= deadline;
    if (timed_out) {
        generation_stage.store(7, std::memory_order_relaxed);
        last_error = "Генерация превысила лимит времени " + std::to_string(bounded_timeout_ms / 1000) + " секунд. Нативный вызов остановлен по безопасной границе токена.";
        return nullptr;
    }
    if (!success || output.empty()) {
        generation_stage.store(6, std::memory_order_relaxed);
        last_error = !success ? "Ошибка декодирования токена во время генерации." :
                "Модель завершила генерацию без текста (пустой вывод или EOG первым токеном).";
        return nullptr;
    }
    last_error.clear();
    generation_stage.store(5, std::memory_order_relaxed);
    return env->NewStringUTF(output.c_str());
}

extern "C"
JNIEXPORT jint JNICALL
Java_ru_letspav_jarvis_LlamaNative_nativeGenerationStage(JNIEnv *, jobject) {
    return static_cast<jint>(generation_stage.load(std::memory_order_relaxed));
}

extern "C"
JNIEXPORT jstring JNICALL
Java_ru_letspav_jarvis_LlamaNative_nativeGeneratedText(JNIEnv * env, jobject) {
    std::lock_guard<std::mutex> lock(partial_output_mutex);
    const size_t safe_size = complete_utf8_prefix(partial_output);
    const std::string snapshot = partial_output.substr(0, safe_size);
    return env->NewStringUTF(snapshot.c_str());
}

extern "C"
JNIEXPORT jint JNICALL
Java_ru_letspav_jarvis_LlamaNative_nativeGeneratedTokens(JNIEnv *, jobject) {
    return static_cast<jint>(generation_tokens.load(std::memory_order_relaxed));
}

extern "C"
JNIEXPORT void JNICALL
Java_ru_letspav_jarvis_LlamaNative_nativeUnloadModel(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> lock(runtime_mutex);
    release_locked();
}

extern "C"
JNIEXPORT jint JNICALL
Java_ru_letspav_jarvis_LlamaNative_nativeContextSize(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> lock(runtime_mutex);
    if (model == nullptr || context == nullptr) return 0;
    return static_cast<jint>(std::min(CONTEXT_LIMIT,
            static_cast<uint32_t>(llama_model_n_ctx_train(model))));
}

extern "C"
JNIEXPORT jint JNICALL
Java_ru_letspav_jarvis_LlamaNative_nativeTokenCount(JNIEnv * env, jobject, jstring prompt_text) {
    if (prompt_text == nullptr) return -1;
    const char * chars = env->GetStringUTFChars(prompt_text, nullptr);
    if (chars == nullptr) return -1;
    const std::string prompt(chars);
    env->ReleaseStringUTFChars(prompt_text, chars);

    std::lock_guard<std::mutex> lock(runtime_mutex);
    if (model == nullptr || context == nullptr || prompt.empty()) return -1;
    std::vector<llama_token> tokens;
    if (!tokenize_prompt(llama_model_get_vocab(model), prompt, tokens)) return -1;
    return static_cast<jint>(tokens.size());
}

extern "C"
JNIEXPORT jstring JNICALL
Java_ru_letspav_jarvis_LlamaNative_nativeLastError(JNIEnv * env, jobject) {
    std::lock_guard<std::mutex> lock(runtime_mutex);
    return env->NewStringUTF(last_error.c_str());
}
