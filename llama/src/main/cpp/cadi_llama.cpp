// CADslicebuilder / Cadi: minimal JNI bridge to llama.cpp for on-device GGUF chat models.
#include <jni.h>
#include <android/log.h>
#include <atomic>
#include <string>
#include <vector>
#include <mutex>
#include "llama.h"

#define LOG_TAG "CadiLlama"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

struct Session {
    llama_model *model = nullptr;
    llama_context *ctx = nullptr;
    const llama_vocab *vocab = nullptr;
    std::vector<llama_token> cached;   // tokens currently stored in the context memory
    std::atomic<bool> stop{false};
    std::mutex lock;
};

std::once_flag g_backend_once;

std::string jstr(JNIEnv *env, jstring s) {
    if (!s) return {};
    const char *c = env->GetStringUTFChars(s, nullptr);
    std::string out(c ? c : "");
    if (c) env->ReleaseStringUTFChars(s, c);
    return out;
}

// Java modified UTF-8 cannot carry 4-byte sequences; build the string from UTF-16 instead.
jstring toJava(JNIEnv *env, const std::string &utf8) {
    std::u16string u16;
    u16.reserve(utf8.size());
    size_t i = 0;
    while (i < utf8.size()) {
        unsigned char c = utf8[i];
        uint32_t cp;
        int len;
        if (c < 0x80) { cp = c; len = 1; }
        else if ((c >> 5) == 0x6) { cp = c & 0x1F; len = 2; }
        else if ((c >> 4) == 0xE) { cp = c & 0x0F; len = 3; }
        else if ((c >> 3) == 0x1E) { cp = c & 0x07; len = 4; }
        else { i++; continue; }
        if (i + len > utf8.size()) break;
        for (int k = 1; k < len; k++) cp = (cp << 6) | (utf8[i + k] & 0x3F);
        i += len;
        if (cp >= 0x10000) {
            cp -= 0x10000;
            u16.push_back((char16_t) (0xD800 + (cp >> 10)));
            u16.push_back((char16_t) (0xDC00 + (cp & 0x3FF)));
        } else {
            u16.push_back((char16_t) cp);
        }
    }
    return env->NewString(reinterpret_cast<const jchar *>(u16.data()), (jsize) u16.size());
}

// Length of the longest prefix of s that ends on a complete UTF-8 character.
size_t completeUtf8(const std::string &s) {
    size_t n = s.size();
    size_t i = n;
    int back = 0;
    while (i > 0 && back < 4) {
        unsigned char c = s[i - 1];
        if ((c & 0xC0) != 0x80) {
            int need = (c < 0x80) ? 1 : ((c >> 5) == 0x6) ? 2 : ((c >> 4) == 0xE) ? 3 : ((c >> 3) == 0x1E) ? 4 : 1;
            return (n - (i - 1) >= (size_t) need) ? n : i - 1;
        }
        i--; back++;
    }
    return n;
}

std::vector<llama_token> tokenize(const llama_vocab *vocab, const std::string &text, bool addSpecial) {
    int n = -llama_tokenize(vocab, text.c_str(), (int32_t) text.size(), nullptr, 0, addSpecial, true);
    std::vector<llama_token> tokens(n > 0 ? n : 0);
    if (n > 0) llama_tokenize(vocab, text.c_str(), (int32_t) text.size(), tokens.data(), n, addSpecial, true);
    return tokens;
}

std::string piece(const llama_vocab *vocab, llama_token t) {
    char buf[256];
    int n = llama_token_to_piece(vocab, t, buf, sizeof(buf), 0, false);
    if (n < 0) {
        std::string big(-n, '\0');
        llama_token_to_piece(vocab, t, big.data(), (int32_t) big.size(), 0, false);
        return big;
    }
    return std::string(buf, n);
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_illldisposer_llama_LlamaEngine_nativeLoad(JNIEnv *env, jclass, jstring jpath, jint nCtx, jint nThreads) {
    std::call_once(g_backend_once, [] { llama_backend_init(); });
    std::string path = jstr(env, jpath);
    auto mp = llama_model_default_params();
    mp.n_gpu_layers = 0;
    llama_model *model = llama_model_load_from_file(path.c_str(), mp);
    if (!model) { LOGE("load failed: %s", path.c_str()); return 0; }
    auto cp = llama_context_default_params();
    cp.n_ctx = (uint32_t) (nCtx > 0 ? nCtx : 4096);
    cp.n_batch = 512;
    cp.n_threads = nThreads > 0 ? nThreads : 4;
    cp.n_threads_batch = cp.n_threads;
    llama_context *ctx = llama_init_from_model(model, cp);
    if (!ctx) { llama_model_free(model); LOGE("context failed"); return 0; }
    auto *s = new Session();
    s->model = model;
    s->ctx = ctx;
    s->vocab = llama_model_get_vocab(model);
    return reinterpret_cast<jlong>(s);
}

JNIEXPORT void JNICALL
Java_com_illldisposer_llama_LlamaEngine_nativeFree(JNIEnv *, jclass, jlong handle) {
    auto *s = reinterpret_cast<Session *>(handle);
    if (!s) return;
    s->stop = true;
    std::lock_guard<std::mutex> g(s->lock);
    llama_free(s->ctx);
    llama_model_free(s->model);
    delete s;
}

JNIEXPORT void JNICALL
Java_com_illldisposer_llama_LlamaEngine_nativeStop(JNIEnv *, jclass, jlong handle) {
    auto *s = reinterpret_cast<Session *>(handle);
    if (s) s->stop = true;
}

/** Applies the model's own chat template (or ChatML) to role/content pairs. */
JNIEXPORT jstring JNICALL
Java_com_illldisposer_llama_LlamaEngine_nativeFormat(JNIEnv *env, jclass, jlong handle, jobjectArray roles, jobjectArray contents) {
    auto *s = reinterpret_cast<Session *>(handle);
    jsize n = env->GetArrayLength(roles);
    std::vector<std::string> r(n), c(n);
    std::vector<llama_chat_message> msgs(n);
    for (jsize i = 0; i < n; i++) {
        r[i] = jstr(env, (jstring) env->GetObjectArrayElement(roles, i));
        c[i] = jstr(env, (jstring) env->GetObjectArrayElement(contents, i));
    }
    for (jsize i = 0; i < n; i++) msgs[i] = {r[i].c_str(), c[i].c_str()};
    const char *tmpl = s ? llama_model_chat_template(s->model, nullptr) : nullptr;
    std::vector<char> buf(16384);
    int len = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), true, buf.data(), (int32_t) buf.size());
    if (len > (int) buf.size()) {
        buf.resize(len + 1);
        len = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), true, buf.data(), (int32_t) buf.size());
    }
    if (len < 0) {
        // Unknown template: fall back to ChatML (Qwen, many others).
        std::string out;
        for (jsize i = 0; i < n; i++) out += "<|im_start|>" + r[i] + "\n" + c[i] + "<|im_end|>\n";
        out += "<|im_start|>assistant\n";
        return toJava(env, out);
    }
    return toJava(env, std::string(buf.data(), len));
}

/**
 * Generates a reply for the full prompt. Reuses the matching prefix of the previous prompt
 * (system prompt, history) so only new text is processed. Streams text via callback.onToken(String).
 */
JNIEXPORT jstring JNICALL
Java_com_illldisposer_llama_LlamaEngine_nativeGenerate(JNIEnv *env, jclass, jlong handle, jstring jprompt,
                                                      jint maxTokens, jfloat temperature, jobject callback) {
    auto *s = reinterpret_cast<Session *>(handle);
    if (!s) return toJava(env, "");
    std::lock_guard<std::mutex> g(s->lock);
    s->stop = false;
    jmethodID onToken = nullptr;
    if (callback) {
        jclass cls = env->GetObjectClass(callback);
        onToken = env->GetMethodID(cls, "onToken", "(Ljava/lang/String;)Z");
    }

    std::string prompt = jstr(env, jprompt);
    std::vector<llama_token> tokens = tokenize(s->vocab, prompt, true);
    const int nCtx = (int) llama_n_ctx(s->ctx);
    if ((int) tokens.size() >= nCtx - 8) {
        // Keep the beginning (system prompt) and the newest text.
        int keepHead = nCtx / 4;
        int keepTail = nCtx - keepHead - 256;
        std::vector<llama_token> cut(tokens.begin(), tokens.begin() + keepHead);
        cut.insert(cut.end(), tokens.end() - keepTail, tokens.end());
        tokens.swap(cut);
    }

    size_t common = 0;
    while (common < s->cached.size() && common < tokens.size() && s->cached[common] == tokens[common]) common++;
    if (common == tokens.size() && common > 0) common--;  // at least one token must be evaluated
    llama_memory_t mem = llama_get_memory(s->ctx);
    if (common < s->cached.size()) {
        if (!llama_memory_seq_rm(mem, 0, (llama_pos) common, -1)) {
            llama_memory_clear(mem, true);
            common = 0;
        }
    }
    s->cached.resize(common);

    const int nBatch = 512;
    for (size_t i = common; i < tokens.size(); i += nBatch) {
        if (s->stop) break;
        int n = (int) std::min<size_t>(nBatch, tokens.size() - i);
        llama_batch batch = llama_batch_get_one(tokens.data() + i, n);
        if (llama_decode(s->ctx, batch) != 0) {
            LOGE("prompt decode failed");
            llama_memory_clear(mem, true);
            s->cached.clear();
            return toJava(env, "");
        }
        s->cached.insert(s->cached.end(), tokens.begin() + i, tokens.begin() + i + n);
    }

    auto sparams = llama_sampler_chain_default_params();
    llama_sampler *smpl = llama_sampler_chain_init(sparams);
    if (temperature <= 0.01f) {
        llama_sampler_chain_add(smpl, llama_sampler_init_greedy());
    } else {
        llama_sampler_chain_add(smpl, llama_sampler_init_top_k(40));
        llama_sampler_chain_add(smpl, llama_sampler_init_top_p(0.9f, 1));
        llama_sampler_chain_add(smpl, llama_sampler_init_min_p(0.05f, 1));
        llama_sampler_chain_add(smpl, llama_sampler_init_temp(temperature));
        llama_sampler_chain_add(smpl, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
    }

    std::string out, pending;
    for (int i = 0; i < maxTokens && !s->stop; i++) {
        if ((int) s->cached.size() >= nCtx - 1) break;
        llama_token t = llama_sampler_sample(smpl, s->ctx, -1);
        if (llama_vocab_is_eog(s->vocab, t)) break;
        pending += piece(s->vocab, t);
        size_t ok = completeUtf8(pending);
        if (ok > 0) {
            std::string chunk = pending.substr(0, ok);
            pending.erase(0, ok);
            out += chunk;
            if (onToken) {
                jstring js = toJava(env, chunk);
                jboolean cont = env->CallBooleanMethod(callback, onToken, js);
                env->DeleteLocalRef(js);
                if (!cont) s->stop = true;
            }
        }
        llama_token one = t;
        llama_batch batch = llama_batch_get_one(&one, 1);
        if (llama_decode(s->ctx, batch) != 0) break;
        s->cached.push_back(t);
    }
    llama_sampler_free(smpl);
    return toJava(env, out);
}

}  // extern "C"
