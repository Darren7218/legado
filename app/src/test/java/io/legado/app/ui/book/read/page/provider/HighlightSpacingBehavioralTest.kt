package io.legado.app.ui.book.read.page.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HighlightSpacingBehavioralTest {

    @Test
    fun `empty HighlightSpacing reports empty state and zero edge padding`() {
        val spacing = HighlightSpacing()
        assertTrue(spacing.isEmpty)
        assertFalse(spacing.hasTextMetrics)
        assertNull(spacing[0])
        assertEquals(0f, spacing.edgePadding(0, 100), 0.0001f)
        assertFalse(spacing.hasExplicitPadding(0, 100))
    }

    @Test
    fun `edgePadding returns maximum overlapping padding and respects half-open bounds`() {
        val spacing = HighlightSpacing(
            paragraphEdges = listOf(
                HighlightSpacing.ParagraphEdge(start = 10, end = 20, padding = 4f, explicit = false),
                HighlightSpacing.ParagraphEdge(start = 15, end = 30, padding = 9.5f, explicit = true),
                HighlightSpacing.ParagraphEdge(start = 40, end = 50, padding = 12f, explicit = true),
            ),
        )
        assertFalse(spacing.isEmpty)
        assertEquals(0f, spacing.edgePadding(0, 10), 0.0001f)
        assertEquals(4f, spacing.edgePadding(10, 15), 0.0001f)
        assertEquals(9.5f, spacing.edgePadding(12, 18), 0.0001f)
        assertEquals(0f, spacing.edgePadding(30, 40), 0.0001f)
        assertEquals(12f, spacing.edgePadding(45, 46), 0.0001f)

        assertFalse(spacing.hasExplicitPadding(10, 15))
        assertTrue(spacing.hasExplicitPadding(14, 16))
        assertFalse(spacing.hasExplicitPadding(30, 40))
    }

    @Test
    fun `hasTextMetrics reflects presence of textAscent in column insets`() {
        val withoutMetrics = HighlightSpacing(
            columns = mapOf(5 to HighlightSpacing.Insets(length = 3, before = 2f, after = 2f)),
        )
        assertFalse(withoutMetrics.hasTextMetrics)
        assertEquals(2f, withoutMetrics[5]?.before ?: 0f, 0.0001f)

        val withMetrics = HighlightSpacing(
            columns = mapOf(5 to HighlightSpacing.Insets(length = 3, textAscent = -14f, textDescent = 4f)),
        )
        assertTrue(withMetrics.hasTextMetrics)
    }
}
