#include <jni.h>
#include <llama.h>

#include <algorithm>
#include <atomic>
#include <cstdint>
#include <cstdlib>
#include <memory>
#include <mutex>
#include <string>
#include <unordered_map>
#include <unordered_set>
#include <utility>
#include <vector>

namespace {
struct ModelHandle {
    llama_model * model = nullptr;
    int32_t context_size = 0;
    int32_t threads = 0;
    std::mutex generation_mutex;
    std::unordered_map<jlong, std::shared_ptr<std::atomic_bool>> active_generations;
    std::unordered_set<jlong> pending_cancellations;
};

struct GenerationHooks {
    jobject callback = nullptr;
    jmethodID on_chunk = nullptr;
    std::shared_ptr<std::atomic_bool> cancelled;
};

thread_local GenerationHooks * active_hooks = nullptr;
std::once_flag backend_once;

void throw_java(JNIEnv * env, const char * message) {
    jclass cls = env->FindClass("java/lang/IllegalStateException");
    if (cls != nullptr) env->ThrowNew(cls, message);
}

std::string from_java(JNIEnv * env, jstring value) {
    if (value == nullptr) return {};
    const char * chars = env->GetStringUTFChars(value, nullptr);
    if (chars == nullptr) return {};
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

bool add_token(llama_batch_ext * batch, llama_token token, llama_pos position, bool output) {
    const int32_t index = llama_batch_ext_add_token(batch, 0, token);
    if (index < 0) return false;
    if (!llama_batch_ext_set_pos(batch, index, &position)) return false;
    return llama_batch_ext_set_output_logits(batch, index, output);
}

size_t complete_utf8_prefix(const std::string & value) {
    size_t index = 0;
    while (index < value.size()) {
        const unsigned char lead = static_cast<unsigned char>(value[index]);
        size_t width = 1;
        if ((lead & 0x80U) == 0) width = 1;
        else if ((lead & 0xE0U) == 0xC0U) width = 2;
        else if ((lead & 0xF0U) == 0xE0U) width = 3;
        else if ((lead & 0xF8U) == 0xF0U) width = 4;
        else { ++index; continue; }
        if (index + width > value.size()) break;
        bool valid = true;
        for (size_t offset = 1; offset < width; ++offset) {
            const unsigned char continuation = static_cast<unsigned char>(value[index + offset]);
            if ((continuation & 0xC0U) != 0x80U) { valid = false; break; }
        }
        index += valid ? width : 1;
    }
    return index;
}

jstring to_java_string(JNIEnv * env, const std::string & value) {
    std::vector<jchar> utf16;
    utf16.reserve(value.size());
    size_t index = 0;
    while (index < value.size()) {
        const unsigned char lead = static_cast<unsigned char>(value[index]);
        uint32_t codepoint = 0xFFFDU;
        size_t width = 1;
        if (lead < 0x80U) codepoint = lead;
        else if ((lead & 0xE0U) == 0xC0U) { codepoint = lead & 0x1FU; width = 2; }
        else if ((lead & 0xF0U) == 0xE0U) { codepoint = lead & 0x0FU; width = 3; }
        else if ((lead & 0xF8U) == 0xF0U) { codepoint = lead & 0x07U; width = 4; }
        bool valid = index + width <= value.size();
        if (valid && width > 1) {
            for (size_t offset = 1; offset < width; ++offset) {
                const unsigned char next = static_cast<unsigned char>(value[index + offset]);
                if ((next & 0xC0U) != 0x80U) { valid = false; break; }
                codepoint = (codepoint << 6U) | (next & 0x3FU);
            }
        }
        if (!valid || codepoint > 0x10FFFFU || (codepoint >= 0xD800U && codepoint <= 0xDFFFU)) {
            codepoint = 0xFFFDU;
            width = 1;
        }
        index += width;
        if (codepoint <= 0xFFFFU) utf16.push_back(static_cast<jchar>(codepoint));
        else {
            codepoint -= 0x10000U;
            utf16.push_back(static_cast<jchar>(0xD800U + (codepoint >> 10U)));
            utf16.push_back(static_cast<jchar>(0xDC00U + (codepoint & 0x3FFU)));
        }
    }
    return env->NewString(utf16.data(), static_cast<jsize>(utf16.size()));
}

void emit_stream_chunk(JNIEnv * env, const std::string & chunk) {
    if (active_hooks == nullptr || active_hooks->callback == nullptr || chunk.empty()) return;
    jstring text = to_java_string(env, chunk);
    if (text == nullptr) return;
    env->CallVoidMethod(active_hooks->callback, active_hooks->on_chunk, text);
    env->DeleteLocalRef(text);
}

bool read_envelope_line(const std::string & value, size_t * cursor, std::string * line) {
    const size_t end = value.find('\n', *cursor);
    if (end == std::string::npos) return false;
    *line = value.substr(*cursor, end - *cursor);
    *cursor = end + 1U;
    return true;
}

int base64_digit(unsigned char value) {
    if (value >= 'A' && value <= 'Z') return value - 'A';
    if (value >= 'a' && value <= 'z') return value - 'a' + 26;
    if (value >= '0' && value <= '9') return value - '0' + 52;
    if (value == '+') return 62;
    if (value == '/') return 63;
    return -1;
}

bool decode_base64(const std::string & encoded, std::string * decoded) {
    if (encoded.empty() || (encoded.size() % 4U) != 0U) return false;
    decoded->clear();
    decoded->reserve((encoded.size() / 4U) * 3U);

    for (size_t offset = 0; offset < encoded.size(); offset += 4U) {
        const bool last = offset + 4U == encoded.size();
        const int first = base64_digit(static_cast<unsigned char>(encoded[offset]));
        const int second = base64_digit(static_cast<unsigned char>(encoded[offset + 1U]));
        if (first < 0 || second < 0) return false;

        const char third_char = encoded[offset + 2U];
        const char fourth_char = encoded[offset + 3U];
        if (third_char == '=') {
            if (!last || fourth_char != '=') return false;
            decoded->push_back(static_cast<char>((first << 2) | (second >> 4)));
            continue;
        }

        const int third = base64_digit(static_cast<unsigned char>(third_char));
        if (third < 0) return false;
        decoded->push_back(static_cast<char>((first << 2) | (second >> 4)));

        if (fourth_char == '=') {
            if (!last) return false;
            decoded->push_back(static_cast<char>(((second & 0x0F) << 4) | (third >> 2)));
            continue;
        }

        const int fourth = base64_digit(static_cast<unsigned char>(fourth_char));
        if (fourth < 0) return false;
        decoded->push_back(static_cast<char>(((second & 0x0F) << 4) | (third >> 2)));
        decoded->push_back(static_cast<char>(((third & 0x03) << 6) | fourth));
    }
    return true;
}

bool parse_chat_envelope(
    const std::string & value,
    std::vector<std::string> * roles,
    std::vector<std::string> * contents
) {
    const std::string header = "MANA_CHAT_V1\n";
    if (value.size() > 128U * 1024U || value.compare(0, header.size(), header) != 0) return false;
    size_t cursor = header.size();
    std::string count_line;
    if (!read_envelope_line(value, &cursor, &count_line) || count_line.empty()) return false;
    if (!std::all_of(count_line.begin(), count_line.end(), [](unsigned char c) {
        return c >= '0' && c <= '9';
    })) return false;

    char * end = nullptr;
    const long count = std::strtol(count_line.c_str(), &end, 10);
    if (end == nullptr || *end != '\0' || count < 1 || count > 10) return false;

    roles->clear();
    contents->clear();
    roles->reserve(static_cast<size_t>(count));
    contents->reserve(static_cast<size_t>(count));

    for (long index = 0; index < count; ++index) {
        std::string role;
        std::string encoded_content;
        if (!read_envelope_line(value, &cursor, &role) ||
            !read_envelope_line(value, &cursor, &encoded_content)) return false;
        if (role != "system" && role != "user" && role != "assistant") return false;
        if ((index == 0 && role != "system") || (index > 0 && role == "system")) return false;

        std::string content;
        if (!decode_base64(encoded_content, &content) || content.empty()) return false;
        roles->push_back(std::move(role));
        contents->push_back(std::move(content));
    }

    return cursor == value.size();
}

void release_generation(
    llama_context * context,
    llama_batch_ext * batch,
    llama_sampler * sampler
) {
    if (sampler != nullptr) llama_sampler_free(sampler);
    if (batch != nullptr) llama_batch_ext_free(batch);
    if (context != nullptr) llama_free(context);
}
} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_mana_os_core_JniManaLlamaCppRuntime_nativeLoadModel(
    JNIEnv * env, jobject /* thiz */, jstring model_path, jint context_size, jint threads
) {
    const std::string path = from_java(env, model_path);
    if (path.empty() || context_size < 256 || threads < 1) {
        throw_java(env, "Invalid llama.cpp model configuration");
        return 0;
    }

    std::call_once(backend_once, [] { llama_backend_init(); });

    llama_model_params params = llama_model_default_params();
    // CPU-only baseline is deliberate. GPU offload must be enabled only after device testing.
    params.n_gpu_layers = 0;
    llama_model * model = llama_model_load_from_file(path.c_str(), params);
    if (model == nullptr) {
        throw_java(env, "llama.cpp could not load the GGUF model");
        return 0;
    }

    auto handle = std::make_unique<ModelHandle>();
    handle->model = model;
    handle->context_size = context_size;
    handle->threads = threads;
    return static_cast<jlong>(reinterpret_cast<intptr_t>(handle.release()));
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_mana_os_core_JniManaLlamaCppRuntime_nativeGenerate(
    JNIEnv * env, jobject /* thiz */, jlong raw_handle, jstring prompt_value,
    jint max_tokens, jfloat temperature
) {
    auto * handle = reinterpret_cast<ModelHandle *>(static_cast<intptr_t>(raw_handle));
    if (handle == nullptr || handle->model == nullptr) {
        throw_java(env, "Invalid llama.cpp model handle");
        return nullptr;
    }

    const std::string prompt = from_java(env, prompt_value);
    if (prompt.empty() || max_tokens < 1 || max_tokens > 8192 ||
        temperature < 0.0f || temperature > 2.0f) {
        throw_java(env, "Invalid llama.cpp generation request");
        return nullptr;
    }

    // LocalModelRuntime sends a versioned role/content envelope. Older connectors
    // may still send a plain prompt, which is treated as one user message.
    std::vector<std::string> message_roles;
    std::vector<std::string> message_contents;
    const std::string envelope_header = "MANA_CHAT_V1\n";
    if (prompt.compare(0, envelope_header.size(), envelope_header) == 0) {
        if (!parse_chat_envelope(prompt, &message_roles, &message_contents)) {
            throw_java(env, "Invalid MANA structured chat envelope");
            return nullptr;
        }
    } else {
        message_roles.emplace_back("user");
        message_contents.push_back(prompt);
    }

    std::vector<llama_chat_message> chat_messages;
    chat_messages.reserve(message_roles.size());
    size_t content_size = 1U;
    for (size_t index = 0; index < message_roles.size(); ++index) {
        chat_messages.push_back({ message_roles[index].c_str(), message_contents[index].c_str() });
        content_size += message_contents[index].size();
    }

    std::string formatted_prompt;
    const char * chat_template = llama_model_chat_template(handle->model, nullptr);
    if (chat_template != nullptr) {
        const size_t initial_size = content_size * 2U + 4096U;
        std::vector<char> template_buffer(initial_size);
        int32_t formatted_size = llama_chat_apply_template(
            chat_template, chat_messages.data(), static_cast<int32_t>(chat_messages.size()), true,
            template_buffer.data(), static_cast<int32_t>(template_buffer.size())
        );
        if (formatted_size < 0) {
            throw_java(env, "llama.cpp could not apply the model chat template");
            return nullptr;
        }
        if (static_cast<size_t>(formatted_size) > template_buffer.size()) {
            template_buffer.resize(static_cast<size_t>(formatted_size));
            formatted_size = llama_chat_apply_template(
                chat_template, chat_messages.data(), static_cast<int32_t>(chat_messages.size()), true,
                template_buffer.data(), static_cast<int32_t>(template_buffer.size())
            );
            if (formatted_size < 0 || static_cast<size_t>(formatted_size) > template_buffer.size()) {
                throw_java(env, "llama.cpp chat template output exceeded the safe buffer");
                return nullptr;
            }
        }
        formatted_prompt.assign(template_buffer.data(), static_cast<size_t>(formatted_size));
    } else {
        for (size_t index = 0; index < message_roles.size(); ++index) {
            formatted_prompt.append(message_roles[index]).append(": ");
            formatted_prompt.append(message_contents[index]).push_back('\n');
        }
        formatted_prompt.append("assistant:");
    }

    const llama_vocab * vocab = llama_model_get_vocab(handle->model);
    const int32_t token_count = -llama_tokenize(
        vocab, formatted_prompt.c_str(), static_cast<int32_t>(formatted_prompt.size()), nullptr, 0, true, true
    );
    if (token_count <= 0 || token_count + max_tokens > handle->context_size) {
        throw_java(env, "Prompt and output exceed the configured llama.cpp context");
        return nullptr;
    }

    std::vector<llama_token> prompt_tokens(static_cast<size_t>(token_count));
    const int32_t tokenized = llama_tokenize(
        vocab, formatted_prompt.c_str(), static_cast<int32_t>(formatted_prompt.size()),
        prompt_tokens.data(), token_count, true, true
    );
    if (tokenized < 0) {
        throw_java(env, "llama.cpp prompt tokenization failed");
        return nullptr;
    }

    llama_context_params context_params = llama_context_default_params();
    context_params.n_ctx = static_cast<uint32_t>(handle->context_size);
    context_params.n_batch = static_cast<uint32_t>(handle->context_size);
    context_params.n_threads = handle->threads;
    context_params.n_threads_batch = handle->threads;

    llama_context * context = llama_init_from_model(handle->model, context_params);
    if (context == nullptr) {
        throw_java(env, "llama.cpp could not create an inference context");
        return nullptr;
    }

    llama_batch_ext * batch = llama_batch_ext_init(context);
    llama_sampler_chain_params sampler_params = llama_sampler_chain_default_params();
    llama_sampler * sampler = llama_sampler_chain_init(sampler_params);
    if (batch == nullptr || sampler == nullptr) {
        release_generation(context, batch, sampler);
        throw_java(env, "llama.cpp could not allocate inference resources");
        return nullptr;
    }

    llama_sampler_chain_add(sampler, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(sampler, llama_sampler_init_top_p(0.95f, 1));
    llama_sampler_chain_add(sampler, llama_sampler_init_temp(temperature));
    llama_sampler_chain_add(sampler, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

    llama_batch_ext_clear(batch);
    for (int32_t i = 0; i < token_count; ++i) {
        if (!add_token(batch, prompt_tokens[static_cast<size_t>(i)], i, i == token_count - 1)) {
            release_generation(context, batch, sampler);
            throw_java(env, "llama.cpp could not prepare prompt tokens");
            return nullptr;
        }
    }

    std::string output;
    std::string pending_stream;
    for (int32_t generated = 0; generated < max_tokens; ++generated) {
        if (active_hooks != nullptr && active_hooks->cancelled->load()) break;
        if (llama_process(context, LLAMA_PROCESS_TYPE_DECODE, batch) != 0) {
            release_generation(context, batch, sampler);
            throw_java(env, "llama.cpp decode failed");
            return nullptr;
        }

        const llama_token next = llama_sampler_sample(sampler, context, -1);
        if (llama_vocab_is_eog(vocab, next)) break;

        std::vector<char> piece(256);
        int32_t piece_size = llama_token_to_piece(vocab, next, piece.data(),
            static_cast<int32_t>(piece.size()), 0, true);
        if (piece_size < 0) {
            piece.resize(static_cast<size_t>(-piece_size));
            piece_size = llama_token_to_piece(vocab, next, piece.data(),
                static_cast<int32_t>(piece.size()), 0, true);
        }
        if (piece_size < 0) {
            release_generation(context, batch, sampler);
            throw_java(env, "llama.cpp token decoding failed");
            return nullptr;
        }
        output.append(piece.data(), static_cast<size_t>(piece_size));
        if (active_hooks != nullptr) {
            pending_stream.append(piece.data(), static_cast<size_t>(piece_size));
            const size_t safe_size = complete_utf8_prefix(pending_stream);
            // Batch tiny token fragments before crossing JNI. This reduces callback
            // overhead while retaining UTF-8 boundaries and responsive streaming.
            constexpr size_t kMinStreamChunkBytes = 48U;
            if (safe_size >= kMinStreamChunkBytes) {
                emit_stream_chunk(env, pending_stream.substr(0, safe_size));
                pending_stream.erase(0, safe_size);
                if (env->ExceptionCheck()) {
                    release_generation(context, batch, sampler);
                    return nullptr;
                }
            }
        }

        llama_batch_ext_clear(batch);
        const llama_pos position = token_count + generated;
        if (!add_token(batch, next, position, true)) {
            release_generation(context, batch, sampler);
            throw_java(env, "llama.cpp could not prepare generated token");
            return nullptr;
        }
    }

    if (!pending_stream.empty() && active_hooks != nullptr && !active_hooks->cancelled->load()) {
        emit_stream_chunk(env, pending_stream);
        if (env->ExceptionCheck()) {
            release_generation(context, batch, sampler);
            return nullptr;
        }
    }
    release_generation(context, batch, sampler);
    return to_java_string(env, output);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_mana_os_core_JniManaLlamaCppRuntime_nativeGenerateStreaming(
    JNIEnv * env, jobject thiz, jlong raw_handle, jstring prompt, jint max_tokens,
    jfloat temperature, jlong request_id, jobject callback
) {
    auto * handle = reinterpret_cast<ModelHandle *>(static_cast<intptr_t>(raw_handle));
    if (handle == nullptr || request_id <= 0 || callback == nullptr) {
        throw_java(env, "Invalid llama.cpp streaming request");
        return nullptr;
    }
    auto cancelled = std::make_shared<std::atomic_bool>(false);
    {
        std::lock_guard<std::mutex> guard(handle->generation_mutex);
        if (handle->pending_cancellations.erase(request_id) > 0) cancelled->store(true);
        handle->active_generations[request_id] = cancelled;
    }
    jclass callback_class = env->GetObjectClass(callback);
    if (callback_class == nullptr) {
        std::lock_guard<std::mutex> guard(handle->generation_mutex);
        handle->active_generations.erase(request_id);
        return nullptr;
    }
    jmethodID on_chunk = env->GetMethodID(callback_class, "accept", "(Ljava/lang/Object;)V");
    if (on_chunk == nullptr) {
        std::lock_guard<std::mutex> guard(handle->generation_mutex);
        handle->active_generations.erase(request_id);
        env->DeleteLocalRef(callback_class);
        return nullptr;
    }
    GenerationHooks hooks{callback, on_chunk, cancelled};
    active_hooks = &hooks;
    jstring result = Java_com_mana_os_core_JniManaLlamaCppRuntime_nativeGenerate(
        env, thiz, raw_handle, prompt, max_tokens, temperature
    );
    active_hooks = nullptr;
    {
        std::lock_guard<std::mutex> guard(handle->generation_mutex);
        handle->active_generations.erase(request_id);
    }
    env->DeleteLocalRef(callback_class);
    return result;
}

extern "C" JNIEXPORT void JNICALL
Java_com_mana_os_core_JniManaLlamaCppRuntime_nativeCancelGeneration(
    JNIEnv * env, jobject /* thiz */, jlong raw_handle, jlong request_id
) {
    auto * handle = reinterpret_cast<ModelHandle *>(static_cast<intptr_t>(raw_handle));
    if (handle == nullptr || request_id <= 0) return;
    std::lock_guard<std::mutex> guard(handle->generation_mutex);
    const auto active = handle->active_generations.find(request_id);
    if (active != handle->active_generations.end()) {
        active->second->store(true);
    } else {
        if (handle->pending_cancellations.size() >= 64) handle->pending_cancellations.erase(handle->pending_cancellations.begin());
        handle->pending_cancellations.insert(request_id);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_com_mana_os_core_JniManaLlamaCppRuntime_nativeReleaseModel(
    JNIEnv * env, jobject /* thiz */, jlong raw_handle
) {
    auto * handle = reinterpret_cast<ModelHandle *>(static_cast<intptr_t>(raw_handle));
    if (handle == nullptr) return;
    if (handle->model != nullptr) llama_model_free(handle->model);
    delete handle;
}
