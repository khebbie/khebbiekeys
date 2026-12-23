// KhebbieKeys sentence-corrector LLM bridge.
// Exposes a tiny JNI surface on top of the vendored (modern) llama.cpp.

#include <jni.h>
#include <android/log.h>

#include <cstdint>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>

#include "llama.h"

#define LOG_TAG "KhebbieLlm"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

struct LlmSession {
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
    const llama_vocab * vocab = nullptr;
    int32_t n_ctx = 0;
    std::mutex mutex;
};

void log_callback(enum ggml_log_level level, const char * text, void * /*user_data*/) {
    // Quiet: only warnings and errors. Debug logging is very chatty and slows generation.
    if (level >= GGML_LOG_LEVEL_ERROR) {
        __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "%s", text);
    } else if (level == GGML_LOG_LEVEL_WARN) {
        __android_log_print(ANDROID_LOG_WARN, LOG_TAG, "%s", text);
    }
}

// Java String (UTF-16) -> standard UTF-8
std::string jstring_to_utf8(JNIEnv * env, jstring s) {
    if (s == nullptr) return std::string();
    const jsize len = env->GetStringLength(s);
    const jchar * chars = env->GetStringChars(s, nullptr);
    if (chars == nullptr) return std::string();

    std::string out;
    out.reserve(static_cast<size_t>(len) * 2);
    for (jsize i = 0; i < len; i++) {
        uint32_t cp = chars[i];
        if (cp >= 0xD800 && cp <= 0xDBFF && i + 1 < len) {
            const uint32_t lo = chars[i + 1];
            if (lo >= 0xDC00 && lo <= 0xDFFF) {
                cp = 0x10000 + ((cp - 0xD800) << 10) + (lo - 0xDC00);
                i++;
            }
        }
        if (cp < 0x80) {
            out.push_back(static_cast<char>(cp));
        } else if (cp < 0x800) {
            out.push_back(static_cast<char>(0xC0 | (cp >> 6)));
            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        } else if (cp < 0x10000) {
            out.push_back(static_cast<char>(0xE0 | (cp >> 12)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        } else {
            out.push_back(static_cast<char>(0xF0 | (cp >> 18)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 12) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        }
    }
    env->ReleaseStringChars(s, chars);
    return out;
}

// standard UTF-8 -> Java String (UTF-16)
jstring utf8_to_jstring(JNIEnv * env, const std::string & s) {
    std::vector<jchar> out;
    out.reserve(s.size());
    size_t i = 0;
    const size_t n = s.size();
    while (i < n) {
        uint32_t cp = 0;
        const unsigned char c = static_cast<unsigned char>(s[i]);
        if (c < 0x80) {
            cp = c; i += 1;
        } else if ((c & 0xE0) == 0xC0 && i + 1 < n) {
            cp = ((c & 0x1F) << 6) | (static_cast<unsigned char>(s[i + 1]) & 0x3F); i += 2;
        } else if ((c & 0xF0) == 0xE0 && i + 2 < n) {
            cp = ((c & 0x0F) << 12) | ((static_cast<unsigned char>(s[i + 1]) & 0x3F) << 6) |
                 (static_cast<unsigned char>(s[i + 2]) & 0x3F); i += 3;
        } else if ((c & 0xF8) == 0xF0 && i + 3 < n) {
            cp = ((c & 0x07) << 18) | ((static_cast<unsigned char>(s[i + 1]) & 0x3F) << 12) |
                 ((static_cast<unsigned char>(s[i + 2]) & 0x3F) << 6) |
                 (static_cast<unsigned char>(s[i + 3]) & 0x3F); i += 4;
        } else {
            cp = 0xFFFD; i += 1;
        }
        if (cp >= 0x10000) {
            cp -= 0x10000;
            out.push_back(static_cast<jchar>(0xD800 + (cp >> 10)));
            out.push_back(static_cast<jchar>(0xDC00 + (cp & 0x3FF)));
        } else {
            out.push_back(static_cast<jchar>(cp));
        }
    }
    return env->NewString(out.data(), static_cast<jsize>(out.size()));
}

void batch_set_tokens(llama_batch_ext * batch, const llama_token * tokens, int32_t n_tokens, llama_pos pos_0) {
    llama_batch_ext_clear(batch);
    for (int32_t i = 0; i < n_tokens; ++i) {
        const int32_t idx = llama_batch_ext_add_token(batch, 0, tokens[i]);
        const llama_pos pos = pos_0 + i;
        llama_batch_ext_set_pos(batch, idx, &pos);
    }
    llama_batch_ext_set_output_logits(batch, n_tokens - 1, true);
}

} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_org_futo_inputmethod_latin_llm_KhebbieLlm_nativeLoad(
        JNIEnv * env, jclass, jstring jpath, jint nCtx, jint nThreads) {
    const std::string path = jstring_to_utf8(env, jpath);

    static std::once_flag once;
    std::call_once(once, []() {
        llama_log_set(log_callback, nullptr);
        llama_backend_init();
    });

    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 0;

    llama_model * model = llama_model_load_from_file(path.c_str(), mp);
    if (model == nullptr) {
        LOGE("failed to load model from %s", path.c_str());
        return 0;
    }

    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = static_cast<uint32_t>(nCtx);
    cp.n_batch = static_cast<uint32_t>(nCtx < 512 ? nCtx : 512);
    cp.n_threads = nThreads;
    cp.n_threads_batch = nThreads;

    llama_context * ctx = llama_init_from_model(model, cp);
    if (ctx == nullptr) {
        LOGE("failed to create context");
        llama_model_free(model);
        return 0;
    }

    auto * session = new LlmSession();
    session->model = model;
    session->ctx = ctx;
    session->vocab = llama_model_get_vocab(model);
    session->n_ctx = static_cast<int32_t>(cp.n_ctx);
    LOGI("model loaded (%d ctx, %d threads)", session->n_ctx, nThreads);
    return reinterpret_cast<jlong>(session);
}

extern "C" JNIEXPORT jstring JNICALL
Java_org_futo_inputmethod_latin_llm_KhebbieLlm_nativeFormatChat(
        JNIEnv * env, jclass, jlong handle, jstring jsystem, jstring juser) {
    auto * session = reinterpret_cast<LlmSession *>(handle);
    if (session == nullptr) return nullptr;

    const std::string system = jstring_to_utf8(env, jsystem);
    const std::string user = jstring_to_utf8(env, juser);

    const char * tmpl = llama_model_chat_template(session->model, nullptr);
    if (tmpl == nullptr) {
        // Fallback: plain instruction format
        return utf8_to_jstring(env, system + "\n" + user + "\n");
    }

    const llama_chat_message chat[2] = {
            {"system", system.c_str()},
            {"user", user.c_str()},
    };

    std::string buf;
    buf.resize(2 * (system.size() + user.size()) + 256);
    int32_t len = llama_chat_apply_template(tmpl, chat, 2, true, buf.data(),
                                            static_cast<int32_t>(buf.size()));
    if (len > static_cast<int32_t>(buf.size())) {
        buf.resize(static_cast<size_t>(len));
        len = llama_chat_apply_template(tmpl, chat, 2, true, buf.data(),
                                        static_cast<int32_t>(buf.size()));
    }
    if (len < 0) {
        return utf8_to_jstring(env, system + "\n" + user + "\n");
    }
    buf.resize(static_cast<size_t>(len));
    return utf8_to_jstring(env, buf);
}

extern "C" JNIEXPORT jstring JNICALL
Java_org_futo_inputmethod_latin_llm_KhebbieLlm_nativeGenerate(
        JNIEnv * env, jclass, jlong handle, jstring jprompt, jint maxTokens) {
    auto * session = reinterpret_cast<LlmSession *>(handle);
    if (session == nullptr) return nullptr;

    std::lock_guard<std::mutex> lock(session->mutex);
    const std::string prompt = jstring_to_utf8(env, jprompt);

    std::vector<llama_token> prompt_tokens;
    {
        const int32_t n = -llama_tokenize(session->vocab, prompt.c_str(),
                                          static_cast<int32_t>(prompt.size()),
                                          nullptr, 0, true, true);
        if (n <= 0) {
            LOGE("tokenize failed (%d)", n);
            return nullptr;
        }
        prompt_tokens.resize(static_cast<size_t>(n));
        if (llama_tokenize(session->vocab, prompt.c_str(),
                           static_cast<int32_t>(prompt.size()),
                           prompt_tokens.data(), n, true, true) < 0) {
            LOGE("tokenize second pass failed");
            return nullptr;
        }
    }

    if (static_cast<int32_t>(prompt_tokens.size()) + maxTokens > session->n_ctx) {
        LOGE("prompt too long: %d tokens + %d > ctx %d",
             static_cast<int>(prompt_tokens.size()), maxTokens, session->n_ctx);
        return nullptr;
    }

    const int64_t t_start = ggml_time_us();
    llama_memory_clear(llama_get_memory(session->ctx), true);

    auto sparams = llama_sampler_chain_default_params();
    llama_sampler * smpl = llama_sampler_chain_init(sparams);
    llama_sampler_chain_add(smpl, llama_sampler_init_greedy());

    llama_batch_ext * batch = llama_batch_ext_init(session->ctx);

    std::string out;
    int32_t n_past = 0;
    int32_t n_tokens = static_cast<int32_t>(prompt_tokens.size());
    batch_set_tokens(batch, prompt_tokens.data(), n_tokens, 0);

    llama_token new_token_id = 0;
    bool ok = true;

    for (int32_t n_generated = 0; n_generated < maxTokens; ) {
        if (llama_process(session->ctx, LLAMA_PROCESS_TYPE_DECODE, batch) != 0) {
            LOGE("llama_process failed");
            ok = false;
            break;
        }
        n_past += n_tokens;

        new_token_id = llama_sampler_sample(smpl, session->ctx, -1);
        if (llama_vocab_is_eog(session->vocab, new_token_id)) {
            break;
        }

        char piece[256];
        const int32_t n_piece = llama_token_to_piece(session->vocab, new_token_id,
                                                     piece, sizeof(piece), 0, true);
        if (n_piece > 0) {
            out.append(piece, static_cast<size_t>(n_piece));
        }

        batch_set_tokens(batch, &new_token_id, 1, n_past);
        n_tokens = 1;
        n_generated++;
    }

    llama_batch_ext_free(batch);
    llama_sampler_free(smpl);

    LOGI("generated %zu chars from %d prompt tokens in %.0f ms",
         out.size(), (int) prompt_tokens.size(), (ggml_time_us() - t_start) / 1000.0);

    if (!ok) return nullptr;
    return utf8_to_jstring(env, out);
}

extern "C" JNIEXPORT void JNICALL
Java_org_futo_inputmethod_latin_llm_KhebbieLlm_nativeFree(JNIEnv *, jclass, jlong handle) {
    auto * session = reinterpret_cast<LlmSession *>(handle);
    if (session == nullptr) return;
    {
        std::lock_guard<std::mutex> lock(session->mutex);
        if (session->ctx != nullptr) llama_free(session->ctx);
        if (session->model != nullptr) llama_model_free(session->model);
        session->ctx = nullptr;
        session->model = nullptr;
    }
    delete session;
}
