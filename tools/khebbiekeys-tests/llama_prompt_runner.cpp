// Host-side prompt runner for KhebbieKeys tests.
// Reads a raw prompt on stdin, runs greedy generation with the given GGUF model,
// writes the completion to stdout. Built against the vendored llama.cpp.
#include "llama.h"

#include <cstdint>
#include <cstdio>
#include <string>
#include <vector>

static void batch_set_tokens(llama_batch_ext * batch, const llama_token * tokens,
                             int32_t n_tokens, llama_pos pos_0) {
    llama_batch_ext_clear(batch);
    for (int32_t i = 0; i < n_tokens; ++i) {
        const int32_t idx = llama_batch_ext_add_token(batch, 0, tokens[i]);
        const llama_pos pos = pos_0 + i;
        llama_batch_ext_set_pos(batch, idx, &pos);
    }
    llama_batch_ext_set_output_logits(batch, n_tokens - 1, true);
}

int main(int argc, char ** argv) {
    if (argc < 2) {
        fprintf(stderr, "usage: %s model.gguf [max_tokens]\n", argv[0]);
        return 2;
    }
    const char * model_path = argv[1];
    const int max_tokens = argc >= 3 ? atoi(argv[2]) : 32;

    std::string prompt;
    {
        char buf[8192];
        size_t n;
        while ((n = fread(buf, 1, sizeof(buf), stdin)) > 0) prompt.append(buf, n);
    }

    llama_backend_init();
    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 0;
    llama_model * model = llama_model_load_from_file(model_path, mp);
    if (!model) {
        fprintf(stderr, "failed to load model %s\n", model_path);
        return 1;
    }
    const llama_vocab * vocab = llama_model_get_vocab(model);

    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = 2048;
    cp.n_batch = 512;
    cp.n_threads = 4;
    cp.n_threads_batch = 4;
    llama_context * ctx = llama_init_from_model(model, cp);
    if (!ctx) {
        fprintf(stderr, "failed to create context\n");
        return 1;
    }

    std::vector<llama_token> tokens;
    {
        const int32_t n = -llama_tokenize(vocab, prompt.c_str(), (int32_t) prompt.size(),
                                          nullptr, 0, true, true);
        if (n <= 0) {
            fprintf(stderr, "tokenize failed\n");
            return 1;
        }
        tokens.resize((size_t) n);
        llama_tokenize(vocab, prompt.c_str(), (int32_t) prompt.size(),
                       tokens.data(), n, true, true);
    }

    llama_memory_clear(llama_get_memory(ctx), true);
    auto sparams = llama_sampler_chain_default_params();
    llama_sampler * smpl = llama_sampler_chain_init(sparams);
    llama_sampler_chain_add(smpl, llama_sampler_init_greedy());
    llama_batch_ext * batch = llama_batch_ext_init(ctx);

    std::string out;
    int32_t n_past = 0;
    int32_t n_tokens = (int32_t) tokens.size();
    batch_set_tokens(batch, tokens.data(), n_tokens, 0);

    for (int g = 0; g < max_tokens; g++) {
        if (llama_process(ctx, LLAMA_PROCESS_TYPE_DECODE, batch) != 0) {
            fprintf(stderr, "decode failed\n");
            return 1;
        }
        n_past += n_tokens;
        llama_token tok = llama_sampler_sample(smpl, ctx, -1);
        if (llama_vocab_is_eog(vocab, tok)) break;
        char piece[256];
        int32_t np = llama_token_to_piece(vocab, tok, piece, sizeof(piece), 0, true);
        if (np > 0) out.append(piece, (size_t) np);
        batch_set_tokens(batch, &tok, 1, n_past);
        n_tokens = 1;
    }

    fwrite(out.data(), 1, out.size(), stdout);
    fflush(stdout);

    llama_batch_ext_free(batch);
    llama_sampler_free(smpl);
    llama_free(ctx);
    llama_model_free(model);
    return 0;
}
