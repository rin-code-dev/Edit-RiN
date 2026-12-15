package com.hikariatelier.app

import androidx.compose.ui.text.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Wave2CoreTest {
    private fun naiveLineStarts(text: String): List<Int> = buildList {
        add(0)
        for (i in text.indices) {
            if (text[i] == '\n') add(i + 1)
        }
    }

    @Test
    fun editorLineIndexMatchesNaiveLineStartsAcrossEdits() {
        val index = EditorLineIndex()
        val steps = listOf(
            "line1\nline2\nline3",
            "line1\nline2_edited\nline3",
            "line1\nline2_edited\ninsertedA\ninsertedB\nline3",
            "line1\nline3",
            "line1\nline3",
            "",
            "a\nb\nc\nd\n"
        )
        for (text in steps) {
            assertEquals(naiveLineStarts(text), index.update(text))
        }
    }

    @Test
    fun autoRunReadinessHandlesRegexAndTemplateInterpolations() {
        assertTrue(isCodeStructurallyReadyForAutoRun("const re = /['\"(]/; function draw() {}"))
        assertFalse(isCodeStructurallyReadyForAutoRun("const re = /unclosed; function draw() {}"))
        assertTrue(isCodeStructurallyReadyForAutoRun("const s = `v=\${a + b}`; function draw() {}"))
        assertFalse(isCodeStructurallyReadyForAutoRun("const s = `v=\${a + (b}`;"))
        assertTrue(isCodeStructurallyReadyForAutoRun("const x = 10 / 2; const y = (a + b) / 3;"))
    }

    @Test
    fun findUndeclaredRinParamFastPathRespectsSetAndLimit() {
        val text = "rinParams.speed"
        val sel = TextRange(text.length)
        assertEquals("speed", findUndeclaredRinParamAtCursor(text, sel, emptySet()))
        assertNull(findUndeclaredRinParamAtCursor(text, sel, setOf("speed")))
        val sixteen = (1..16).map { "p$it" }.toSet()
        assertNull(findUndeclaredRinParamAtCursor(text, sel, sixteen))
    }

    @Test
    fun extractNoticeSectionIsOrderIndependent() {
        val synthetic = """
            Edit:RiN 4.3.0
            GNU GENERAL PUBLIC LICENSE

            # Third-party software

            ## Blockly 13.4.0 and Acorn 8.19.0
            Blockly & Acorn summary

            ## Matter.js 0.20.0
            Matter summary

            ## p5.js 1.11.5
            p5 v1 summary

            ## p5.js 2.3.4 and WebGPU addon
            p5 v2 summary

            ## p5.sound 1.0.1 for p5.js 1.x
            sound v1 summary

            ## p5.sound 0.4.1 for p5.js 2.x
            sound v2 summary

            --- matter-js-MIT.txt ---
            MIT Matter

            --- p5-LGPL-2.1.txt ---
            LGPL p5

            --- blockly-Apache-2.0.txt ---
            Apache Blockly

            --- acorn-MIT.txt ---
            MIT Acorn

            --- acorn-AUTHORS.txt ---
            Acorn Authors

            --- p5-sound-v1-MIT.txt ---
            MIT Sound v1

            --- p5-sound-LGPL-2.1.txt ---
            LGPL Sound v2
        """.trimIndent()

        val p5 = extractNoticeSection(synthetic, 2).joinToString("\n")
        assertTrue(p5.contains("p5 v1 summary"))
        assertTrue(p5.contains("LGPL p5"))
        assertFalse(p5.contains("Apache Blockly"))
        assertFalse(p5.contains("MIT Matter"))

        val blockly = extractNoticeSection(synthetic, 3).joinToString("\n")
        assertTrue(blockly.contains("Apache Blockly"))
        assertFalse(blockly.contains("MIT Acorn"))

        val acorn = extractNoticeSection(synthetic, 4).joinToString("\n")
        assertTrue(acorn.contains("Acorn Authors"))
        assertTrue(acorn.contains("MIT Acorn"))
        assertFalse(acorn.contains("Apache Blockly"))

        val matter = extractNoticeSection(synthetic, 5).joinToString("\n")
        assertTrue(matter.contains("MIT Matter"))
        assertFalse(matter.contains("LGPL p5"))
    }
}
