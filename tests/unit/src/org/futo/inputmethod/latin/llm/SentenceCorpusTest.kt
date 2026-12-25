package org.futo.inputmethod.latin.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * Corpus test: runs 60 English and Danish sentences (50 with fat-finger typos,
 * 10 already correct) through the real local model and checks the accuracy.
 *
 * Skipped unless the model and the host runner exist (see ModelSentenceTest).
 */
class SentenceCorpusTest {

    private lateinit var model: File
    private lateinit var runner: File
    private lateinit var corpus: File

    @Before fun setUp() {
        model = File(System.getenv("KHEBBIE_LLM_MODEL") ?: "/tmp/khebbie_llm.gguf")
        runner = File(System.getenv("KHEBBIE_LLM_RUNNER") ?: "/tmp/khebbie-llama-host/llama_prompt_runner")
        corpus = File(System.getenv("KHEBBIE_SENTENCE_CORPUS")
            ?: "tools/khebbiekeys-tests/data/sentence_cases.tsv")
        assumeTrue("model not present: $model", model.isFile && model.length() > 1_000_000)
        assumeTrue("runner not present: $runner", runner.isFile && runner.canExecute())
        assumeTrue("corpus not present: ${corpus.absolutePath}", corpus.isFile)
    }

    private fun complete(prompt: String): String {
        val errFile = File.createTempFile("khebbie-llm", ".err")
        val p = ProcessBuilder(runner.absolutePath, model.absolutePath, "32")
            .redirectError(errFile)
            .start()
        p.outputStream.use { it.write(prompt.toByteArray(Charsets.UTF_8)) }
        val out = p.inputStream.readBytes().toString(Charsets.UTF_8)
        val rc = p.waitFor()
        errFile.delete()
        if (rc != 0) throw RuntimeException("runner failed rc=$rc")
        return out
    }

    private fun norm(s: String) = s.lowercase()
        .replace(Regex("[^\\p{L}\\p{N}\\s]+"), "")
        .replace(Regex("\\s+"), " ")
        .trim()

    @Test fun corpusAccuracy() {
        val lines = corpus.readLines(Charsets.UTF_8).drop(1).filter { it.isNotBlank() }
        assertEquals("corpus should have 60 cases", 60, lines.size)
        // Approximate dictionary: every word that appears in a clean/expected sentence is a known word
        val vocab = lines.flatMap { it.split('\t')[2].ifEmpty { it.split('\t')[1] }.lowercase()
            .split(Regex("[^\\p{L}]+")).filter { it.isNotBlank() } }.toSet()

        var typoTotal = 0
        var typoFixed = 0
        var cleanTotal = 0
        var cleanUnchanged = 0
        val failures = StringBuilder()

        for (line in lines) {
            val parts = line.split('\t')
            val lang = parts[0]
            val input = parts[1]
            val expected = parts.getOrElse(2) { "" }

            val wordSuggestions: (String) -> List<String> = { w ->
                if (w.lowercase() in vocab) emptyList() else listOf("?")
            }
            val hints = CorrectionCore.dictionaryHints(input, wordSuggestions)
            val raw = complete(CorrectionCore.buildPrompt(input, hints))
            val result = CorrectionCore.decideCorrection(input, raw, hints) { w -> wordSuggestions(w).isNotEmpty() }

            if (expected.isEmpty()) {
                cleanTotal++
                if (result == null) {
                    cleanUnchanged++
                } else {
                    failures.append("clean [$lang] '$input' -> unexpected chip '$result'\n")
                }
            } else {
                typoTotal++
                if (result != null && norm(result) == norm(expected)) {
                    typoFixed++
                } else {
                    failures.append("typo  [$lang] '$input' expected '$expected' got '${result ?: "no chip"}'\n")
                }
            }
        }

        val typoRate = typoFixed.toDouble() / typoTotal
        val cleanRate = cleanUnchanged.toDouble() / cleanTotal
        println("SentenceCorpusTest: typos $typoFixed/$typoTotal (${"%.0f".format(typoRate * 100)}%), clean $cleanUnchanged/$cleanTotal unchanged")
        if (failures.isNotEmpty()) println(failures.toString())

        assertTrue("typo correction rate too low: $typoFixed/$typoTotal", typoRate >= 0.5)
        assertTrue("clean sentence no-chip rate too low: $cleanUnchanged/$cleanTotal", cleanRate >= 0.8)
    }
}
