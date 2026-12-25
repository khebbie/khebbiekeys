package org.futo.inputmethod.latin.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * Sentence-level tests that load the real small model (Qwen3.5-0.8B) through the
 * host llama.cpp runner. Skipped unless both files exist:
 *   KHEBBIE_LLM_MODEL=/path/to/khebbie_llm.gguf
 *   KHEBBIE_LLM_RUNNER=/path/to/llama_prompt_runner
 */
class ModelSentenceTest {

    private lateinit var model: File
    private lateinit var runner: File

    @Before fun setUp() {
        model = File(System.getenv("KHEBBIE_LLM_MODEL") ?: "/tmp/khebbie_llm.gguf")
        runner = File(System.getenv("KHEBBIE_LLM_RUNNER") ?: "/tmp/khebbie-llama-host/llama_prompt_runner")
        assumeTrue("model not present: $model", model.isFile && model.length() > 1_000_000)
        assumeTrue("runner not present: $runner", runner.isFile && runner.canExecute())
    }

    private fun complete(prompt: String): String {
        val errFile = File.createTempFile("khebbie-llm", ".err")
        val p = ProcessBuilder(runner.absolutePath, model.absolutePath, "32")
            .redirectError(errFile)
            .start()
        p.outputStream.use { it.write(prompt.toByteArray(Charsets.UTF_8)) }
        val out = p.inputStream.readBytes().toString(Charsets.UTF_8)
        val rc = p.waitFor()
        val err = errFile.readText()
        errFile.delete()
        if (rc != 0) throw RuntimeException("runner failed rc=$rc: $err")
        return out
    }

    /** Full pipeline as SentenceCorrector runs it. */
    private fun runPipeline(
        sentence: String,
        wordSuggestions: (String) -> List<String> = { emptyList() }
    ): String? {
        val hints = CorrectionCore.dictionaryHints(sentence, wordSuggestions)
        val raw = complete(CorrectionCore.buildPrompt(sentence, hints))
        return CorrectionCore.decideCorrection(sentence, raw, hints) { w -> wordSuggestions(w).isNotEmpty() }
    }

    @Test fun correctsEnglishTypos() {
        assertEquals(
            "I went to the store yesterday.",
            runPipeline("I weent to the stroe yesterday.") { w ->
                when (w) { "weent" -> listOf("went"); "stroe" -> listOf("store"); else -> emptyList() }
            }
        )
    }

    @Test fun correctsEnglishWrongSpacing() {
        assertEquals(
            "I am here at the moment.",
            runPipeline("I am hre at the mment.") { w ->
                when (w) { "hre" -> listOf("here"); "mment" -> listOf("moment"); else -> emptyList() }
            }
        )
    }

    @Test fun correctsDanishTypos() {
        assertEquals(
            "Jeg har en kat.",
            runPipeline("Jeg ha r en kat.") { w ->
                if (w == "ha") listOf("har") else emptyList()
            }
        )
    }

    @Test fun leavesCorrectSentenceAlone() {
        assertNull(runPipeline("Today is a nice day."))
    }

    @Test fun leavesCorrectDanishSentenceAlone() {
        assertNull(runPipeline("Jeg har en kat."))
    }

    @Test fun usesDictionaryHintsForUnknownWord() {
        val result = runPipeline("See you by the kundersrten.") { w ->
            if (w == "kundersrten") listOf("kunde", "kunder", "kunders") else emptyList()
        }
        assertNotNull(result)
        assertTrue("got: $result", result!!.startsWith("See you by the "))
        assertTrue("got: $result", !result.contains("kundersrten"))
    }

    @Test fun worksOnLastSentenceOfText() {
        val text = "That was fine. I weent to the stroe yesterday."
        val sentence = CorrectionCore.extractFinishedSentence(text)!!
        assertEquals("I weent to the stroe yesterday.", sentence)
        assertEquals("I went to the store yesterday.", runPipeline(sentence) { w ->
            when (w) { "weent" -> listOf("went"); "stroe" -> listOf("store"); else -> emptyList() }
        })
    }

    @Test fun correctsSecondSentenceTypedAfterFirst() {
        assertEquals("I went to the store yesterday.", runPipeline("I weent to the stroe yesterday.") { w ->
            when (w) { "weent" -> listOf("went"); "stroe" -> listOf("store"); else -> emptyList() }
        })
        assertEquals("I am here at the moment.", runPipeline("I am hre at the mment.") { w ->
            when (w) { "hre" -> listOf("here"); "mment" -> listOf("moment"); else -> emptyList() }
        })
        // second sentence of a longer text is the one that gets analysed
        val text = "The cat is sleeping on the sofa. I weent to the stroe yesterday."
        val second = CorrectionCore.extractFinishedSentence(text)!!
        assertEquals("I weent to the stroe yesterday.", second)
        assertEquals("I went to the store yesterday.", runPipeline(second) { w ->
            when (w) { "weent" -> listOf("went"); "stroe" -> listOf("store"); else -> emptyList() }
        })
    }

    @Test fun keepsDanishLanguage() {
        val result = runPipeline("jeg komme r ud til bøtnehav en.") { w ->
            if (w == "komme") listOf("kommer") else emptyList()
        }
        assertNotNull(result)
        assertTrue("got: $result", result!!.lowercase().contains("jeg"))
        assertTrue("got: $result", result.lowercase().contains("kommer"))
    }
}
