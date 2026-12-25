package com.dristi.app

import androidx.compose.ui.graphics.Color
import com.dristi.app.ui.components.MarkdownBlock
import com.dristi.app.ui.components.MarkdownParser
import com.dristi.app.ui.components.parseInlineMarkdown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownParserTest {

    @Test
    fun parsesHeadingAndTeluguParagraph() {
        val blocks = MarkdownParser.parse("# నమస్కారం\nఇది ఒక చిన్న మార్క్‌డౌన్.")
        assertEquals(
            listOf(
                MarkdownBlock.Heading(level = 1, text = "నమస్కారం"),
                MarkdownBlock.Paragraph(text = "ఇది ఒక చిన్న మార్క్‌డౌన్."),
            ),
            blocks,
        )
    }

    @Test
    fun parsesMixedBlockElements() {
        val md = """
            ## Title
            Some **bold** text.

            - First
            - Second

            1. Step one
            2. Step two

            > A quote

            ---

            ```kotlin
            val x = 1
            ```
        """.trimIndent()

        val blocks = MarkdownParser.parse(md)
        assertTrue(blocks[0] is MarkdownBlock.Heading)
        assertEquals(2, (blocks[0] as MarkdownBlock.Heading).level)
        assertEquals(MarkdownBlock.Paragraph("Some **bold** text."), blocks[1])
        assertEquals(MarkdownBlock.BulletItem("First"), blocks[2])
        assertEquals(MarkdownBlock.BulletItem("Second"), blocks[3])
        assertEquals(MarkdownBlock.OrderedItem(1, "Step one"), blocks[4])
        assertEquals(MarkdownBlock.OrderedItem(2, "Step two"), blocks[5])
        assertEquals(MarkdownBlock.BlockQuote("A quote"), blocks[6])
        assertEquals(MarkdownBlock.HorizontalRule, blocks[7])
        assertEquals(MarkdownBlock.CodeBlock("kotlin", "val x = 1"), blocks[8])
    }

    @Test
    fun parsesInlineFormattingWithoutDroppingCharacters() {
        val annotated = parseInlineMarkdown(
            text = "Hello **bold** and *italic* with `code` and [link](https://dristi.app).",
            inlineCodeBackground = Color.Gray,
            linkColor = Color.Blue,
        )
        assertEquals("Hello bold and italic with code and link.", annotated.text)
        assertTrue(annotated.spanStyles.isNotEmpty())
        assertTrue(annotated.getLinkAnnotations(0, annotated.length).isNotEmpty())
    }
}
