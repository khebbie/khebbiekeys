package org.futo.inputmethod.latin.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure JVM unit tests for the sentence-correction logic (no Android needed). */
class CorrectionCoreTest {

    // ---------------------------------------------------------------
    // extractFinishedSentence: sentences
    // ---------------------------------------------------------------

    @Test fun chipLabelShowsOnlyChangedWord() {
        assertEquals(
            "kundersrten → kunde",
            CorrectionCore.chipLabel("See you by the kundersrten.", "See you by the kunde.")
        )
        assertEquals(
            "hre → here",
            CorrectionCore.chipLabel("I am hre.", "I am here.")
        )
    }

    @Test fun chipLabelShowsTwoChangedWords() {
        assertEquals(
            "hre → here  ·  mment → moment",
            CorrectionCore.chipLabel("I am hre at the mment.", "I am here at the moment.")
        )
    }

    @Test fun chipLabelShortensLongCorrectedSentence() {
        val orig = "This is a very long sentence that will not fit into the tiny suggestion strip at all."
        val corr = "This is a very long sentence that will not fit into the tiny suggestion strip at all?"
        val label = CorrectionCore.chipLabel(orig, corr)
        assertTrue(label.length <= 34)
        assertTrue(label.endsWith("…"))
    }

    @Test fun chipLabelKeepsShortSentence() {
        assertEquals("her → here", CorrectionCore.chipLabel("I am her.", "I am here."))
        assertEquals("okay → here", CorrectionCore.chipLabel("I am okay.", "I am here."))
    }

    @Test fun sentenceSimplePeriod() {
        assertEquals("I am here.", CorrectionCore.extractFinishedSentence("I am here."))
    }

    @Test fun sentenceTrailingSpace() {
        assertEquals("I am here.", CorrectionCore.extractFinishedSentence("I am here. "))
    }

    @Test fun sentenceTrailingSpacesAndNewlines() {
        assertEquals("I am here!", CorrectionCore.extractFinishedSentence("I am here!  \n\t "))
    }

    @Test fun sentenceQuestionMark() {
        assertEquals("Are you there today?", CorrectionCore.extractFinishedSentence("Are you there today?"))
    }

    @Test fun sentenceReturnsOnlyLastOfMany() {
        assertEquals(
            "Second sentence is here.",
            CorrectionCore.extractFinishedSentence("First sentence is here. Second sentence is here.")
        )
    }

    @Test fun sentenceReturnsLastOfThree() {
        assertEquals(
            "The third one is here!",
            CorrectionCore.extractFinishedSentence("One is here. Two is here. The third one is here!")
        )
    }

    @Test fun sentenceMixedTerminators() {
        assertEquals(
            "What did you say?",
            CorrectionCore.extractFinishedSentence("I am here. What did you say?")
        )
    }

    @Test fun sentenceWithLeadingWhitespace() {
        assertEquals("I am here.", CorrectionCore.extractFinishedSentence("   I am here."))
    }

    @Test fun sentenceWithMultipleInnerSpaces() {
        assertEquals("I  am   here.", CorrectionCore.extractFinishedSentence("I  am   here."))
    }

    @Test fun sentenceDanishCharacters() {
        assertEquals("Jeg er her nu.", CorrectionCore.extractFinishedSentence("Jeg er her nu."))
        assertEquals("Åh nej det er sket.", CorrectionCore.extractFinishedSentence("Åh nej det er sket."))
    }

    @Test fun sentenceContainsEmoji() {
        assertEquals(
            "I am happy 😀 today.",
            CorrectionCore.extractFinishedSentence("I am happy 😀 today.")
        )
    }

    @Test fun sentenceContainsQuotes() {
        assertEquals(
            "He said \"I am fine.\"",
            CorrectionCore.extractFinishedSentence("He said \"I am fine.\"")
        )
    }

    @Test fun sentenceContainsDecimalNumber() {
        assertEquals(
            "3.14 is pi here.",
            CorrectionCore.extractFinishedSentence("3.14 is pi here.")
        )
    }

    @Test fun sentenceContainsAbbreviationInside() {
        assertEquals(
            "This is e.g. a test.",
            CorrectionCore.extractFinishedSentence("This is e.g. a test.")
        )
    }

    // ---------------------------------------------------------------
    // extractFinishedSentence: things that must NOT trigger
    // ---------------------------------------------------------------

    @Test fun noTerminatorReturnsNull() {
        assertNull(CorrectionCore.extractFinishedSentence("I am here but no period"))
    }

    @Test fun emptyTextReturnsNull() {
        assertNull(CorrectionCore.extractFinishedSentence(""))
    }

    @Test fun whitespaceOnlyReturnsNull() {
        assertNull(CorrectionCore.extractFinishedSentence("   \n\t "))
    }

    @Test fun singleDotReturnsNull() {
        assertNull(CorrectionCore.extractFinishedSentence("."))
    }

    @Test fun twoWordSentenceIsAccepted() {
        assertEquals("Hi there.", CorrectionCore.extractFinishedSentence("Hi there."))
        assertEquals("It is.", CorrectionCore.extractFinishedSentence("It is."))
        assertNull(CorrectionCore.extractFinishedSentence("A b."))
    }

    @Test fun singleWordSentenceReturnsNull() {
        assertNull(CorrectionCore.extractFinishedSentence("Hello."))
        assertNull(CorrectionCore.extractFinishedSentence("Okay!"))
    }

    @Test fun tooShortTextReturnsNull() {
        assertNull(CorrectionCore.extractFinishedSentence("Ok."))
        assertNull(CorrectionCore.extractFinishedSentence("I."))
    }

    @Test fun ellipsisReturnsNull() {
        assertNull(CorrectionCore.extractFinishedSentence("I am waiting for you..."))
    }

    @Test fun onlyPunctuationReturnsNull() {
        assertNull(CorrectionCore.extractFinishedSentence("!!! ... ??."))
    }

    @Test fun twoWordSentenceWithTrailingSpaceIsAccepted() {
        assertEquals("Hi there.", CorrectionCore.extractFinishedSentence("Hi there. "))
    }

    @Test fun threeWordSentenceIsAccepted() {
        assertEquals("Yes I am.", CorrectionCore.extractFinishedSentence("Yes I am."))
        assertEquals("A b c.", CorrectionCore.extractFinishedSentence("A b c."))
    }

    @Test fun twoWordsAfterPreviousSentenceAreAccepted() {
        assertEquals(
            "Too short.",
            CorrectionCore.extractFinishedSentence("This is a sentence. Too short.")
        )
    }

    // ---------------------------------------------------------------
    // isChipStillApplicable
    // ---------------------------------------------------------------

    @Test fun chipAppliesAtEndOfText() {
        assertTrue(CorrectionCore.isChipStillApplicable("I am hre.", "I am hre."))
        assertTrue(CorrectionCore.isChipStillApplicable("First one here. I am hre. ", "I am hre."))
        assertTrue(CorrectionCore.isChipStillApplicable("I am hre.\n", "I am hre."))
    }

    @Test fun chipIsStaleAfterTypingOn() {
        assertTrue(!CorrectionCore.isChipStillApplicable("I am hre. See", "I am hre."))
        assertTrue(!CorrectionCore.isChipStillApplicable("I am hre. s", "I am hre."))
    }

    @Test fun chipIsStaleAfterCorrectionApplied() {
        // After applying, the original is no longer in the text
        assertTrue(!CorrectionCore.isChipStillApplicable("I am here. ", "I am hre."))
    }

    @Test fun chipStaysWhileOnlyTrailingSpaceTyped() {
        assertTrue(CorrectionCore.isChipStillApplicable("I am hre.  ", "I am hre."))
    }

    // ---------------------------------------------------------------
    // isSameSentence
    // ---------------------------------------------------------------

    @Test fun sameIgnoringCase() {
        assertTrue(CorrectionCore.isSameSentence("I am here.", "i am here"))
        assertTrue(CorrectionCore.isSameSentence("JEG ER HER", "jeg er her."))
    }

    @Test fun sameIgnoringPunctuation() {
        assertTrue(CorrectionCore.isSameSentence("I am here.", "I am here!"))
        assertTrue(CorrectionCore.isSameSentence("See you. ", "see you"))
        assertTrue(CorrectionCore.isSameSentence("","..."))
    }

    @Test fun sameIgnoringWhitespace() {
        assertTrue(CorrectionCore.isSameSentence("I am here.", "  I   am	here  "))
    }

    @Test fun differentWordsAreNotSame() {
        assertTrue(!CorrectionCore.isSameSentence("I am hre.", "I am here."))
        assertTrue(!CorrectionCore.isSameSentence("Jeg gaar.", "Jeg går."))
    }

    // ---------------------------------------------------------------
    // parseModelOutput
    // ---------------------------------------------------------------

    @Test fun parsePlainSentence() {
        assertEquals("I am here.", CorrectionCore.parseModelOutput("I am here."))
    }

    @Test fun parseOkAnswer() {
        assertEquals("OK", CorrectionCore.parseModelOutput("OK"))
    }

    @Test fun parseStripsThinkBlock() {
        assertEquals(
            "I am here.",
            CorrectionCore.parseModelOutput("Let me think about this.\n</think>\nI am here.")
        )
    }

    @Test fun parseStripsOnlyLastThinkBlock() {
        assertEquals(
            "Jeg har en kat.",
            CorrectionCore.parseModelOutput("first </think> second </think> Jeg har en kat.")
        )
    }

    @Test fun parseStripsQuotes() {
        assertEquals("I went to the store.", CorrectionCore.parseModelOutput("\"I went to the store.\""))
        assertEquals("I went to the store.", CorrectionCore.parseModelOutput("'I went to the store.'"))
        assertEquals("I went to the store.", CorrectionCore.parseModelOutput("“I went to the store.”"))
        assertEquals("I went to the store.", CorrectionCore.parseModelOutput("`I went to the store.`"))
    }

    @Test fun parseTakesFirstLineOnly() {
        assertEquals(
            "I went to the store.",
            CorrectionCore.parseModelOutput("I went to the store.\nExplanation: fixed typo")
        )
    }

    @Test fun parseEmptyReturnsNull() {
        assertNull(CorrectionCore.parseModelOutput(""))
        assertNull(CorrectionCore.parseModelOutput("   "))
        assertNull(CorrectionCore.parseModelOutput("\n\n"))
        assertNull(CorrectionCore.parseModelOutput("</think>"))
        assertNull(CorrectionCore.parseModelOutput("\"\"   "))
    }

    // ---------------------------------------------------------------
    // dictionaryHints
    // ---------------------------------------------------------------

    @Test fun hintsCollectOnlyUnknownWords() {
        val asked = mutableListOf<String>()
        val hints = CorrectionCore.dictionaryHints("I am hre at the mment.") { word ->
            asked += word
            when (word) {
                "hre" -> listOf("her", "here")
                "mment" -> listOf("moment")
                else -> emptyList()
            }
        }
        assertEquals(listOf("hre", "the", "mment"), asked)
        assertEquals(mapOf("hre" to listOf("her", "here"), "mment" to listOf("moment")), hints)
    }

    @Test fun hintsSkipShortWords() {
        val asked = mutableListOf<String>()
        CorrectionCore.dictionaryHints("A b am I to do now.") { w -> asked += w; emptyList() }
        assertEquals(listOf("now"), asked)
    }

    @Test fun hintsDeduplicateRepeatedWords() {
        val asked = mutableListOf<String>()
        CorrectionCore.dictionaryHints("hre hre hre.") { w -> asked += w; listOf("here") }
        assertEquals(listOf("hre"), asked)
    }

    @Test fun hintsSurviveThrowingProvider() {
        val hints = CorrectionCore.dictionaryHints("I am hre at the mment.") { w ->
            if (w == "hre") throw RuntimeException("boom")
            if (w == "mment") listOf("moment") else emptyList()
        }
        assertEquals(mapOf("mment" to listOf("moment")), hints)
    }

    @Test fun hintsDanishSentence() {
        val asked = mutableListOf<String>()
        val hints = CorrectionCore.dictionaryHints("Jeg ha r en kat.") { w ->
            asked += w
            if (w == "kat") listOf("katte", "kats") else emptyList()
        }
        assertEquals(listOf("Jeg", "kat"), asked)
        assertEquals(mapOf("kat" to listOf("katte", "kats")), hints)
    }

    @Test fun hintsIgnoreDigitsAndPunctuation() {
        val asked = mutableListOf<String>()
        CorrectionCore.dictionaryHints("123 abc, def! 456") { w -> asked += w; emptyList() }
        assertEquals(listOf("abc", "def"), asked)
    }

    @Test fun hintsEmptyWhenNoWords() {
        assertTrue(CorrectionCore.dictionaryHints("123 ... 456") { emptyList() }.isEmpty())
    }

    // ---------------------------------------------------------------
    // applyHints
    // ---------------------------------------------------------------

    @Test fun applySingleHint() {
        assertEquals(
            "I am here.",
            CorrectionCore.applyHints("I am hre.", mapOf("hre" to listOf("here")))
        )
    }

    @Test fun applyMultipleHints() {
        assertEquals(
            "I am here at the moment.",
            CorrectionCore.applyHints(
                "I am hre at the mment.",
                mapOf("hre" to listOf("here"), "mment" to listOf("moment"))
            )
        )
    }

    @Test fun applyHintDoesNotTouchSubstrings() {
        assertNull(CorrectionCore.applyHints("I am hrehe.", mapOf("hre" to listOf("here"))))
    }

    @Test fun applyHintReplacesAllOccurrences() {
        assertEquals(
            "here and here.",
            CorrectionCore.applyHints("hre and hre.", mapOf("hre" to listOf("here")))
        )
    }

    @Test fun applyHintReturnsNullWhenNothingMatches() {
        assertNull(CorrectionCore.applyHints("I am here.", mapOf("xyz" to listOf("abc"))))
    }

    @Test fun applyHintIgnoresEmptyCandidateList() {
        assertNull(CorrectionCore.applyHints("I am hre.", mapOf("hre" to emptyList())))
    }

    @Test fun applyHintDanishSentence() {
        assertEquals(
            "Jeg kommer ud til børnehave n.",
            CorrectionCore.applyHints(
                "Jeg kommer ud til bøtnehave n.",
                mapOf("bøtnehave" to listOf("børnehave"))
            )
        )
    }

    @Test fun applyHintKeepsPunctuationAndCase() {
        assertEquals(
            "See you by the kunde.",
            CorrectionCore.applyHints(
                "See you by the kundersrten.",
                mapOf("kundersrten" to listOf("kunde"))
            )
        )
    }

    // ---------------------------------------------------------------
    // decideCorrection: full sentence pipeline
    // ---------------------------------------------------------------

    @Test fun decideUsesModelCorrectionForUnknownWords() {
        val hints = mapOf("hre" to listOf("here"), "mment" to listOf("moment"))
        assertEquals(
            "I am here at the moment.",
            CorrectionCore.decideCorrection("I am hre at the mment.", "I am here at the moment.", hints)
        )
    }

    @Test fun decideRejectsChangesToCorrectlySpelledWords() {
        // "seeping" is a valid word (no dictionary hint) - be conservative and reject
        assertNull(CorrectionCore.decideCorrection("The cat is seeping on the sofa.", "The cat is sleeping on the sofa."))
        // the screenshot case: life/TIK are valid words, no hints -> no chip
        assertNull(CorrectionCore.decideCorrection("Jeg går life op TIK netto.", "Jeg går livet op tikk netto."))
    }

    @Test fun guardKeepsUnknownWordFix() {
        val hints = mapOf("stroe" to listOf("store"))
        assertEquals(
            "I went to the store.",
            CorrectionCore.guardCorrection("I went to the stroe.", "I went to the store.", hints) { false }
        )
    }

    @Test fun guardRevertsAcronym() {
        val hints = mapOf("tik" to listOf("til"))
        assertEquals(
            "Jeg går til TIK netto.",
            CorrectionCore.guardCorrection("Jeg går til TIK netto.", "Jeg går til tikk netto.", hints) { false }
        )
    }

    @Test fun guardRejectsReplacementThatIsNotAWord() {
        val hints = mapOf("life" to listOf("lige"))
        assertEquals(
            "Jeg går life op netto.",
            CorrectionCore.guardCorrection("Jeg går life op netto.", "Jeg går liff op netto.", hints) { w -> w == "liff" }
        )
    }

    @Test fun guardKeepsSpacingFixes() {
        // "ha r" -> "har" changes the word count, always kept
        assertEquals(
            "Jeg har en kat.",
            CorrectionCore.guardCorrection("Jeg ha r en kat.", "Jeg har en kat.", emptyMap()) { false }
        )
    }

    @Test fun guardPartialRevert() {
        val hints = mapOf("weent" to listOf("went"))
        assertEquals(
            "I went to TIK.",
            CorrectionCore.guardCorrection("I weent to TIK.", "I went to tikk.", hints) { w -> w == "tikk" }
        )
    }

    @Test fun decideOkGivesNull() {
        assertNull(CorrectionCore.decideCorrection("Today is a nice day.", "OK"))
    }

    @Test fun decideOkWithPeriodGivesNull() {
        assertNull(CorrectionCore.decideCorrection("Today is a nice day.", "OK."))
    }

    @Test fun decideUnchangedModelGivesNull() {
        assertNull(CorrectionCore.decideCorrection("Today is a nice day.", "Today is a nice day."))
    }

    @Test fun decideUnchangedModelIgnoringPunctuationGivesNull() {
        assertNull(CorrectionCore.decideCorrection("Today is a nice day.", "today is a nice day"))
    }

    @Test fun decideModelFailureWithNoHintsGivesNull() {
        assertNull(CorrectionCore.decideCorrection("I am hre at the mment.", null))
    }

    @Test fun decideFallsBackToHintsWhenModelSaysOk() {
        assertEquals(
            "I am here.",
            CorrectionCore.decideCorrection(
                "I am hre.",
                "OK",
                mapOf("hre" to listOf("here"))
            )
        )
    }

    @Test fun decideFallsBackToHintsWhenModelEchoesInput() {
        assertEquals(
            "I am here.",
            CorrectionCore.decideCorrection(
                "I am hre.",
                "I am hre.",
                mapOf("hre" to listOf("here"))
            )
        )
    }

    @Test fun decideFallsBackToHintsWhenModelFails() {
        assertEquals(
            "I am here.",
            CorrectionCore.decideCorrection(
                "I am hre.",
                null,
                mapOf("hre" to listOf("here"))
            )
        )
    }

    @Test fun decidePrefersModelOverHints() {
        assertEquals(
            "I am here right now.",
            CorrectionCore.decideCorrection(
                "I am hre right now.",
                "I am here right now.",
                mapOf("hre" to listOf("her"))
            )
        )
    }

    @Test fun decideHandlesQuotedModelOutput() {
        assertEquals(
            "Jeg har en kat.",
            CorrectionCore.decideCorrection("Jeg ha r en kat.", "\"Jeg har en kat.\"")
        )
    }

    @Test fun decideHandlesThinkBlockOutput() {
        assertEquals(
            "Jeg har en kat.",
            CorrectionCore.decideCorrection("Jeg ha r en kat.", "hmm let me think\n</think>\nJeg har en kat.")
        )
    }

    @Test fun decideHintsOnlyAfterOkWithKeepCase() {
        assertEquals(
            "See you by the kunde.",
            CorrectionCore.decideCorrection(
                "See you by the kundersrten.",
                "OK",
                mapOf("kundersrten" to listOf("kunde", "kunder"))
            )
        )
    }

    // ---------------------------------------------------------------
    // selectable per-change suggestions
    // ---------------------------------------------------------------

    @Test fun sentenceChangesSplitsWordChanges() {
        val changes = CorrectionCore.sentenceChanges("I am hre at the mment.", "I am here at the moment.")
        assertEquals(2, changes.size)
        assertEquals(CorrectionCore.SentenceChange("hre", "here", true), changes[0])
        assertEquals(CorrectionCore.SentenceChange("mment", "moment", true), changes[1])
    }

    @Test fun sentenceChangesWholeSentenceForSpacingFix() {
        val changes = CorrectionCore.sentenceChanges("Jeg ha r en kat.", "Jeg har en kat.")
        assertEquals(1, changes.size)
        assertEquals(false, changes[0].isWord)
        assertEquals("Jeg ha r en kat.", changes[0].old)
        assertEquals("Jeg har en kat.", changes[0].new)
    }

    @Test fun applySingleWordChangeKeepsOthers() {
        val s = "I am hre at the mment."
        assertEquals("I am here at the mment.", CorrectionCore.applyChange(s, CorrectionCore.SentenceChange("hre", "here", true)))
        assertEquals("I am hre at the moment.", CorrectionCore.applyChange(s, CorrectionCore.SentenceChange("mment", "moment", true)))
    }

    @Test fun applyWholeSentenceChange() {
        assertEquals(
            "Jeg har en kat.",
            CorrectionCore.applyChange("Jeg ha r en kat.", CorrectionCore.SentenceChange("Jeg ha r en kat.", "Jeg har en kat.", false))
        )
    }

    @Test fun afterApplyingChangeRemovesSelectedSuggestion() {
        val sentence = "I am hre at the mment."
        val changes = CorrectionCore.sentenceChanges(sentence, "I am here at the moment.")
        val first = CorrectionCore.afterApplyingChange(sentence, changes, 0)!!
        assertEquals("I am here at the mment.", first.first)
        assertEquals(listOf(CorrectionCore.SentenceChange("mment", "moment", true)), first.second)

        val second = CorrectionCore.afterApplyingChange(first.first, first.second, 0)!!
        assertEquals("I am here at the moment.", second.first)
        assertTrue(second.second.isEmpty())
    }

    @Test fun afterApplyingChangeRejectsUnknownIndexOrNoop() {
        val sentence = "I am here."
        assertNull(CorrectionCore.afterApplyingChange(sentence, emptyList(), 0))
        assertNull(CorrectionCore.afterApplyingChange(sentence, listOf(CorrectionCore.SentenceChange("xyz", "abc", true)), 0))
    }

    @Test fun changeLabels() {
        assertEquals("hre → here", CorrectionCore.changeLabel(CorrectionCore.SentenceChange("hre", "here", true)))
        assertEquals(
            "Jeg har en kat.",
            CorrectionCore.changeLabel(CorrectionCore.SentenceChange("Jeg ha r en kat.", "Jeg har en kat.", false))
        )
        val long = CorrectionCore.SentenceChange("a", "This is a very long corrected sentence that will not fit", false)
        assertTrue(CorrectionCore.changeLabel(long).length <= 34)
    }

    // ---------------------------------------------------------------
    // buildPrompt
    // ---------------------------------------------------------------

    @Test fun promptContainsSystemAndSentence() {
        val p = CorrectionCore.buildPrompt("I am hre at the mment.")
        assertTrue(p.contains(CorrectionCore.SYSTEM_PROMPT))
        assertTrue(p.contains("<|im_start|>system\n"))
        assertTrue(p.contains("<|im_start|>user\nI am hre at the mment.<|im_end|>"))
        assertTrue(p.contains("<|im_start|>assistant\n\n\n</think>\n\n"))
        assertTrue(!p.contains("Dictionary guesses"))
    }

    @Test fun promptContainsExamples() {
        val p = CorrectionCore.buildPrompt("Test sentence here.")
        assertTrue(p.contains("I weent to the stroe yesterday."))
        assertTrue(p.contains("Jeg ha r en kat."))
        assertTrue(p.contains("I am happy today."))
    }

    @Test fun promptWithHintsContainsDictionaryLine() {
        val p = CorrectionCore.buildPrompt(
            "See you by the kundersrten.",
            mapOf("kundersrten" to listOf("kunde", "kunder"))
        )
        assertTrue(
            p.contains(
                "See you by the kundersrten.\nDictionary guesses for unknown words: kundersrten -> kunde, kunder<|im_end|>"
            )
        )
    }

    @Test fun promptWithMultipleHintsJoinsWithSemicolon() {
        val p = CorrectionCore.buildPrompt(
            "I am hre at the mment.",
            linkedMapOf("hre" to listOf("her", "here"), "mment" to listOf("moment"))
        )
        assertTrue(p.contains("hre -> her, here; mment -> moment"))
    }

    @Test fun promptWithoutLanguageHasNoLanguageHint() {
        val p = CorrectionCore.buildPrompt("I am hre.")
        assertTrue(!p.contains("keyboard is currently set to"))
    }

    @Test fun promptWithLanguageIncludesHintInSystemMessage() {
        val p = CorrectionCore.buildPrompt("jeg ha r en kat.", languageTag = "da")
        assertTrue(p.contains("The keyboard is currently set to: Danish (da)."))
        assertTrue(p.contains("Prefer this language when the sentence is ambiguous."))
        // hint is inside the system message, before <|im_end|>
        val sysEnd = p.indexOf("<|im_end|>")
        assertTrue(p.indexOf("keyboard is currently set to") < sysEnd)
    }

    @Test fun languagePromptNameFormatsTags() {
        assertEquals("Danish (da)", CorrectionCore.languagePromptName("da"))
        assertEquals("English (en)", CorrectionCore.languagePromptName("en"))
        assertEquals("Danish (da-DK)", CorrectionCore.languagePromptName("da-DK"))
        assertEquals("zz", CorrectionCore.languagePromptName("zz"))
    }

    @Test fun promptDisablesThinking() {
        val p = CorrectionCore.buildPrompt("Test sentence here.")
        assertTrue(p.trimEnd().endsWith("</think>"))
    }

    @Test fun systemPromptProtectsCorrectWordsNamesAndAcronyms() {
        assertTrue(CorrectionCore.SYSTEM_PROMPT.contains("same language"))
        assertTrue(CorrectionCore.SYSTEM_PROMPT.contains("clearly misspelled"))
        assertTrue(CorrectionCore.SYSTEM_PROMPT.contains("proper nouns"))
        assertTrue(CorrectionCore.SYSTEM_PROMPT.contains("uppercase abbreviations"))
        assertTrue(CorrectionCore.SYSTEM_PROMPT.contains("Vi mødes hos TIK i aften."))
        assertEquals(32, CorrectionCore.MAX_TOKENS)
    }
}
