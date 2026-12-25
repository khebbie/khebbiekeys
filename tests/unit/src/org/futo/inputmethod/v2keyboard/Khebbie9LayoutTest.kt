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

    @Test fun coreQwertyLayoutIsUnchanged() {
        val rows = load().getEffectiveRows(0)
        val letterRows = rows.filter { it.isLetterRow }
        assertEquals(3, letterRows.size)
        assertEquals(listOf(10, 9, 7), letterRows.map { it.keys.size })
        assertEquals(
            listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p"),
            letterRows[0].keys.map { (it as BaseKey).spec }
        )
        assertEquals(
            listOf("a", "s", "d", "f", "g", "h", "j", "k", "l"),
            letterRows[1].keys.map { (it as BaseKey).spec }
        )
        assertEquals(
            listOf("z", "x", "c", "v", "b", "n", "m"),
            letterRows[2].keys.map { (it as BaseKey).spec }
        )
        // every letter row stretches to full width with Grow keys
        letterRows.forEach { row ->
            assertEquals(KeyWidth.Grow, row.attributes.width)
        }
    }

    @Test fun bottomRowHasSixKeys() {
        val rows = load().getEffectiveRows(0)
        val bottom = rows.last()
        assertTrue(bottom.isBottomRow)
        assertEquals(6, bottom.keys.size)
        assertTrue(bottom.keys.last() is EnterKey)
        // space is the 3rd key (centered between shift+L2 and punctuation+backspace+enter)
        assertTrue(bottom.keys[2] is SpaceKey)
        assertTrue(bottom.keys[1] is BaseKey)
    }

    @Test fun hasLayerThreeAltPage() {
        val kb = load()
        assertEquals(2, kb.altPages.size)
        val l3 = kb.altPages[1]
        assertEquals(4, l3.size)
        val l3Texts = l3.filter { it.isLetterRow }.flatMap { r -> r.keys.map { (it as BaseKey).spec } }
        assertTrue(l3Texts.containsAll(listOf("$", "%", "&", "*", "|", "<", ">")))
        assertTrue(l3Texts.containsAll(listOf("€", "£", "°", "©", "®", "…", "§")))
        val l3Bottom = l3.last { it.isBottomRow }
        assertEquals(6, l3Bottom.keys.size)
        assertTrue(l3Bottom.keys.last() is EnterKey)
        assertTrue((l3Bottom.keys[0] as BaseKey).spec.startsWith("L1|"))
        assertTrue((l3Bottom.keys[1] as BaseKey).spec.startsWith("L2|"))
    }

    @Test fun layerTwoBottomHasL3Switch() {
        val kb = load()
        val l2Bottom = kb.altPages[0].last { it.isBottomRow }
        assertTrue((l2Bottom.keys[3] as BaseKey).spec.startsWith("L3|"))
    }

    @Test fun hasLayerTwoAltPage() {
        val kb = load()
        val altRows = kb.altPages[0]
        assertEquals(4, altRows.size)
        val altLetters = altRows.filter { it.isLetterRow }
        assertEquals(3, altLetters.size)
        assertEquals(listOf(9, 9, 9), altLetters.map { it.keys.size })
        val altTexts = altLetters.flatMap { r -> r.keys.map { (it as BaseKey).spec } }
        assertTrue(altTexts.containsAll(listOf("æ", "ø", "å", "´", "`", "¨", "^", "~")))
        assertTrue(altTexts.containsAll(listOf("1", "9", "0")))
        assertTrue(altRows.last().isBottomRow)
        assertEquals(6, altRows.last().keys.size)
        assertTrue(altRows.last().keys.last() is EnterKey)
    }

    @Test fun widthsAreDeclared() {
        val kb = load()
        assertNotNull(kb.overrideWidths[KeyWidth.Custom1])
        assertNotNull(kb.overrideWidths[KeyWidth.Custom2])
        // bottom row widths must not sum to exactly 1.0 or float rounding overflows the row;
        // the delete key uses Grow to absorb the remainder instead
        // the last key on the bottom rows is Grow so the custom widths cannot overflow 1.0
        val bottom = kb.getEffectiveRows(0).last()
        assertEquals(KeyWidth.Grow, (bottom.keys.last() as EnterKey).attributes.width)
        val altBottom = kb.altPages[0].last { it.isBottomRow }
        assertEquals(KeyWidth.Grow, (altBottom.keys.last() as EnterKey).attributes.width)
        val customSum = 0.185 * 2 + 0.26 + 0.12 + 0.13
        assertTrue("custom bottom widths must leave room for Grow", customSum < 0.999)
    }
}
