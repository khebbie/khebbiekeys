package org.futo.inputmethod.v2keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Validates that the Khebbie 9 layout YAML parses and has the intended shape. */
class Khebbie9LayoutTest {
    private fun load(): Keyboard {
        val file = File(System.getenv("KHEBBIE_LAYOUT_YAML")
            ?: "java/assets/layouts/Default/khebbie9.yaml")
        return parseKeyboardYamlString(file.readText(Charsets.UTF_8))
    }

    @Test fun parsesWithExpectedName() {
        val kb = load()
        assertEquals("Khebbie 9", kb.name)
        assertEquals(NumberRowMode.AlwaysDisabled, kb.numberRowMode)
    }

    @Test fun letterRowsAreNineNineEight() {
        val rows = load().getEffectiveRows(0)
        val letterRows = rows.filter { it.isLetterRow }
        assertEquals(3, letterRows.size)
        assertEquals(listOf(9, 9, 8), letterRows.map { it.keys.size })
        assertEquals(
            listOf("q", "w", "e", "r", "t", "y", "u", "i", "o"),
            letterRows[0].keys.map { (it as BaseKey).spec }
        )
        assertEquals(
            listOf("a", "s", "d", "f", "g", "h", "j", "k", "l"),
            letterRows[1].keys.map { (it as BaseKey).spec }
        )
        assertEquals(
            listOf("z", "x", "c", "v", "b", "n", "m", "p"),
            letterRows[2].keys.map { (it as BaseKey).spec }
        )
    }

    @Test fun bottomRowHasFiveKeys() {
        val rows = load().getEffectiveRows(0)
        val bottom = rows.last()
        assertTrue(bottom.isBottomRow)
        assertEquals(5, bottom.keys.size)
    }

    @Test fun hasLayerTwoAltPage() {
        val kb = load()
        assertEquals(1, kb.altPages.size)
        val altRows = kb.altPages[0]
        assertEquals(4, altRows.size)
        val altLetters = altRows.filter { it.isLetterRow }
        assertEquals(3, altLetters.size)
        assertEquals(listOf(9, 9, 9), altLetters.map { it.keys.size })
        val altTexts = altLetters.flatMap { r -> r.keys.map { (it as BaseKey).spec } }
        assertTrue(altTexts.containsAll(listOf("æ", "ø", "å", "´", "`", "¨", "^", "~")))
        assertTrue(altTexts.containsAll(listOf("1", "9", "0")))
        assertTrue(altRows.last().isBottomRow)
        assertEquals(5, altRows.last().keys.size)
    }

    @Test fun widthsAreDeclared() {
        val kb = load()
        assertNotNull(kb.overrideWidths[KeyWidth.Custom1])
        assertNotNull(kb.overrideWidths[KeyWidth.Custom2])
        // bottom row widths must not sum to exactly 1.0 or float rounding overflows the row;
        // the delete key uses Grow to absorb the remainder instead
        val bottom = kb.getEffectiveRows(0).last()
        assertEquals(KeyWidth.Grow, (bottom.keys.last() as DeleteKey).attributes.width)
    }
}
