package org.futo.inputmethod.latin.llm

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/** A "did you mean" correction for the sentence that was just finished. */
data class PendingCorrection(
    /** The sentence as it was typed (without trailing space). */
    val original: String,
    /** The model's corrected sentence. */
    val corrected: String,
)

/**
 * Runs a small local instruct LLM over completed sentences to catch fat-finger
 * mistakes (including a mistapped space) that word-level autocorrect misses.
 *
 * Sentences are detected from the editor text: the cursor sits right after a
 * sentence terminator (the keyboard's double-space-to-period produces the same
 * shape as typing punctuation).
 */
object SentenceCorrector {
    private const val TAG = "SentenceCorrector"

    private const val MODEL_FILE_NAME = "khebbie_llm.gguf"
    private const val N_CTX = 2048
    private const val N_THREADS = 4
    private const val MAX_TOKENS = 32

    // Few-shot prompt tuned for Qwen3.5-0.8B (see /tmp tests). Plain instructions
    // without examples made the small model echo the input back verbatim.
    private val SYSTEM_PROMPT = listOf(
            "Fix spelling mistakes and wrongly placed spaces in the user's sentence, which was typed on a phone keyboard. " +
                    "Detect the language of the sentence and always reply in that same language. " +
                    "Do not change anything else. Reply only with the corrected sentence. If nothing is wrong, or you cannot improve it, reply OK. " +
                    "Never reply with the sentence unchanged.",
            "Example input: I weent to the stroe yesterday.",
            "Example output: I went to the store yesterday.",
            "Example input: Jeg ha r en kat.",
            "Example output: Jeg har en kat.",
            "Example input: I am happy today.",
            "Example output: OK",
    ).joinToString("\n")

    /** The correction currently shown in the suggestion strip, or null. */
    val pending = mutableStateOf<PendingCorrection?>(null)

    /** True while the model is working on a sentence. */
    val busy = mutableStateOf(false)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private val mainHandler = Handler(Looper.getMainLooper())

    private var handle: Long = 0L
    private var loadFailed = false
    private var lastCheckedSentence: String? = null

    fun modelFile(context: Context): File? {
        val candidates = listOfNotNull(
            context.getExternalFilesDir(null)?.resolve(MODEL_FILE_NAME),
            File(context.filesDir, MODEL_FILE_NAME),
        )
        return candidates.firstOrNull { it.isFile && it.length() > 1_000_000L }
    }

    fun isAvailable(context: Context): Boolean = modelFile(context) != null

    /**
     * Called after an input event has been committed to the editor.
     * [textBeforeCursor] is the text ending at the cursor.
     */
    fun onTextCommitted(
        context: Context,
        textBeforeCursor: CharSequence?,
        wordSuggestions: (String) -> List<String> = { emptyList() }
    ) {
        if (textBeforeCursor == null) return
        val sentence = extractFinishedSentence(textBeforeCursor.toString()) ?: return
        if (sentence == lastCheckedSentence) return
        if (!isAvailable(context)) return

        lastCheckedSentence = sentence
        val ctx = context.applicationContext
        val hints = dictionaryHints(sentence, wordSuggestions)

        mainHandler.post {
            pending.value = null
            busy.value = true
        }

        scope.launch {
            var corrected = try {
                correctSentence(ctx, sentence, hints)
            } catch (t: Throwable) {
                Log.e(TAG, "correction failed", t)
                null
            }

            // If the model gave up on a sentence with dictionary hits, apply the dictionary guesses directly
            if ((corrected == null || isSameSentence(corrected, sentence) || corrected.equals("OK", ignoreCase = true)) && hints.isNotEmpty()) {
                corrected = applyHints(sentence, hints)
            }

            if (corrected != null && !isSameSentence(corrected, sentence) && !corrected.equals("OK", ignoreCase = true)) {
                mainHandler.post {
                    pending.value = PendingCorrection(sentence, corrected)
                }
            }
            mainHandler.post {
                busy.value = false
            }
        }
    }

    /** After applying a correction, don't immediately re-check the same sentence. */
    fun onCorrectionApplied(corrected: String) {
        lastCheckedSentence = corrected
        mainHandler.post { pending.value = null }
    }

    private fun ensureModel(context: Context): Long {
        if (handle != 0L) return handle
        if (loadFailed) return 0L

        val file = modelFile(context)
        if (file == null) return 0L

        try {
            val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, N_THREADS)
            val h = KhebbieLlm.nativeLoad(file.absolutePath, N_CTX, threads)
            if (h == 0L) {
                Log.e(TAG, "Failed to load model ${file.absolutePath}")
                loadFailed = true
                return 0L
            }
            handle = h
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to load native library", t)
            loadFailed = true
            return 0L
        }
        return handle
    }

    private fun buildPrompt(sentence: String, hints: Map<String, List<String>>): String {
        var user = sentence
        if (hints.isNotEmpty()) {
            user += "\nDictionary guesses for unknown words: " +
                    hints.entries.joinToString("; ") { (word, cands) -> "$word -> ${cands.joinToString(", ")}" }
        }
        return "<|im_start|>system\n" + SYSTEM_PROMPT + "<|im_end|>\n" +
                "<|im_start|>user\n" + user + "<|im_end|>\n" +
                "<|im_start|>assistant\n\n\n" + "</think>\n\n"
    }

    private fun dictionaryHints(sentence: String, wordSuggestions: (String) -> List<String>): Map<String, List<String>> {
        val words = Regex("[\\p{L}]+").findAll(sentence)
            .map { it.value }
            .filter { it.length >= 3 }
            .distinct()
        val out = LinkedHashMap<String, List<String>>()
        for (w in words) {
            val guesses = try { wordSuggestions(w) } catch (t: Throwable) { emptyList() }
            if (guesses.isNotEmpty()) out[w] = guesses
        }
        return out
    }

    private fun applyHints(sentence: String, hints: Map<String, List<String>>): String? {
        var out = sentence
        var changed = false
        for ((word, cands) in hints) {
            val best = cands.firstOrNull() ?: continue
            val re = Regex("(?<![\\p{L}])" + Regex.escape(word) + "(?![\\p{L}])")
            if (re.containsMatchIn(out)) {
                out = re.replace(out, best)
                changed = true
            }
        }
        return if (changed) out else null
    }

    private fun correctSentence(context: Context, sentence: String, hints: Map<String, List<String>>): String? {
        val h = ensureModel(context)
        if (h == 0L) return null

        val started = System.currentTimeMillis()
        val raw = KhebbieLlm.nativeGenerate(h, buildPrompt(sentence, hints), MAX_TOKENS) ?: return null
        Log.i(TAG, "generated in ${System.currentTimeMillis() - started} ms: $raw")
        return parseModelOutput(raw)
    }

    /** Ignore corrections that only differ in case, punctuation or whitespace. */
    private fun isSameSentence(a: String, b: String): Boolean {
        fun norm(s: String) = s.lowercase()
            .replace(Regex("[^\\p{L}\\p{N}]+"), "")
            .trim()
        return norm(a) == norm(b)
    }

    private fun parseModelOutput(raw: String): String? {
        var text = raw
        // Drop any reasoning block if the model emits one
        val thinkEnd = text.lastIndexOf("</think>")
        if (thinkEnd >= 0) text = text.substring(thinkEnd + 8)
        text = text.trim()

        // Only the first line is the answer
        text = text.lineSequence().firstOrNull()?.trim() ?: return null
        text = text.trim('"', '\'', '“', '”', '`').trim()
        if (text.isEmpty()) return null
        return text
    }

    /**
     * Returns the finished sentence at the end of [text] when the text ends
     * with a sentence terminator followed only by whitespace, otherwise null.
     */
    fun extractFinishedSentence(text: String): String? {
        var end = text.length - 1
        while (end >= 0 && text[end].isWhitespace()) end--
        if (end < 1) return null

        val last = text[end]
        if (last != '.' && last != '!' && last != '?') return null

        // Previous sentence boundary
        var start = 0
        for (j in end - 1 downTo 1) {
            val pc = text[j]
            if ((pc == '.' || pc == '!' || pc == '?') && text[j + 1].isWhitespace()) {
                start = j + 1
                break
            }
        }
        while (start < end && text[start].isWhitespace()) start++

        val sentence = text.substring(start, end + 1).trim()
        if (sentence.length < 5) return null

        // Ignore "..." and abbreviations like "e.g."
        if (end >= 2 && text[end - 1] == last && text[end - 2] == last) return null

        // Require at least three words so a stray double-space costs nothing
        val words = sentence.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.size < 3) return null

        return sentence
    }
}
