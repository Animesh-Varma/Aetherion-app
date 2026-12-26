package dev.animeshvarma.aetherion.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownParserTest {

    @Test
    fun parsesHeadingsBulletsCodeQuotesParagraphsAndLinks() {
        val source = """
            # Title

            Intro paragraph
            continued across lines.

            ## Permissions

            - `media.read` — live now-playing
            - **Background** work requested
              - nested item
            1. Numbered step

            ```kotlin
            val x = 1
            ```

            > A quoted note with [a link](https://example.org/docs).
        """.trimIndent()
        val blocks = MarkdownParser.parse(source)
        assertEquals(MarkdownBlock.Heading(1, "Title"), blocks[0])
        assertEquals(MarkdownBlock.Paragraph("Intro paragraph continued across lines."), blocks[1])
        assertEquals(MarkdownBlock.Heading(2, "Permissions"), blocks[2])
        assertEquals(MarkdownBlock.Bullet("`media.read` — live now-playing", 0), blocks[3])
        assertEquals(MarkdownBlock.Bullet("**Background** work requested", 0), blocks[4])
        assertEquals(MarkdownBlock.Bullet("nested item", 1), blocks[5])
        assertEquals(MarkdownBlock.Numbered("Numbered step"), blocks[6])
        assertEquals(MarkdownBlock.Code("val x = 1"), blocks[7])
        assertEquals(
            MarkdownBlock.Quote("A quoted note with [a link](https://example.org/docs)."),
            blocks[8]
        )
        assertTrue(blocks.none { it.toString().contains("```") })
    }

    @Test
    fun acceptsCrlfAndUnclosedCodeFence() {
        val blocks = MarkdownParser.parse("Para\r\n\r\n```\r\nline 1\r\nline 2")
        assertEquals(MarkdownBlock.Paragraph("Para"), blocks[0])
        assertEquals(MarkdownBlock.Code("line 1\nline 2"), blocks[1])
    }
}
