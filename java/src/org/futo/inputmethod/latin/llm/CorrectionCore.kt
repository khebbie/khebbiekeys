package org.futo.inputmethod.latin.llm

/**
 * Pure correction logic (no Android dependencies) so it can be unit tested on the JVM.
 *
 * SentenceCorrector.kt is the Android glue that uses these functions: it detects a
 * finished sentence in the editor text, asks the local model, and shows the chip.
 */
object CorrectionCore {
    const val MODEL_FILE_NAME = "khebbie_llm.gguf"
    const val N_CTX = 2048
    const val N_THREADS = 4
    const val MAX_TOKENS = 32

    val SYSTEM_PROMPT: String = listOf(
        "Fix spelling mistakes and wrongly placed spaces in the user's sentence, which was typed on a phone keyboard. " +
                "Detect the language of the sentence and always reply in that same language. " +
                "Do not change anything else. Reply only with the corrected sentence. If nothing is wrong, or you cannot improve it, reply OK. " +
                "Never reply with the sentence unchanged. " +
                "If dictionary guesses are given for unknown words, use the best fitting guess.",
        "Example input: I weent to the stroe yesterday.",
        "Example output: I went to the store yesterday.",
        "Example input: Jeg ha r en kat.",
        "Example output: Jeg har en kat.",
        "Example input: I am happy today.",
        "Example output: OK",
    ).joinToString("\n")

    /**
     * Returns the finished sentence at the end of [text] when the text ends
     * with a sentence terminator followed only by whitespace, otherwise null.
     */
    fun extractFinishedSentence(text: String): String? {
        var tail = text.length - 1
        while (tail >= 0 && text[tail].isWhitespace()) tail--
        if (tail < 1) return null

        // Allow a closing quote/bracket right after the terminator
        var end = tail
        while (end >= 0 && text[end] in "\"'\u201d\u2019)]") end--
        if (end < 1) return null

        val last = text[end]
        if (last != '.' && last != '!' && last != '?') return null

        // Ignore "..."
        if (end >= 2 && text[end - 1] == last && text[end - 2] == last) return null

        // Previous sentence boundary (skip single-letter abbreviations like "e.g." / "p.m.")
        var start = 0
        for (j in end - 1 downTo 1) {
            val pc = text[j]
            if ((pc == '.' || pc == '!' || pc == '?') && text[j + 1].isWhitespace()) {
                val singleLetterAbbrev = pc == '.' && text[j - 1].isLetter() &&
                        (j < 2 || !text[j - 2].isLetter())
                if (singleLetterAbbrev) continue
                start = j + 1
                break
            }
        }
        while (start < end && text[start].isWhitespace()) start++

        val sentence = text.substring(start, tail + 1).trim()
        if (sentence.length < 6) return null

        // Require at least two words so a stray dot/space costs nothing
        val words = sentence.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.size < 2) return null

        return sentence
    }

    /**
     * A correction chip is only valid while its sentence is still the text right
     * before the cursor. Once the user types past it, the chip is stale.
     */
    fun isChipStillApplicable(textBeforeCursor: String, original: String): Boolean =
        textBeforeCursor.trimEnd().endsWith(original)

    /** True when the two sentences are equal ignoring case, punctuation and whitespace. */
    fun isSameSentence(a: String, b: String): Boolean {
        fun norm(s: String) = s.lowercase()
            .replace(Regex("[^\\p{L}\\p{N}\\s]+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        return norm(a) == norm(b)
    }

    /** Extracts the sentence the model produced from its raw completion. */
    fun parseModelOutput(raw: String): String? {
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
     * Asks [wordSuggestions] about every word of the sentence and returns the
     * non-empty guesses for unknown words.
     */
    fun dictionaryHints(
        sentence: String,
        wordSuggestions: (String) -> List<String>
    ): Map<String, List<String>> {
        val words = Regex("[\\p{L}]+").findAll(sentence)
            .map { it.value }
            .filter { it.length >= 3 }
            .distinct()
        val out = LinkedHashMap<String, List<String>>()
        for (w in words) {
            val guesses = try {
                wordSuggestions(w)
            } catch (t: Throwable) {
                emptyList()
            }
            if (guesses.isNotEmpty()) out[w] = guesses
        }
        return out
    }

    /** Replaces every unknown word with its first dictionary guess. */
    fun applyHints(sentence: String, hints: Map<String, List<String>>): String? {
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

    /**
     * Decision for a sentence given the raw model completion and dictionary hints.
     * Returns the corrected sentence to show in the chip, or null when nothing changed.
     */
    fun decideCorrection(
        sentence: String,
        modelOutput: String?,
        hints: Map<String, List<String>> = emptyMap()
    ): String? {
        fun isOk(text: String?) = text != null &&
                text.trim().trimEnd('.', '!', '?').equals("OK", ignoreCase = true)

        var corrected = modelOutput?.let { parseModelOutput(it) }
        val same = corrected == null || isSameSentence(corrected, sentence) || isOk(corrected)
        if (same && hints.isNotEmpty()) {
            corrected = applyHints(sentence, hints)
        }
        if (corrected != null && !isSameSentence(corrected, sentence) && !isOk(corrected)) {
            return corrected
        }
        return null
    }

    /**
     * Short label for the correction chip: only the changed words when possible
     * ("kundersrten → kunde"), otherwise a shortened corrected sentence.
     * Long sentences squeezed into the single-line strip become unreadable.
     */
    fun chipLabel(original: String, corrected: String, maxLen: Int = 34): String {
        val a = original.trim().split(Regex("\\s+"))
        val b = corrected.trim().split(Regex("\\s+"))
        fun core(w: String) = w.trim { !it.isLetterOrDigit() }
        if (a.size == b.size) {
            val diffs = a.indices
                .filter { core(a[it]) != core(b[it]) }
                .map { core(a[it]) to core(b[it]) }
            if (diffs.size in 1..2 && diffs.all { it.first.isNotEmpty() && it.second.isNotEmpty() }) {
                val label = diffs.joinToString("  ·  ") { (was, now) -> "${clip(was, 16)} → ${clip(now, 16)}" }
                if (label.length <= maxLen * 2) return label
            }
        }
        val t = corrected.trim()
        return if (t.length <= maxLen) t else t.take(maxLen - 1).trimEnd() + "…"
    }

    private fun clip(s: String, n: Int) = if (s.length <= n) s else s.take(n - 1) + "…"

    /** Human readable name for a language tag, e.g. "da" -> "Danish (da)". */
    fun languagePromptName(languageTag: String): String {
        val tag = languageTag.trim()
        val name = try {
            java.util.Locale.forLanguageTag(tag).getDisplayLanguage(java.util.Locale.ENGLISH)
        } catch (t: Throwable) {
            ""
        }
        return if (name.isBlank() || name.equals(tag, ignoreCase = true)) tag else "$name ($tag)"
    }

    /**
     * Builds the Qwen chat prompt with thinking disabled.
     * [languageTag] is the keyboard's currently selected language (from long-press space /
     * subtype) and is given to the model as a hint so short sentences keep that language.
     */
    fun buildPrompt(
        sentence: String,
        hints: Map<String, List<String>> = emptyMap(),
        languageTag: String? = null
    ): String {
        var user = sentence
        if (hints.isNotEmpty()) {
            user += "\nDictionary guesses for unknown words: " +
                    hints.entries.joinToString("; ") { (word, cands) -> "$word -> ${cands.joinToString(", ")}" }
        }
        val languageHint = languageTag?.takeIf { it.isNotBlank() }?.let {
            "\nThe keyboard is currently set to: " + languagePromptName(it) +
                    ". Prefer this language when the sentence is ambiguous."
        } ?: ""
        return "<|im_start|>system\n" + SYSTEM_PROMPT + languageHint + "<|im_end|>\n" +
                "<|im_start|>user\n" + user + "<|im_end|>\n" +
                "<|im_start|>assistant\n\n\n" + "</think>\n\n"
    }
}
