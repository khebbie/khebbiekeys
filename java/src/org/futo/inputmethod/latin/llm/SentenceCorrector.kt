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

data class PendingCorrection(
    /** The sentence as it currently reads in the editor (updated after each chosen change). */
    val sentence: String,
    /** Remaining selectable changes; the chip disappears when empty. */
    val changes: List<CorrectionCore.SentenceChange>,
)

/**
 * Android glue around [CorrectionCore]: loads the local model through JNI,
 * runs it on a background thread and exposes the pending correction as state.
 */
object SentenceCorrector {
    private const val TAG = "SentenceCorrector"

    val pending = mutableStateOf<PendingCorrection?>(null)
    val busy = mutableStateOf(false)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private val mainHandler = Handler(Looper.getMainLooper())

    private var handle: Long = 0L
    private var loadFailed = false
    private var lastCheckedSentence: String? = null

    /** Incremented for every new check; results from older checks are dropped. */
    private var generation = 0

    /** Latest text before the cursor, used to drop results the user has typed past. */
    @Volatile
    private var lastText: String = ""

    fun modelFile(context: Context): File? {
        val candidates = listOfNotNull(
            context.getExternalFilesDir(null)?.resolve(CorrectionCore.MODEL_FILE_NAME),
            File(context.filesDir, CorrectionCore.MODEL_FILE_NAME),
        )
        return candidates.firstOrNull { it.isFile && it.length() > 1_000_000L }
    }

    fun isAvailable(context: Context): Boolean = modelFile(context) != null

    fun onTextCommitted(
        context: Context,
        textBeforeCursor: CharSequence?,
        wordSuggestions: (String) -> List<String> = { emptyList() },
        languageTag: String? = null
    ) {
        if (textBeforeCursor == null) return
        val text = textBeforeCursor.toString()
        lastText = text

        // Drop a chip whose sentence the user has typed past
        val shown = pending.value
        if (shown != null && !CorrectionCore.isChipStillApplicable(text, shown.sentence)) {
            mainHandler.post { pending.value = null }
        }

        val sentence = CorrectionCore.extractFinishedSentence(text) ?: return
        if (sentence == lastCheckedSentence) return
        if (!isAvailable(context)) return

        lastCheckedSentence = sentence
        val ctx = context.applicationContext
        val hints = CorrectionCore.dictionaryHints(sentence, wordSuggestions)
        if (hints.isNotEmpty()) Log.i(TAG, "dictionary hints: $hints")

        val gen = ++generation
        mainHandler.post {
            pending.value = null
            busy.value = true
        }

        scope.launch {
            val modelOutput = try {
                correctSentence(ctx, sentence, hints, languageTag)
            } catch (t: Throwable) {
                Log.e(TAG, "correction failed", t)
                null
            }

            // Drop results superseded by a newer check or typed past by the user
            if (gen != generation) {
                Log.i(TAG, "dropped stale result for: $sentence")
                return@launch
            }
            if (!CorrectionCore.isChipStillApplicable(lastText, sentence)) {
                Log.i(TAG, "dropped result, user typed on: $sentence")
                mainHandler.post { busy.value = false }
                return@launch
            }

            val corrected = CorrectionCore.decideCorrection(
                sentence,
                modelOutput,
                hints,
                isUnknownWord = { w -> wordSuggestions(w).isNotEmpty() }
            )
            if (corrected != null) {
                val changes = CorrectionCore.sentenceChanges(sentence, corrected)
                if (changes.isNotEmpty()) {
                    mainHandler.post {
                        pending.value = PendingCorrection(sentence, changes)
                    }
                }
            }
            mainHandler.post {
                busy.value = false
            }
        }
    }

    /**
     * One selectable suggestion was applied: remove it from the chip and keep the rest.
     * When no suggestions remain the chip disappears.
     */
    fun onSuggestionApplied(newSentence: String, remaining: List<CorrectionCore.SentenceChange>) {
        generation++
        lastCheckedSentence = newSentence
        busy.value = false
        pending.value = if (remaining.isEmpty()) null else PendingCorrection(newSentence, remaining)
    }

    private fun ensureModel(context: Context): Long {
        if (handle != 0L) return handle
        if (loadFailed) return 0L

        val file = modelFile(context)
        if (file == null) return 0L

        try {
            val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, CorrectionCore.N_THREADS)
            val h = KhebbieLlm.nativeLoad(file.absolutePath, CorrectionCore.N_CTX, threads)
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

    private fun correctSentence(
        context: Context,
        sentence: String,
        hints: Map<String, List<String>>,
        languageTag: String?
    ): String? {
        val h = ensureModel(context)
        if (h == 0L) return null

        val started = System.currentTimeMillis()
        val raw = KhebbieLlm.nativeGenerate(
            h,
            CorrectionCore.buildPrompt(sentence, hints, languageTag),
            CorrectionCore.MAX_TOKENS
        ) ?: return null
        Log.i(TAG, "generated in ${System.currentTimeMillis() - started} ms: $raw")
        return CorrectionCore.parseModelOutput(raw)
    }
}
